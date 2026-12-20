package com.example.nexa.data.communities

import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.security.OperationType
import com.example.nexa.core.security.handleFirestoreError
import com.example.nexa.data.users.cleanMap
import com.example.nexa.domain.model.Community
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class CommunityRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

    fun observeCommunities(uid: String): Flow<List<Community>> = flow {
        if (uid.isBlank()) { emit(emptyList()); return@flow }
        emitAll(
            db.collection("communities")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Community::class.java, ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { (it.updatedAt ?: it.createdAt)?.seconds ?: 0L }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, "communities")
                    throw root
                }
        )
    }

    suspend fun createCommunity(title: String, description: String): Result<String> {
        Validators.validateGroupTitle(title).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val id = "com_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val ref = db.collection("communities").document(id)
        return try {
            val now = FieldValue.serverTimestamp()
            ref.set(
                cleanMap(
                    "title" to title.trim().take(100),
                    "description" to description.trim().take(500),
                    "inviteCode" to Validators.generateInviteCode(),
                    "createdBy" to uid,
                    "adminUids" to listOf(uid),
                    "memberUids" to listOf(uid),
                    "groupIds" to emptyList<String>(),
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun postAnnouncement(communityId: String, announcement: String): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("communities").document(communityId)
        return try {
            ref.update(
                mapOf(
                    "announcement" to announcement.trim().take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun linkGroup(community: Community, groupId: String, groupMemberUids: List<String>): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val updatedGroups = (community.groupIds + groupId).distinct().take(25)
        val updatedMembers = (community.memberUids + groupMemberUids).distinct().take(50)
        val ref = db.collection("communities").document(community.id)
        return try {
            val now = FieldValue.serverTimestamp()
            ref.update(
                mapOf(
                    "groupIds" to updatedGroups,
                    "memberUids" to updatedMembers,
                    "updatedAt" to now
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }
}

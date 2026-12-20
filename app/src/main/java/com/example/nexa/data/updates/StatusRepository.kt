package com.example.nexa.data.updates

import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.security.OperationType
import com.example.nexa.core.security.handleFirestoreError
import com.example.nexa.domain.model.StatusUpdate
import com.google.firebase.auth.FirebaseAuth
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

/**
 * Manages 24-hour ephemeral Status updates scoped strictly to authorized viewers (`viewerUids`).
 */
class StatusRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    companion object {
        const val STATUS_TTL_MS = 24L * 60L * 60L * 1000L
        val ACCENT_PALETTE = listOf(
            "#4F46E5", "#7C3AED", "#0284C7", "#0D9488", "#DB2777", "#EA580C"
        )
    }

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing status updates.")

    fun observeStatuses(uid: String): Flow<List<StatusUpdate>> = flow {
        if (uid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("statuses")
                .whereArrayContains("viewerUids", uid)
                .snapshots()
                .map { snap ->
                    val nowMs = System.currentTimeMillis()
                    snap.toObjects(StatusUpdate::class.java, ServerTimestampBehavior.ESTIMATE)
                        .filter { !it.isExpired(nowMs) }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(root, OperationType.LIST, "statuses")
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun postStatus(
        ownerName: String,
        ownerUsername: String,
        text: String,
        accentHex: String,
        audienceUids: Collection<String>
    ): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val cleanText = text.trim().take(280)
        if (cleanText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Write a status message first."))
        }
        val safeHex = if (accentHex in ACCENT_PALETTE) accentHex else ACCENT_PALETTE.first()
        val viewers = (audienceUids + uid).filter { Validators.isValidId(it) }.distinct().take(100)
        val statusId = "st_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val nowMs = System.currentTimeMillis()
        val ref = db.collection("statuses").document(statusId)
        return try {
            ref.set(
                mapOf(
                    "ownerUid" to uid,
                    "ownerName" to ownerName.trim().take(60).ifBlank { "Member" },
                    "ownerUsername" to ownerUsername.trim().take(24).ifBlank { "member" },
                    "text" to cleanText,
                    "accentHex" to safeHex,
                    "viewerUids" to viewers,
                    "expiresAtMs" to (nowMs + STATUS_TTL_MS),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(statusId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun deleteStatus(statusId: String): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(statusId)) {
            return Result.failure(IllegalArgumentException("Invalid status ID."))
        }
        val ref = db.collection("statuses").document(statusId)
        return try {
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }
}

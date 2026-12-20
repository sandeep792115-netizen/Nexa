package com.example.nexa.data.users

import android.os.Build
import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.security.OperationType
import com.example.nexa.core.security.handleFirestoreError
import com.example.nexa.domain.model.BlockRecord
import com.example.nexa.domain.model.BookmarkRecord
import com.example.nexa.domain.model.ContactRecord
import com.example.nexa.domain.model.DeviceRecord
import com.example.nexa.domain.model.PrivateUser
import com.example.nexa.domain.model.PublicUser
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

sealed interface ProfileLoadResult {
    data object Loading : ProfileLoadResult
    data object Missing : ProfileLoadResult
    data class Present(val publicUser: PublicUser) : ProfileLoadResult
    data class Error(val message: String) : ProfileLoadResult
}

internal fun cleanMap(vararg pairs: Pair<String, Any?>): Map<String, Any> {
    val result = linkedMapOf<String, Any>()
    for ((k, v) in pairs) {
        if (v != null) result[k] = v
    }
    return result
}

class UserRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

    fun observeMyPublicProfile(uid: String): Flow<ProfileLoadResult> = flow {
        if (uid.isBlank()) {
            emit(ProfileLoadResult.Missing)
            return@flow
        }
        val path = "publicUsers/$uid"
        emitAll(
            db.collection("publicUsers").document(uid).snapshots()
                .map { snap ->
                    if (!snap.exists()) ProfileLoadResult.Missing
                    else {
                        val user = snap.toObject(PublicUser::class.java, ServerTimestampBehavior.ESTIMATE)
                        if (user != null) ProfileLoadResult.Present(user) else ProfileLoadResult.Missing
                    }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(root, OperationType.GET, path)
                    }
                    emit(ProfileLoadResult.Error(root.message ?: "Unable to load profile."))
                }
        )
    }

    fun observeMyPrivateProfile(uid: String): Flow<PrivateUser?> = flow {
        if (uid.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid).snapshots()
                .map { it.toObject(PrivateUser::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(root, OperationType.GET, path)
                    }
                    throw root
                }
        )
    }

    suspend fun getPublicUser(uid: String): Result<PublicUser?> {
        if (!Validators.isValidId(uid)) return Result.success(null)
        val path = "publicUsers/$uid"
        return try {
            requireUserId()
            val snap = db.collection("publicUsers").document(uid).get().await()
            Result.success(snap.toObject(PublicUser::class.java, ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun findUserByUsername(rawUsername: String): Result<PublicUser?> {
        val normalized = Validators.normalizeUsername(rawUsername)
        if (!Validators.validateUsername(normalized).valid) return Result.success(null)
        val claimPath = "usernames/$normalized"
        return try {
            requireUserId()
            val claimSnap = db.collection("usernames").document(normalized).get().await()
            if (!claimSnap.exists()) return Result.success(null)
            val targetUid = claimSnap.getString("uid") ?: return Result.success(null)
            getPublicUser(targetUid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, claimPath)
            Result.failure(e)
        }
    }

    suspend fun createInitialProfile(
        username: String,
        displayName: String,
        bio: String,
        photoUrl: String?,
        email: String?
    ): Result<PublicUser> {
        val cleanedUser = username.trim().removePrefix("@")
        val lower = Validators.normalizeUsername(cleanedUser)
        val trimmedName = displayName.trim()
        val trimmedBio = bio.trim()
        Validators.validateUsername(cleanedUser).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        Validators.validateDisplayName(trimmedName).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        Validators.validateBio(trimmedBio).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val safePhoto = photoUrl?.takeIf { Validators.isSafeHttpsUrl(it) }
        val safeEmail = email?.trim()?.take(254)?.takeIf { it.isNotBlank() }
        return try {
            val existingClaim = db.collection("usernames").document(lower).get().await()
            if (existingClaim.exists() && existingClaim.getString("uid") != uid) {
                return Result.failure(IllegalStateException("Username @$cleanedUser is already taken."))
            }
            val now = FieldValue.serverTimestamp()
            val batch = db.batch()
            if (!existingClaim.exists()) {
                batch.set(
                    db.collection("usernames").document(lower),
                    cleanMap(
                        "uid" to uid,
                        "username" to cleanedUser,
                        "usernameLower" to lower,
                        "displayName" to trimmedName,
                        "createdAt" to now
                    )
                )
            }
            batch.set(
                db.collection("publicUsers").document(uid),
                cleanMap(
                    "uid" to uid,
                    "username" to cleanedUser,
                    "usernameLower" to lower,
                    "displayName" to trimmedName,
                    "bio" to trimmedBio,
                    "photoUrl" to safePhoto,
                    "showOnline" to true,
                    "showLastSeen" to true,
                    "online" to true,
                    "allowUnknownMessages" to true,
                    "lastSeenAt" to now,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            )
            batch.set(
                db.collection("users").document(uid),
                cleanMap(
                    "uid" to uid,
                    "email" to safeEmail,
                    "readReceipts" to true,
                    "typingIndicators" to true,
                    "profilePhotoVisibility" to "everyone",
                    "bioVisibility" to "everyone",
                    "savedBio" to trimmedBio,
                    "savedPhotoUrl" to safePhoto,
                    "aiEnabled" to true,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            )
            batch.commit().await()
            Result.success(
                PublicUser(
                    id = uid,
                    uid = uid,
                    username = cleanedUser,
                    usernameLower = lower,
                    displayName = trimmedName,
                    bio = trimmedBio,
                    photoUrl = safePhoto,
                    online = true
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "publicUsers/$uid")
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        currentUsernameLower: String,
        newUsername: String,
        displayName: String,
        bio: String
    ): Result<Unit> {
        val cleaned = newUsername.trim().removePrefix("@")
        val newLower = Validators.normalizeUsername(cleaned)
        val trimmedName = displayName.trim()
        val trimmedBio = bio.trim()
        Validators.validateUsername(cleaned).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        Validators.validateDisplayName(trimmedName).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        Validators.validateBio(trimmedBio).let {
            if (!it.valid) return Result.failure(IllegalArgumentException(it.error))
        }
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return try {
            val batch = db.batch()
            val now = FieldValue.serverTimestamp()
            if (newLower != currentUsernameLower) {
                val claim = db.collection("usernames").document(newLower).get().await()
                if (claim.exists() && claim.getString("uid") != uid) {
                    return Result.failure(IllegalStateException("Username @$cleaned is already taken."))
                }
                if (Validators.validateUsername(currentUsernameLower).valid) {
                    batch.delete(db.collection("usernames").document(currentUsernameLower))
                }
                batch.set(
                    db.collection("usernames").document(newLower),
                    cleanMap(
                        "uid" to uid,
                        "username" to cleaned,
                        "usernameLower" to newLower,
                        "displayName" to trimmedName,
                        "createdAt" to now
                    )
                )
            }
            val privSnap = runCatching { db.collection("users").document(uid).get().await() }.getOrNull()
            val bioVis = privSnap?.getString("bioVisibility") ?: "everyone"
            val publicBio = if (bioVis == "nobody") "" else trimmedBio
            batch.update(
                db.collection("publicUsers").document(uid),
                mapOf(
                    "username" to cleaned,
                    "usernameLower" to newLower,
                    "displayName" to trimmedName,
                    "bio" to publicBio,
                    "updatedAt" to now
                )
            )
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "savedBio" to trimmedBio,
                    "updatedAt" to now
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "publicUsers/$uid")
            Result.failure(e)
        }
    }

    suspend fun updatePrivacySettings(
        showOnline: Boolean,
        showLastSeen: Boolean,
        allowUnknownMessages: Boolean,
        readReceipts: Boolean,
        typingIndicators: Boolean,
        photoVisibility: String,
        bioVisibility: String,
        aiEnabled: Boolean,
        onlineVisibility: String = if (showOnline) "everyone" else "nobody",
        lastSeenVisibility: String = if (showLastSeen) "everyone" else "nobody",
        typingVisibility: String = if (typingIndicators) "everyone" else "nobody",
        hideOnlineWhileUsing: Boolean = false
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val validVis = setOf("everyone", "contacts", "nobody")
        val safeOnlineVis = if (onlineVisibility in validVis) onlineVisibility else if (showOnline) "everyone" else "nobody"
        val safeLastSeenVis = if (lastSeenVisibility in validVis) lastSeenVisibility else if (showLastSeen) "everyone" else "nobody"
        val safeTypingVis = if (typingVisibility in validVis) typingVisibility else if (typingIndicators) "everyone" else "nobody"
        val safePhotoVis = if (photoVisibility in validVis) photoVisibility else "everyone"
        val safeBioVis = if (bioVisibility in validVis) bioVisibility else "everyone"
        val effShowOnline = safeOnlineVis != "nobody" && !hideOnlineWhileUsing
        val effShowLastSeen = safeLastSeenVis != "nobody"
        val effTyping = safeTypingVis != "nobody"
        return try {
            val now = FieldValue.serverTimestamp()
            val pubRef = db.collection("publicUsers").document(uid)
            val privRef = db.collection("users").document(uid)
            val pubSnap = runCatching { pubRef.get().await() }.getOrNull()
            val privSnap = runCatching { privRef.get().await() }.getOrNull()
            val canonicalBio = privSnap?.getString("savedBio") ?: pubSnap?.getString("bio").orEmpty()
            val canonicalPhoto = privSnap?.getString("savedPhotoUrl") ?: pubSnap?.getString("photoUrl")

            val pubUpdates = linkedMapOf<String, Any>(
                "showOnline" to effShowOnline,
                "showLastSeen" to effShowLastSeen,
                "onlineVisibility" to safeOnlineVis,
                "lastSeenVisibility" to safeLastSeenVis,
                "typingVisibility" to safeTypingVis,
                "hideOnlineWhileUsing" to hideOnlineWhileUsing,
                "allowUnknownMessages" to allowUnknownMessages,
                "updatedAt" to now
            )
            if (!effShowOnline) pubUpdates["online"] = false
            if (!effShowLastSeen) pubUpdates["lastSeenAt"] = FieldValue.delete() else pubUpdates["lastSeenAt"] = now
            pubUpdates["bio"] = if (safeBioVis == "nobody") "" else canonicalBio
            if (safePhotoVis == "nobody") {
                pubUpdates["photoUrl"] = FieldValue.delete()
            } else if (!canonicalPhoto.isNullOrBlank() && Validators.isSafeHttpsUrl(canonicalPhoto)) {
                pubUpdates["photoUrl"] = canonicalPhoto
            }

            val privUpdates = linkedMapOf<String, Any>(
                "readReceipts" to readReceipts,
                "typingIndicators" to effTyping,
                "onlineVisibility" to safeOnlineVis,
                "lastSeenVisibility" to safeLastSeenVis,
                "typingVisibility" to safeTypingVis,
                "hideOnlineWhileUsing" to hideOnlineWhileUsing,
                "profilePhotoVisibility" to safePhotoVis,
                "bioVisibility" to safeBioVis,
                "savedBio" to canonicalBio,
                "aiEnabled" to aiEnabled,
                "updatedAt" to now
            )
            if (!canonicalPhoto.isNullOrBlank() && Validators.isSafeHttpsUrl(canonicalPhoto)) {
                privUpdates["savedPhotoUrl"] = canonicalPhoto
            }

            val batch = db.batch()
            batch.update(pubRef, pubUpdates)
            batch.update(privRef, privUpdates)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun updatePresence(online: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        return try {
            val ref = db.collection("publicUsers").document(uid)
            val snap = ref.get().await()
            if (!snap.exists()) return Result.success(Unit)
            val allowOnline = (snap.getBoolean("showOnline") ?: true) &&
                !(snap.getBoolean("hideOnlineWhileUsing") ?: false) &&
                (snap.getString("onlineVisibility") ?: "everyone") != "nobody"
            val allowLastSeen = (snap.getBoolean("showLastSeen") ?: true) &&
                (snap.getString("lastSeenVisibility") ?: "everyone") != "nobody"
            val now = FieldValue.serverTimestamp()
            val updates = linkedMapOf<String, Any>(
                "online" to (online && allowOnline),
                "updatedAt" to now
            )
            if (allowLastSeen) {
                updates["lastSeenAt"] = now
            } else if (snap.contains("lastSeenAt")) {
                updates["lastSeenAt"] = FieldValue.delete()
            }
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "publicUsers/$uid")
            Result.failure(e)
        }
    }

    fun observeContacts(uid: String): Flow<List<ContactRecord>> = flow {
        if (uid.isBlank()) { emit(emptyList()); return@flow }
        val path = "users/$uid/contacts"
        emitAll(
            db.collection("users").document(uid).collection("contacts").snapshots()
                .map { it.toObjects(ContactRecord::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    emit(emptyList())
                }
        )
    }

    suspend fun addContact(contactUid: String, username: String, displayName: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(contactUid) || contactUid == uid) {
            return Result.failure(IllegalArgumentException("Cannot add this user as a contact."))
        }
        val ref = db.collection("users").document(uid).collection("contacts").document(contactUid)
        return try {
            ref.set(
                mapOf(
                    "contactUid" to contactUid,
                    "username" to username.trim().take(24).ifBlank { "member" },
                    "displayName" to displayName.trim().take(60).ifBlank { "Member" },
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun removeContact(contactUid: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(contactUid)) return Result.failure(IllegalArgumentException("Invalid contact ID."))
        val ref = db.collection("users").document(uid).collection("contacts").document(contactUid)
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

    suspend fun registerDevice(deviceId: String, appVersion: String): Result<Unit> {
        if (!Validators.isValidId(deviceId)) return Result.failure(IllegalArgumentException("Invalid device ID"))
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val ref = db.collection("users").document(uid).collection("devices").document(deviceId)
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(100).ifBlank { "Android Device" }
        return try {
            val now = FieldValue.serverTimestamp()
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "deviceName" to deviceName,
                        "appVersion" to appVersion.take(40),
                        "lastActiveAt" to now
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "deviceName" to deviceName,
                        "platform" to "android",
                        "appVersion" to appVersion.take(40),
                        "registeredAt" to now,
                        "lastActiveAt" to now
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    fun observeDevices(uid: String): Flow<List<DeviceRecord>> = flow {
        if (uid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/devices"
        emitAll(
            db.collection("users").document(uid).collection("devices").snapshots()
                .map { snap -> snap.toObjects(DeviceRecord::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    throw root
                }
        )
    }

    suspend fun removeDevice(deviceId: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(deviceId)) return Result.failure(IllegalArgumentException("Invalid device ID"))
        val ref = db.collection("users").document(uid).collection("devices").document(deviceId)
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

    fun observeBlocks(uid: String): Flow<List<BlockRecord>> = flow {
        if (uid.isBlank()) { emit(emptyList()); return@flow }
        val path = "users/$uid/blocks"
        emitAll(
            db.collection("users").document(uid).collection("blocks").snapshots()
                .map { it.toObjects(BlockRecord::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    throw root
                }
        )
    }

    suspend fun blockUser(blockedUid: String, blockedUsername: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(blockedUid) || blockedUid == uid) {
            return Result.failure(IllegalArgumentException("Cannot block this user."))
        }
        val ref = db.collection("users").document(uid).collection("blocks").document(blockedUid)
        return try {
            if (ref.get().await().exists()) return Result.success(Unit)
            ref.set(
                mapOf(
                    "blockedUid" to blockedUid,
                    "blockedUsername" to blockedUsername.trim().take(60).ifBlank { blockedUid.take(12) },
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun unblockUser(blockedUid: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(blockedUid)) return Result.failure(IllegalArgumentException("Invalid user ID."))
        val ref = db.collection("users").document(uid).collection("blocks").document(blockedUid)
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

    fun observeBookmarks(uid: String): Flow<List<BookmarkRecord>> = flow {
        if (uid.isBlank()) { emit(emptyList()); return@flow }
        val path = "users/$uid/bookmarks"
        emitAll(
            db.collection("users").document(uid).collection("bookmarks").snapshots()
                .map { snap ->
                    snap.toObjects(BookmarkRecord::class.java, ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    throw root
                }
        )
    }

    suspend fun addBookmark(conversationId: String, messageId: String, senderName: String, body: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val id = "${conversationId.take(40)}_${messageId.take(40)}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val ref = db.collection("users").document(uid).collection("bookmarks").document(id)
        return try {
            if (ref.get().await().exists()) return Result.success(Unit)
            ref.set(
                mapOf(
                    "conversationId" to conversationId,
                    "messageId" to messageId,
                    "senderName" to senderName.take(60).ifBlank { "Member" },
                    "body" to body.take(4000),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun removeBookmark(bookmarkId: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("bookmarks").document(bookmarkId)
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

    suspend fun submitReport(
        targetUserId: String,
        conversationId: String?,
        messageId: String?,
        reason: String,
        details: String
    ): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(targetUserId) || targetUserId == uid) {
            return Result.failure(IllegalArgumentException("Invalid target user."))
        }
        val reportId = "rep_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val ref = db.collection("reports").document(reportId)
        return try {
            ref.set(
                cleanMap(
                    "reporterId" to uid,
                    "targetUserId" to targetUserId,
                    "conversationId" to conversationId?.takeIf { Validators.isValidId(it) },
                    "messageId" to messageId?.takeIf { Validators.isValidId(it) },
                    "reason" to reason.trim().take(100).ifBlank { "Other" },
                    "details" to details.trim().take(1000),
                    "status" to "submitted",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun deleteAccountAndOwnedData(usernameLower: String?): Result<Unit> {
        val user = auth.currentUser
            ?: return Result.failure(IllegalStateException("Not signed in."))
        val uid = user.uid
        return try {
            val userRef = db.collection("users").document(uid)
            for (sub in listOf("devices", "chatPrefs", "blocks", "bookmarks", "contacts")) {
                val docs = runCatching { userRef.collection(sub).get().await().documents }.getOrDefault(emptyList())
                docs.forEach { it.reference.delete().await() }
            }
            if (!usernameLower.isNullOrBlank() && Validators.validateUsername(usernameLower).valid) {
                runCatching { db.collection("usernames").document(usernameLower).delete().await() }
            }
            runCatching { db.collection("conversations").document(Validators.savedConversationId(uid)).delete().await() }
            runCatching { db.collection("keyBundles").document(uid).delete().await() }
            runCatching { db.collection("publicUsers").document(uid).delete().await() }
            runCatching { userRef.delete().await() }
            user.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            Result.failure(e)
        }
    }
}

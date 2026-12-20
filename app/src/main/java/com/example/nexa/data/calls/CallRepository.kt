package com.example.nexa.data.calls

import com.example.nexa.core.common.Validators
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.security.OperationType
import com.example.nexa.core.security.handleFirestoreError
import com.example.nexa.domain.model.CallSession
import com.example.nexa.domain.model.IceCandidateRecord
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

class CallRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : CallSignalingGateway {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

    override fun observeCalls(uid: String): Flow<List<CallSession>> = flow {
        if (uid.isBlank()) { emit(emptyList()); return@flow }
        emitAll(
            db.collection("calls")
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallSession::class.java, ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { (it.createdAt ?: it.updatedAt)?.seconds ?: 0L }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, "calls")
                    throw root
                }
        )
    }

    override fun observeCall(callId: String, uid: String): Flow<CallSession?> = flow {
        if (uid.isBlank() || !Validators.isValidId(callId)) { emit(null); return@flow }
        val path = "calls/$callId"
        emitAll(
            db.collection("calls").document(callId).snapshots()
                .map { it.toObject(CallSession::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.GET, path)
                    throw root
                }
        )
    }

    override suspend fun startCall(
        conversationId: String,
        callerName: String,
        calleeId: String,
        calleeName: String,
        callType: String
    ): Result<String> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val safeType = if (callType == "video") "video" else "audio"
        if (!Validators.isValidId(conversationId) || !Validators.isValidId(calleeId) || calleeId == uid) {
            return Result.failure(IllegalArgumentException("Invalid call participant."))
        }
        val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val ref = db.collection("calls").document(callId)
        return try {
            val now = FieldValue.serverTimestamp()
            ref.set(
                mapOf(
                    "conversationId" to conversationId,
                    "callerId" to uid,
                    "callerName" to callerName.trim().take(60).ifBlank { "Caller" },
                    "calleeId" to calleeId,
                    "calleeName" to calleeName.trim().take(60).ifBlank { "Recipient" },
                    "participantUids" to listOf(uid, calleeId),
                    "callType" to safeType,
                    "status" to "ringing",
                    "durationSeconds" to 0L,
                    "iceRestartCount" to 0L,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(callId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun publishOffer(
        callId: String,
        sdp: String,
        iceRestartCount: Long,
        markReconnecting: Boolean
    ): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(callId) || sdp.length < 10 || sdp.length > 32_768) {
            return Result.failure(IllegalArgumentException("Invalid SDP offer."))
        }
        val ref = db.collection("calls").document(callId)
        return try {
            val now = FieldValue.serverTimestamp()
            val updates = linkedMapOf<String, Any>(
                "offerSdp" to sdp,
                "offerType" to "offer",
                "offerUpdatedAt" to now,
                "iceRestartCount" to iceRestartCount.coerceIn(0L, 20L),
                "updatedAt" to now
            )
            if (markReconnecting) {
                updates["status"] = "reconnecting"
            }
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun publishAnswer(
        callId: String,
        sdp: String,
        acceptCall: Boolean
    ): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(callId) || sdp.length < 10 || sdp.length > 32_768) {
            return Result.failure(IllegalArgumentException("Invalid SDP answer."))
        }
        val ref = db.collection("calls").document(callId)
        return try {
            val now = FieldValue.serverTimestamp()
            val updates = linkedMapOf<String, Any>(
                "answerSdp" to sdp,
                "answerType" to "answer",
                "answerUpdatedAt" to now,
                "updatedAt" to now
            )
            if (acceptCall) {
                updates["status"] = "signaling_active"
            }
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    override suspend fun addIceCandidate(
        callId: String,
        participantUids: List<String>,
        role: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val safeRole = if (role == "callee") "callee" else "caller"
        val cleanCandidate = candidate.trim()
        if (!Validators.isValidId(callId) || cleanCandidate.isEmpty() || cleanCandidate.length > 2048) {
            return Result.failure(IllegalArgumentException("Invalid ICE candidate."))
        }
        val candidateId = "ice_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val ref = db.collection("calls").document(callId).collection("candidates").document(candidateId)
        return try {
            ref.set(
                mapOf(
                    "senderId" to uid,
                    "role" to safeRole,
                    "participantUids" to participantUids.distinct(),
                    "sdpMid" to sdpMid.take(128),
                    "sdpMLineIndex" to sdpMLineIndex.coerceIn(0, 32),
                    "candidate" to cleanCandidate,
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

    override fun observeIceCandidates(callId: String, uid: String): Flow<List<IceCandidateRecord>> = flow {
        if (uid.isBlank() || !Validators.isValidId(callId)) { emit(emptyList()); return@flow }
        val path = "calls/$callId/candidates"
        emitAll(
            db.collection("calls").document(callId).collection("candidates")
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(IceCandidateRecord::class.java, ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                }
                .catch { error ->
                    val root = unwrapFirestoreErrorOrRethrow(error)
                    if (auth.currentUser?.uid == uid) handleFirestoreError(root, OperationType.LIST, path)
                    throw root
                }
        )
    }

    override suspend fun updateCallStatus(callId: String, newStatus: String, durationSeconds: Long): Result<Unit> {
        try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        if (!Validators.isValidId(callId)) return Result.failure(IllegalArgumentException("Invalid call ID."))
        val ref = db.collection("calls").document(callId)
        val terminal = newStatus in setOf("ended", "rejected", "missed", "cancelled")
        return try {
            val now = FieldValue.serverTimestamp()
            val updates = linkedMapOf<String, Any>(
                "status" to newStatus,
                "durationSeconds" to durationSeconds.coerceIn(0L, 86_400L),
                "updatedAt" to now
            )
            if (newStatus == "connected") updates["connectedAt"] = now
            if (terminal) updates["endedAt"] = now
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }
}

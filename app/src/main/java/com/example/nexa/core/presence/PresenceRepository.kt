package com.example.nexa.core.presence

import com.example.nexa.core.common.Validators
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Backend-agnostic transport for multi-device presence sessions.
 * The default implementation uses Cloud Firestore (`presence/{uid}/sessions/{deviceId}`
 * with server timestamps and heartbeat TTLs). Once Firebase Realtime Database is provisioned
 * in the Firebase Console (`firebase_url` + `firebase-database` dependency + `database.rules.json`),
 * an RTDB transport using `.info/connected` and `onDisconnect()` can plug straight into this interface.
 */
interface PresenceTransport {
    suspend fun writeSession(
        uid: String,
        deviceId: String,
        state: String,
        expiresAtMs: Long,
        lastHeartbeatMs: Long
    ): Result<Unit>

    suspend fun deleteSession(uid: String, deviceId: String): Result<Unit>

    fun observeUserPresence(uid: String): Flow<AggregatedPresence>

    suspend fun pruneStaleSessions(uid: String, sessionIds: List<String>)
}

class FirestorePresenceTransport(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) : PresenceTransport {

    private fun sessionsCol(uid: String) =
        db.collection("presence").document(uid).collection("sessions")

    override suspend fun writeSession(
        uid: String,
        deviceId: String,
        state: String,
        expiresAtMs: Long,
        lastHeartbeatMs: Long
    ): Result<Unit> {
        if (!Validators.isValidId(uid) || !Validators.isValidId(deviceId)) {
            return Result.failure(IllegalArgumentException("Invalid presence identifiers."))
        }
        val safeState = state.takeIf {
            it == PresenceConstants.STATE_ONLINE ||
                it == PresenceConstants.STATE_BACKGROUND ||
                it == PresenceConstants.STATE_OFFLINE
        } ?: PresenceConstants.STATE_OFFLINE

        return try {
            val now = FieldValue.serverTimestamp()
            sessionsCol(uid).document(deviceId).set(
                mapOf(
                    "uid" to uid,
                    "deviceId" to deviceId,
                    "state" to safeState,
                    "platform" to "android",
                    "lastHeartbeatMs" to lastHeartbeatMs,
                    "expiresAtMs" to expiresAtMs,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteSession(uid: String, deviceId: String): Result<Unit> {
        if (!Validators.isValidId(uid) || !Validators.isValidId(deviceId)) {
            return Result.success(Unit)
        }
        return try {
            sessionsCol(uid).document(deviceId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun observeUserPresence(uid: String): Flow<AggregatedPresence> = flow {
        if (uid.isBlank() || !Validators.isValidId(uid)) {
            emit(AggregatedPresence(uid, online = false, recentlyActive = false, activeDeviceCount = 0, lastActiveAtMs = null))
            return@flow
        }
        emitAll(
            sessionsCol(uid).snapshots().map { snap ->
                val sessions = snap.documents.mapNotNull { doc ->
                    val state = doc.getString("state") ?: PresenceConstants.STATE_OFFLINE
                    val hb = doc.getLong("lastHeartbeatMs") ?: 0L
                    val exp = doc.getLong("expiresAtMs") ?: 0L
                    val ts: Timestamp? = doc.getTimestamp("updatedAt", ServerTimestampBehavior.ESTIMATE)
                    DevicePresenceSession(
                        deviceId = doc.id,
                        state = state,
                        lastHeartbeatMs = hb,
                        expiresAtMs = exp,
                        serverUpdatedAt = ts,
                        platform = doc.getString("platform") ?: "android"
                    )
                }
                PresenceAggregator.aggregate(uid, sessions)
            }.catch {
                emit(AggregatedPresence(uid, online = false, recentlyActive = false, activeDeviceCount = 0, lastActiveAtMs = null))
            }
        )
    }

    override suspend fun pruneStaleSessions(uid: String, sessionIds: List<String>) {
        if (auth.currentUser?.uid != uid || sessionIds.isEmpty()) return
        for (id in sessionIds.take(10)) {
            runCatching { sessionsCol(uid).document(id).delete().await() }
        }
    }
}

/**
 * Coordinates lifecycle-aware presence updates, reconnect grace periods,
 * multi-device aggregation, and stale session cleanup.
 */
class PresenceCoordinator(
    private val transport: PresenceTransport,
    private val onLegacyProfileSync: suspend (online: Boolean) -> Unit = {},
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val disconnectGraceMs: Long = PresenceConstants.DISCONNECT_GRACE_PERIOD_MS,
    private val heartbeatIntervalMs: Long = PresenceConstants.HEARTBEAT_INTERVAL_MS
) {
    private val _connectionState = MutableStateFlow(ConnectionState.CONNECTING)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private var activeUid: String? = null
    private var activeDeviceId: String? = null
    private var inForeground: Boolean = false
    private var hasNetwork: Boolean = true
    private var hideOnlineWhileUsing: Boolean = false

    private var heartbeatJob: Job? = null
    private var graceOfflineJob: Job? = null

    fun startSession(uid: String, deviceId: String, initiallyOnline: Boolean, hideOnline: Boolean) {
        activeUid = uid
        activeDeviceId = deviceId
        hasNetwork = initiallyOnline
        hideOnlineWhileUsing = hideOnline
        inForeground = true
        _connectionState.value = if (initiallyOnline) ConnectionState.CONNECTED else ConnectionState.OFFLINE
        if (initiallyOnline) {
            pushOnline()
            startHeartbeat()
        }
    }

    fun updateHideOnline(hide: Boolean) {
        if (hideOnlineWhileUsing == hide) return
        hideOnlineWhileUsing = hide
        if (inForeground && hasNetwork) {
            pushOnline()
        }
    }

    fun onAppForeground() {
        inForeground = true
        graceOfflineJob?.cancel()
        if (hasNetwork) {
            _connectionState.value = ConnectionState.CONNECTED
            pushOnline()
            startHeartbeat()
        } else {
            _connectionState.value = ConnectionState.RECONNECTING
        }
    }

    fun onAppBackground() {
        inForeground = false
        heartbeatJob?.cancel()
        graceOfflineJob?.cancel()
        val uid = activeUid ?: return
        val deviceId = activeDeviceId ?: return
        val now = clockMs()
        scope.launch {
            transport.writeSession(
                uid = uid,
                deviceId = deviceId,
                state = PresenceConstants.STATE_BACKGROUND,
                expiresAtMs = now,
                lastHeartbeatMs = now
            )
            onLegacyProfileSync(false)
        }
    }

    fun onNetworkChanged(online: Boolean) {
        val wasOnline = hasNetwork
        hasNetwork = online
        if (online) {
            graceOfflineJob?.cancel()
            _connectionState.value = ConnectionState.CONNECTED
            if (inForeground) {
                pushOnline()
                startHeartbeat()
            }
        } else {
            _connectionState.value = if (wasOnline) ConnectionState.RECONNECTING else ConnectionState.OFFLINE
            heartbeatJob?.cancel()
            // Grace period so brief Wi-Fi/cellular handoffs don't flicker the user offline.
            graceOfflineJob?.cancel()
            graceOfflineJob = scope.launch {
                delay(disconnectGraceMs)
                if (!hasNetwork) {
                    _connectionState.value = ConnectionState.OFFLINE
                }
            }
        }
    }

    suspend fun markOfflineAndStop() {
        inForeground = false
        heartbeatJob?.cancel()
        graceOfflineJob?.cancel()
        val uid = activeUid
        val deviceId = activeDeviceId
        _connectionState.value = ConnectionState.OFFLINE
        if (uid != null && deviceId != null) {
            val now = clockMs()
            runCatching {
                transport.writeSession(
                    uid = uid,
                    deviceId = deviceId,
                    state = PresenceConstants.STATE_OFFLINE,
                    expiresAtMs = now,
                    lastHeartbeatMs = now
                )
            }
            runCatching { onLegacyProfileSync(false) }
        }
        activeUid = null
        activeDeviceId = null
    }

    fun observePeerPresence(uid: String): Flow<AggregatedPresence> =
        transport.observeUserPresence(uid)

    private fun pushOnline() {
        val uid = activeUid ?: return
        val deviceId = activeDeviceId ?: return
        val now = clockMs()
        val targetState = if (hideOnlineWhileUsing) PresenceConstants.STATE_OFFLINE else PresenceConstants.STATE_ONLINE
        scope.launch {
            transport.writeSession(
                uid = uid,
                deviceId = deviceId,
                state = targetState,
                expiresAtMs = now + PresenceConstants.SESSION_TTL_MS,
                lastHeartbeatMs = now
            )
            onLegacyProfileSync(!hideOnlineWhileUsing)
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && inForeground && hasNetwork) {
                delay(heartbeatIntervalMs)
                if (!inForeground || !hasNetwork) break
                val uid = activeUid ?: break
                val deviceId = activeDeviceId ?: break
                val now = clockMs()
                val targetState = if (hideOnlineWhileUsing) PresenceConstants.STATE_OFFLINE else PresenceConstants.STATE_ONLINE
                transport.writeSession(
                    uid = uid,
                    deviceId = deviceId,
                    state = targetState,
                    expiresAtMs = now + PresenceConstants.SESSION_TTL_MS,
                    lastHeartbeatMs = now
                )
            }
        }
    }
}

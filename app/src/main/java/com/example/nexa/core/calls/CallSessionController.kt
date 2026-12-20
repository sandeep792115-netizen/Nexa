package com.example.nexa.core.calls

import com.example.nexa.data.calls.CallSignalingGateway
import com.example.nexa.domain.model.CallSession
import com.example.nexa.domain.model.IceCandidateRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ActiveCallUiState(
    val callId: String? = null,
    val call: CallSession? = null,
    val myUid: String = "",
    val isCaller: Boolean = false,
    val isVideo: Boolean = false,
    val peerName: String = "",
    val status: String = "idle", // idle | ringing | connecting | connected | reconnecting | ended | rejected | missed | cancelled
    val isLocalAccepted: Boolean = false,
    val isMuted: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val audioRoute: AudioRoute = AudioRoute.EARPIECE,
    val availableAudioRoutes: List<AudioRoute> = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER),
    val durationSeconds: Long = 0L,
    val hasTurnConfigured: Boolean = false,
    val hasRemoteVideo: Boolean = false,
    val endReason: String? = null,
    val errorMessage: String? = null
) {
    val isTerminal: Boolean
        get() = status in setOf("ended", "rejected", "missed", "cancelled")

    val isOngoing: Boolean
        get() = callId != null &&
            status in setOf("ringing", "connecting", "connected", "reconnecting") &&
            (isCaller || isLocalAccepted)
}

class CallSessionController(
    private val signaling: CallSignalingGateway,
    private val engineFactory: () -> CallEngine,
    private val foregroundBridge: CallForegroundBridge,
    private val scope: CoroutineScope,
    private val ringingTimeoutMs: Long = 45_000L,
    private val disconnectGraceMs: Long = 4_000L
) {
    companion object {
        const val MAX_ICE_RESTARTS = 2L
    }

    private val _state = MutableStateFlow(ActiveCallUiState())
    val state: StateFlow<ActiveCallUiState> = _state.asStateFlow()

    private val signalMutex = Mutex()
    private var engine: CallEngine? = null
    private var callObserverJob: Job? = null
    private var candidatesObserverJob: Job? = null
    private var ringingTimeoutJob: Job? = null
    private var disconnectGraceJob: Job? = null
    private var durationTimerJob: Job? = null

    private var remoteDescriptionSet = false
    private val pendingRemoteCandidates = mutableListOf<IceCandidateData>()
    private val seenCandidateIds = hashSetOf<String>()
    private var lastAppliedOfferSdp: String? = null
    private var lastAppliedAnswerSdp: String? = null
    private var iceRestartCount = 0L
    private var lastReportedConnected = false
    private var lastReportedReconnecting = false
    private var foregroundStarted = false
    private var currentParticipantUids: List<String> = emptyList()
    private var currentIceServers: List<IceServerSpec> = emptyList()
    private var awaitingIceRestartAnswer = false

    fun activeEngineForRendering(): CallEngine? = engine

    suspend fun startOutgoingCall(
        myUid: String,
        myName: String,
        conversationId: String,
        calleeId: String,
        calleeName: String,
        callType: String,
        iceServers: List<IceServerSpec>,
        enableCamera: Boolean = callType == "video"
    ): Result<String> = signalMutex.withLock {
        val existing = _state.value
        if (existing.callId != null && !existing.isTerminal && existing.status != "idle") {
            return@withLock Result.failure(IllegalStateException("Finish your current call first."))
        }
        teardownLocked()

        val isVideo = callType == "video"
        val cameraOn = isVideo && enableCamera
        val hasTurn = IceServerConfig.hasTurnWithCredentials(iceServers)
        currentIceServers = iceServers

        val callId = signaling.startCall(
            conversationId = conversationId,
            callerName = myName,
            calleeId = calleeId,
            calleeName = calleeName,
            callType = if (isVideo) "video" else "audio"
        ).getOrElse { return@withLock Result.failure(it) }

        currentParticipantUids = listOf(myUid, calleeId).distinct()
        _state.value = ActiveCallUiState(
            callId = callId,
            myUid = myUid,
            isCaller = true,
            isVideo = isVideo,
            peerName = calleeName.ifBlank { "Recipient" },
            status = "ringing",
            isLocalAccepted = true,
            isMuted = false,
            isCameraEnabled = cameraOn,
            audioRoute = if (isVideo) AudioRoute.SPEAKER else AudioRoute.EARPIECE,
            hasTurnConfigured = hasTurn
        )

        syncForegroundLocked(startIfNeeded = true)

        val initResult = initializeEngineLocked(callId, myUid, isVideo, cameraOn, iceServers)
        if (initResult.isFailure) {
            val msg = initResult.exceptionOrNull()?.localizedMessage ?: "Could not start WebRTC engine."
            signaling.updateCallStatus(callId, "cancelled", 0L)
            finishTerminalLocked("cancelled", msg)
            return@withLock Result.failure(IllegalStateException(msg))
        }

        startObservingCallLocked(callId, myUid)
        startObservingCandidatesLocked(callId, myUid)
        startRingingTimeoutLocked(callId)

        val offer = engine?.createOffer(iceRestart = false)
            ?: return@withLock Result.failure(IllegalStateException("Call engine missing."))
        val offerData = offer.getOrElse { err ->
            signaling.updateCallStatus(callId, "cancelled", 0L)
            finishTerminalLocked("cancelled", err.localizedMessage ?: "Could not create call offer.")
            return@withLock Result.failure(err)
        }
        engine?.setLocalDescription(offerData)?.getOrElse { err ->
            signaling.updateCallStatus(callId, "cancelled", 0L)
            finishTerminalLocked("cancelled", err.localizedMessage ?: "Could not set local offer.")
            return@withLock Result.failure(err)
        }
        val publish = signaling.publishOffer(callId, offerData.sdp, iceRestartCount = 0L, markReconnecting = false)
        if (publish.isFailure) {
            val err = publish.exceptionOrNull() ?: IllegalStateException("Could not publish call offer.")
            signaling.updateCallStatus(callId, "cancelled", 0L)
            finishTerminalLocked("cancelled", err.localizedMessage ?: "Could not send call signaling.")
            return@withLock Result.failure(err)
        }

        Result.success(callId)
    }

    fun attachToCall(callId: String, myUid: String, iceServers: List<IceServerSpec>) {
        scope.launch {
            signalMutex.withLock {
                if (callId.isBlank() || myUid.isBlank()) return@withLock
                val current = _state.value
                if (current.callId == callId && !current.isTerminal && callObserverJob?.isActive == true) {
                    currentIceServers = iceServers
                    _state.update { it.copy(hasTurnConfigured = IceServerConfig.hasTurnWithCredentials(iceServers)) }
                    return@withLock
                }
                if (current.isOngoing && current.callId != callId) {
                    return@withLock
                }
                teardownLocked()
                currentIceServers = iceServers
                _state.value = ActiveCallUiState(
                    callId = callId,
                    myUid = myUid,
                    status = "ringing",
                    hasTurnConfigured = IceServerConfig.hasTurnWithCredentials(iceServers)
                )
                startObservingCallLocked(callId, myUid)
            }
        }
    }

    suspend fun acceptIncomingCall(
        enableCamera: Boolean,
        iceServers: List<IceServerSpec>
    ): Result<Unit> = signalMutex.withLock {
        val current = _state.value
        val callId = current.callId ?: return@withLock Result.failure(IllegalStateException("No incoming call."))
        if (current.isCaller) return@withLock Result.success(Unit)
        if (current.isTerminal) return@withLock Result.failure(IllegalStateException("This call has already ended."))
        if (current.isLocalAccepted && engine != null) return@withLock Result.success(Unit)

        val remoteCall = current.call
        val isVideo = (remoteCall?.callType ?: if (current.isVideo) "video" else "audio") == "video"
        val cameraOn = isVideo && enableCamera
        val hasTurn = IceServerConfig.hasTurnWithCredentials(iceServers)
        currentIceServers = iceServers
        if (remoteCall != null && remoteCall.participantUids.isNotEmpty()) {
            currentParticipantUids = remoteCall.participantUids
        }

        _state.update {
            it.copy(
                isVideo = isVideo,
                isLocalAccepted = true,
                isCameraEnabled = cameraOn,
                status = "connecting",
                audioRoute = if (isVideo) AudioRoute.SPEAKER else AudioRoute.EARPIECE,
                hasTurnConfigured = hasTurn,
                errorMessage = null
            )
        }
        syncForegroundLocked(startIfNeeded = true)

        val initResult = initializeEngineLocked(callId, current.myUid, isVideo, cameraOn, iceServers)
        if (initResult.isFailure) {
            val msg = initResult.exceptionOrNull()?.localizedMessage ?: "Could not initialize call audio/video."
            signaling.updateCallStatus(callId, "rejected", 0L)
            finishTerminalLocked("rejected", msg)
            return@withLock Result.failure(IllegalStateException(msg))
        }

        startObservingCandidatesLocked(callId, current.myUid)

        val offerSdp = remoteCall?.offerSdp
        if (!offerSdp.isNullOrBlank()) {
            applyOfferAndAnswerLocked(callId, offerSdp, acceptCall = remoteCall.status == "ringing")
        } else {
            signaling.updateCallStatus(callId, "signaling_active", 0L)
        }
        Result.success(Unit)
    }

    fun declineIncomingCall() {
        scope.launch {
            signalMutex.withLock {
                val current = _state.value
                val callId = current.callId ?: return@withLock
                if (!current.isTerminal) {
                    signaling.updateCallStatus(callId, "rejected", 0L)
                }
                finishTerminalLocked("rejected", "Call declined.")
            }
        }
    }

    fun endOrDeclineCall() {
        scope.launch {
            signalMutex.withLock {
                val current = _state.value
                val callId = current.callId ?: return@withLock
                if (!current.isTerminal) {
                    val targetStatus = when {
                        !current.isCaller && !current.isLocalAccepted && current.status == "ringing" -> "rejected"
                        current.isCaller && (current.call?.status == "ringing" || current.status == "ringing") -> "cancelled"
                        else -> "ended"
                    }
                    val finalDuration = if (targetStatus == "ended") current.durationSeconds else 0L
                    signaling.updateCallStatus(callId, targetStatus, finalDuration)
                    finishTerminalLocked(targetStatus, endLabelFor(targetStatus))
                } else {
                    teardownLocked()
                }
            }
        }
    }

    suspend fun endAllForSignOut() {
        signalMutex.withLock {
            val current = _state.value
            val callId = current.callId
            if (callId != null && !current.isTerminal) {
                val targetStatus = when {
                    !current.isCaller && !current.isLocalAccepted && current.status == "ringing" -> "rejected"
                    current.isCaller && (current.call?.status == "ringing" || current.status == "ringing") -> "cancelled"
                    else -> "ended"
                }
                val finalDuration = if (targetStatus == "ended") current.durationSeconds else 0L
                runCatching { signaling.updateCallStatus(callId, targetStatus, finalDuration) }
            }
            teardownLocked()
            _state.value = ActiveCallUiState()
        }
    }

    fun toggleMute() {
        scope.launch {
            signalMutex.withLock {
                val nextMuted = !_state.value.isMuted
                engine?.setMicrophoneEnabled(!nextMuted)
                _state.update { it.copy(isMuted = nextMuted) }
                syncForegroundLocked(startIfNeeded = false)
            }
        }
    }

    fun setCameraEnabled(enabled: Boolean): Result<Unit> {
        val activeEngine = engine
        if (activeEngine == null) {
            _state.update { it.copy(isCameraEnabled = enabled && it.isVideo) }
            return Result.success(Unit)
        }
        val res = activeEngine.setCameraEnabled(enabled)
        if (res.isSuccess) {
            _state.update { it.copy(isCameraEnabled = enabled, errorMessage = null) }
            scope.launch { signalMutex.withLock { syncForegroundLocked(startIfNeeded = false) } }
        } else {
            _state.update { it.copy(errorMessage = res.exceptionOrNull()?.localizedMessage) }
        }
        return res
    }

    fun toggleCamera(): Result<Unit> = setCameraEnabled(!_state.value.isCameraEnabled)

    fun switchCamera() {
        engine?.switchCamera()
    }

    fun setAudioRoute(route: AudioRoute) {
        engine?.setAudioRoute(route)
        _state.update { it.copy(audioRoute = route) }
        scope.launch { signalMutex.withLock { syncForegroundLocked(startIfNeeded = false) } }
    }

    fun cycleAudioRoute() {
        val current = _state.value
        val routes = current.availableAudioRoutes.ifEmpty { listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER) }
        val idx = routes.indexOf(current.audioRoute)
        val next = routes[(idx + 1) % routes.size]
        setAudioRoute(next)
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun clearEndedCall() {
        scope.launch {
            signalMutex.withLock {
                if (_state.value.isTerminal || _state.value.status == "idle") {
                    teardownLocked()
                    _state.value = ActiveCallUiState()
                }
            }
        }
    }

    private suspend fun initializeEngineLocked(
        callId: String,
        myUid: String,
        isVideo: Boolean,
        enableCamera: Boolean,
        iceServers: List<IceServerSpec>
    ): Result<Unit> {
        val created = engineFactory()
        val role = if (_state.value.isCaller) "caller" else "callee"
        val res = created.initialize(
            iceServers = iceServers,
            isVideo = isVideo,
            enableCamera = enableCamera,
            listener = object : CallEngine.Listener {
                override fun onLocalIceCandidate(candidate: IceCandidateData) {
                    scope.launch {
                        val participants = currentParticipantUids.ifEmpty {
                            _state.value.call?.participantUids.orEmpty()
                        }
                        if (participants.isNotEmpty() && _state.value.callId == callId && !_state.value.isTerminal) {
                            signaling.addIceCandidate(
                                callId = callId,
                                participantUids = participants,
                                role = role,
                                sdpMid = candidate.sdpMid,
                                sdpMLineIndex = candidate.sdpMLineIndex,
                                candidate = candidate.sdp
                            )
                        }
                    }
                }

                override fun onIceConnectionStateChanged(state: EngineIceState) {
                    scope.launch { handleIceStateChanged(callId, state) }
                }

                override fun onRemoteVideoTrackChanged(available: Boolean) {
                    _state.update { if (it.callId == callId) it.copy(hasRemoteVideo = available) else it }
                }

                override fun onAudioRoutesChanged(active: AudioRoute, available: List<AudioRoute>) {
                    _state.update {
                        if (it.callId == callId) it.copy(audioRoute = active, availableAudioRoutes = available) else it
                    }
                    scope.launch { signalMutex.withLock { syncForegroundLocked(startIfNeeded = false) } }
                }

                override fun onCameraFacingChanged(isFront: Boolean) {
                    _state.update { if (it.callId == callId) it.copy(isFrontCamera = isFront) else it }
                }

                override fun onError(message: String) {
                    _state.update { if (it.callId == callId) it.copy(errorMessage = message) else it }
                }
            }
        )
        if (res.isSuccess) {
            engine = created
        } else {
            runCatching { created.dispose() }
        }
        return res
    }

    private fun startObservingCallLocked(callId: String, myUid: String) {
        callObserverJob?.cancel()
        callObserverJob = scope.launch {
            try {
                signaling.observeCall(callId, myUid).collect { session ->
                    handleRemoteCallUpdate(callId, myUid, session)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    if (it.callId == callId) it.copy(errorMessage = e.localizedMessage ?: "Call signaling error.") else it
                }
            }
        }
    }

    private fun startObservingCandidatesLocked(callId: String, myUid: String) {
        if (candidatesObserverJob?.isActive == true) return
        candidatesObserverJob = scope.launch {
            try {
                signaling.observeIceCandidates(callId, myUid).collect { list ->
                    handleRemoteCandidates(callId, myUid, list)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun handleRemoteCallUpdate(callId: String, myUid: String, session: CallSession?) =
        signalMutex.withLock {
            val current = _state.value
            if (current.callId != callId) return@withLock
            if (session == null) {
                if (!current.isTerminal && current.call != null) {
                    finishTerminalLocked("ended", "Call ended.")
                }
                return@withLock
            }

            val isCaller = session.callerId == myUid
            val peerName = if (isCaller) session.calleeName else session.callerName
            val isVideo = session.callType == "video"
            if (session.participantUids.isNotEmpty()) {
                currentParticipantUids = session.participantUids
            }

            if (session.terminal) {
                _state.update {
                    it.copy(
                        call = session,
                        isCaller = isCaller,
                        isVideo = isVideo,
                        peerName = peerName,
                        durationSeconds = maxOf(it.durationSeconds, session.durationSeconds)
                    )
                }
                finishTerminalLocked(session.status, endLabelFor(session.status))
                return@withLock
            }

            val mappedStatus = when {
                current.status == "connected" && session.status != "reconnecting" -> "connected"
                session.status == "reconnecting" -> "reconnecting"
                session.status == "connected" -> "connected"
                session.status == "signaling_active" -> "connecting"
                session.status == "ringing" -> if (current.isLocalAccepted && !isCaller) "connecting" else "ringing"
                else -> current.status
            }

            _state.update {
                it.copy(
                    call = session,
                    isCaller = isCaller,
                    isVideo = isVideo,
                    peerName = peerName,
                    status = mappedStatus
                )
            }

            if (isCaller && session.status != "ringing") {
                ringingTimeoutJob?.cancel()
                ringingTimeoutJob = null
            }

            if (isCaller && engine != null) {
                val answerSdp = session.answerSdp
                if (!answerSdp.isNullOrBlank() && answerSdp != lastAppliedAnswerSdp) {
                    val applied = engine?.setRemoteDescription(SessionDescriptionData("answer", answerSdp))
                    if (applied?.isSuccess == true) {
                        lastAppliedAnswerSdp = answerSdp
                        remoteDescriptionSet = true
                        awaitingIceRestartAnswer = false
                        flushPendingCandidatesLocked()
                    } else if (applied?.isFailure == true) {
                        _state.update {
                            it.copy(errorMessage = applied.exceptionOrNull()?.localizedMessage ?: "Could not apply answer.")
                        }
                    }
                }
            } else if (!isCaller && current.isLocalAccepted && engine != null) {
                val offerSdp = session.offerSdp
                if (!offerSdp.isNullOrBlank() && offerSdp != lastAppliedOfferSdp) {
                    applyOfferAndAnswerLocked(callId, offerSdp, acceptCall = session.status == "ringing")
                }
            }

            syncForegroundLocked(startIfNeeded = false)
        }

    private suspend fun applyOfferAndAnswerLocked(callId: String, offerSdp: String, acceptCall: Boolean) {
        val activeEngine = engine ?: return
        remoteDescriptionSet = false
        val setRemote = activeEngine.setRemoteDescription(SessionDescriptionData("offer", offerSdp))
        if (setRemote.isFailure) {
            _state.update {
                it.copy(errorMessage = setRemote.exceptionOrNull()?.localizedMessage ?: "Could not apply offer.")
            }
            return
        }
        lastAppliedOfferSdp = offerSdp
        remoteDescriptionSet = true
        flushPendingCandidatesLocked()

        val answer = activeEngine.createAnswer().getOrElse { err ->
            _state.update { it.copy(errorMessage = err.localizedMessage ?: "Could not create answer.") }
            return
        }
        activeEngine.setLocalDescription(answer).getOrElse { err ->
            _state.update { it.copy(errorMessage = err.localizedMessage ?: "Could not set local answer.") }
            return
        }
        signaling.publishAnswer(callId, answer.sdp, acceptCall = acceptCall)
    }

    private suspend fun handleRemoteCandidates(
        callId: String,
        myUid: String,
        records: List<IceCandidateRecord>
    ) = signalMutex.withLock {
        if (_state.value.callId != callId || _state.value.isTerminal) return@withLock
        val activeEngine = engine ?: return@withLock
        for (record in records) {
            if (record.senderId == myUid) continue
            val key = record.id.ifBlank { "${record.sdpMid}:${record.sdpMLineIndex}:${record.candidate}" }
            if (!seenCandidateIds.add(key)) continue
            val data = IceCandidateData(record.sdpMid, record.sdpMLineIndex, record.candidate)
            if (remoteDescriptionSet) {
                activeEngine.addIceCandidate(data)
            } else {
                pendingRemoteCandidates.add(data)
            }
        }
    }

    private suspend fun flushPendingCandidatesLocked() {
        val activeEngine = engine ?: return
        if (pendingRemoteCandidates.isEmpty()) return
        val copy = pendingRemoteCandidates.toList()
        pendingRemoteCandidates.clear()
        for (candidate in copy) {
            activeEngine.addIceCandidate(candidate)
        }
    }

    private suspend fun handleIceStateChanged(callId: String, iceState: EngineIceState) = signalMutex.withLock {
        val current = _state.value
        if (current.callId != callId || current.isTerminal) return@withLock

        when (iceState) {
            EngineIceState.CONNECTED, EngineIceState.COMPLETED -> {
                disconnectGraceJob?.cancel()
                disconnectGraceJob = null
                ringingTimeoutJob?.cancel()
                ringingTimeoutJob = null
                lastReportedReconnecting = false
                awaitingIceRestartAnswer = false
                _state.update { it.copy(status = "connected", errorMessage = null) }
                startDurationTimerLocked(callId)
                if (!lastReportedConnected || current.call?.status == "reconnecting") {
                    lastReportedConnected = true
                    signaling.updateCallStatus(callId, "connected", _state.value.durationSeconds)
                }
                syncForegroundLocked(startIfNeeded = false)
            }
            EngineIceState.DISCONNECTED -> {
                if (current.status == "connected" && disconnectGraceJob?.isActive != true) {
                    disconnectGraceJob = scope.launch {
                        delay(disconnectGraceMs)
                        signalMutex.withLock {
                            val latest = _state.value
                            if (latest.callId != callId || latest.isTerminal || latest.status != "connected") {
                                return@withLock
                            }
                            if (latest.isCaller && iceRestartCount < MAX_ICE_RESTARTS && !awaitingIceRestartAnswer) {
                                performIceRestartLocked(callId)
                            } else {
                                _state.update { it.copy(status = "reconnecting") }
                                if (!lastReportedReconnecting) {
                                    lastReportedReconnecting = true
                                    signaling.updateCallStatus(callId, "reconnecting", latest.durationSeconds)
                                }
                                syncForegroundLocked(startIfNeeded = false)
                            }
                        }
                    }
                }
            }
            EngineIceState.FAILED -> {
                disconnectGraceJob?.cancel()
                disconnectGraceJob = null
                if (current.isCaller && iceRestartCount < MAX_ICE_RESTARTS && !awaitingIceRestartAnswer) {
                    performIceRestartLocked(callId)
                } else {
                    val reason = if (!current.hasTurnConfigured) {
                        "Connection failed. Configure a TURN relay server for strict NAT or mobile networks."
                    } else {
                        "Call connection lost."
                    }
                    val target = if (current.isCaller && current.call?.status == "ringing") "cancelled" else "ended"
                    signaling.updateCallStatus(callId, target, current.durationSeconds)
                    finishTerminalLocked(target, reason)
                }
            }
            EngineIceState.NEW, EngineIceState.CHECKING, EngineIceState.CLOSED -> Unit
        }
    }

    private suspend fun performIceRestartLocked(callId: String) {
        val activeEngine = engine ?: return
        iceRestartCount += 1L
        awaitingIceRestartAnswer = true
        lastReportedReconnecting = true
        _state.update { it.copy(status = "reconnecting") }
        syncForegroundLocked(startIfNeeded = false)

        val offer = activeEngine.createOffer(iceRestart = true).getOrElse { err ->
            _state.update { it.copy(errorMessage = err.localizedMessage ?: "ICE restart failed.") }
            awaitingIceRestartAnswer = false
            return
        }
        activeEngine.setLocalDescription(offer).getOrElse {
            awaitingIceRestartAnswer = false
            return
        }
        val canMarkReconnecting = _state.value.call?.status in setOf("signaling_active", "connected", "reconnecting")
        signaling.publishOffer(
            callId = callId,
            sdp = offer.sdp,
            iceRestartCount = iceRestartCount,
            markReconnecting = canMarkReconnecting
        )
    }

    private fun startRingingTimeoutLocked(callId: String) {
        ringingTimeoutJob?.cancel()
        ringingTimeoutJob = scope.launch {
            delay(ringingTimeoutMs)
            signalMutex.withLock {
                val current = _state.value
                if (current.callId == callId && current.isCaller &&
                    current.status == "ringing" && (current.call == null || current.call.status == "ringing")
                ) {
                    signaling.updateCallStatus(callId, "missed", 0L)
                    finishTerminalLocked("missed", "No answer.")
                }
            }
        }
    }

    private fun startDurationTimerLocked(callId: String) {
        if (durationTimerJob?.isActive == true) return
        durationTimerJob = scope.launch {
            while (true) {
                delay(1_000L)
                val current = _state.value
                if (current.callId != callId || current.isTerminal) break
                val next = current.durationSeconds + 1L
                _state.update { it.copy(durationSeconds = next) }
                if (next % 5L == 0L) {
                    signalMutex.withLock { syncForegroundLocked(startIfNeeded = false) }
                }
            }
        }
    }

    private fun syncForegroundLocked(startIfNeeded: Boolean) {
        val current = _state.value
        val callId = current.callId ?: return
        if (!current.isOngoing) return
        val statusText = when (current.status) {
            "connected" -> formatCallDuration(current.durationSeconds)
            "reconnecting" -> "Reconnecting…"
            "connecting" -> "Connecting…"
            else -> "Ringing…"
        }
        val useProximity = !current.isVideo && current.audioRoute == AudioRoute.EARPIECE
        if (startIfNeeded || !foregroundStarted) {
            foregroundStarted = true
            foregroundBridge.start(
                callId = callId,
                peerName = current.peerName,
                statusText = statusText,
                isVideo = current.isVideo,
                cameraActive = current.isCameraEnabled,
                isMuted = current.isMuted,
                useProximity = useProximity
            )
        } else {
            foregroundBridge.update(
                callId = callId,
                peerName = current.peerName,
                statusText = statusText,
                isVideo = current.isVideo,
                cameraActive = current.isCameraEnabled,
                isMuted = current.isMuted,
                useProximity = useProximity
            )
        }
    }

    private fun finishTerminalLocked(status: String, reason: String) {
        val preserved = _state.value.copy(
            status = status,
            isCameraEnabled = false,
            hasRemoteVideo = false,
            endReason = reason
        )
        teardownLocked()
        _state.value = preserved
    }

    private fun teardownLocked() {
        ringingTimeoutJob?.cancel()
        ringingTimeoutJob = null
        disconnectGraceJob?.cancel()
        disconnectGraceJob = null
        durationTimerJob?.cancel()
        durationTimerJob = null
        callObserverJob?.cancel()
        callObserverJob = null
        candidatesObserverJob?.cancel()
        candidatesObserverJob = null
        runCatching { engine?.dispose() }
        engine = null
        remoteDescriptionSet = false
        pendingRemoteCandidates.clear()
        seenCandidateIds.clear()
        lastAppliedOfferSdp = null
        lastAppliedAnswerSdp = null
        iceRestartCount = 0L
        lastReportedConnected = false
        lastReportedReconnecting = false
        awaitingIceRestartAnswer = false
        currentParticipantUids = emptyList()
        if (foregroundStarted) {
            foregroundStarted = false
            foregroundBridge.stop()
        }
    }

    private fun endLabelFor(status: String): String = when (status) {
        "rejected" -> "Call declined."
        "missed" -> "No answer."
        "cancelled" -> "Call cancelled."
        else -> "Call ended."
    }

    private fun formatCallDuration(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0L)
        val hrs = s / 3600L
        val mins = (s % 3600L) / 60L
        val secs = s % 60L
        return if (hrs > 0L) "%d:%02d:%02d".format(hrs, mins, secs)
        else "%02d:%02d".format(mins, secs)
    }
}

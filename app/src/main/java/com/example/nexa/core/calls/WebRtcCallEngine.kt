package com.example.nexa.core.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class WebRtcCallEngine(context: Context) : CallEngine {

    companion object {
        private val factoryInitialized = AtomicBoolean(false)
        private const val LOCAL_STREAM_ID = "nexa_local_stream"
        private const val AUDIO_TRACK_ID = "nexa_audio_0"
        private const val VIDEO_TRACK_ID = "nexa_video_0"
        private const val CAPTURE_WIDTH = 640
        private const val CAPTURE_HEIGHT = 480
        private const val CAPTURE_FPS = 24
    }

    private val appContext = context.applicationContext
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nexa-webrtc").apply { isDaemon = true }
    }
    private val stateLock = ReentrantLock()
    private val disposed = AtomicBoolean(false)

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var capturerRunning = false
    private var isVideoCall = false
    private var isFrontCamera = true
    private var listener: CallEngine.Listener? = null
    private var audioRouter: CallAudioRouter? = null

    private var localSink: VideoSink? = null
    private var remoteSink: VideoSink? = null

    val eglContext: EglBase.Context?
        get() = stateLock.withLock { if (disposed.get()) null else eglBase?.eglBaseContext }

    override suspend fun initialize(
        iceServers: List<IceServerSpec>,
        isVideo: Boolean,
        enableCamera: Boolean,
        listener: CallEngine.Listener
    ): Result<Unit> = runOnEngine {
        if (disposed.get()) error("Call engine was already disposed.")
        this.listener = listener
        this.isVideoCall = isVideo

        if (factoryInitialized.compareAndSet(false, true)) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
        }

        val egl = EglBase.create()
        val adm = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .createAudioDeviceModule()

        val pcf = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()

        val rtcConfig = PeerConnection.RTCConfiguration(IceServerConfig.toWebRtcIceServers(iceServers)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }

        val pc = pcf.createPeerConnection(rtcConfig, createObserver())
            ?: error("Could not create WebRTC PeerConnection.")

        val aConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        }
        val aSource = pcf.createAudioSource(aConstraints)
        val aTrack = pcf.createAudioTrack(AUDIO_TRACK_ID, aSource).apply { setEnabled(true) }
        pc.addTrack(aTrack, listOf(LOCAL_STREAM_ID))

        var vSource: VideoSource? = null
        var vTrack: VideoTrack? = null
        if (isVideo) {
            vSource = pcf.createVideoSource(false)
            vTrack = pcf.createVideoTrack(VIDEO_TRACK_ID, vSource).apply { setEnabled(false) }
            pc.addTrack(vTrack, listOf(LOCAL_STREAM_ID))
        }

        stateLock.withLock {
            eglBase = egl
            audioDeviceModule = adm
            factory = pcf
            peerConnection = pc
            audioSource = aSource
            localAudioTrack = aTrack
            videoSource = vSource
            localVideoTrack = vTrack
            localSink?.let { sink -> vTrack?.addSink(sink) }
        }

        val router = CallAudioRouter(appContext) { active, available ->
            this.listener?.onAudioRoutesChanged(active, available)
        }
        audioRouter = router
        router.start(defaultSpeaker = isVideo)

        if (isVideo && enableCamera) {
            startCameraInternal()
        }
    }

    override suspend fun createOffer(iceRestart: Boolean): Result<SessionDescriptionData> {
        val deferred = CompletableDeferred<Result<SessionDescriptionData>>()
        submit {
            val pc = peerConnection
            if (pc == null || disposed.get()) {
                deferred.complete(Result.failure(IllegalStateException("PeerConnection is not ready.")))
                return@submit
            }
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
                if (iceRestart) {
                    mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
                }
            }
            pc.createOffer(createSdpObserver(deferred), constraints)
        }
        return deferred.await()
    }

    override suspend fun createAnswer(): Result<SessionDescriptionData> {
        val deferred = CompletableDeferred<Result<SessionDescriptionData>>()
        submit {
            val pc = peerConnection
            if (pc == null || disposed.get()) {
                deferred.complete(Result.failure(IllegalStateException("PeerConnection is not ready.")))
                return@submit
            }
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
            }
            pc.createAnswer(createSdpObserver(deferred), constraints)
        }
        return deferred.await()
    }

    override suspend fun setLocalDescription(description: SessionDescriptionData): Result<Unit> {
        val deferred = CompletableDeferred<Result<Unit>>()
        submit {
            val pc = peerConnection
            if (pc == null || disposed.get()) {
                deferred.complete(Result.failure(IllegalStateException("PeerConnection is not ready.")))
                return@submit
            }
            val sdpType = parseSdpType(description.type)
            pc.setLocalDescription(setSdpObserver(deferred), SessionDescription(sdpType, description.sdp))
        }
        return deferred.await()
    }

    override suspend fun setRemoteDescription(description: SessionDescriptionData): Result<Unit> {
        val deferred = CompletableDeferred<Result<Unit>>()
        submit {
            val pc = peerConnection
            if (pc == null || disposed.get()) {
                deferred.complete(Result.failure(IllegalStateException("PeerConnection is not ready.")))
                return@submit
            }
            val sdpType = parseSdpType(description.type)
            pc.setRemoteDescription(setSdpObserver(deferred), SessionDescription(sdpType, description.sdp))
        }
        return deferred.await()
    }

    override suspend fun addIceCandidate(candidate: IceCandidateData): Result<Unit> = runOnEngine {
        val pc = peerConnection ?: return@runOnEngine
        if (disposed.get()) return@runOnEngine
        pc.addIceCandidate(IceCandidate(candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp))
    }

    override fun setMicrophoneEnabled(enabled: Boolean) {
        submit {
            localAudioTrack?.setEnabled(enabled)
        }
    }

    override fun setCameraEnabled(enabled: Boolean): Result<Unit> {
        if (!isVideoCall && enabled) {
            return Result.failure(IllegalStateException("Video is only enabled for video calls."))
        }
        if (enabled) {
            val hasCam = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (!hasCam) {
                return Result.failure(SecurityException("Camera permission is required to turn on video."))
            }
        }
        submit {
            if (enabled) {
                startCameraInternal()
            } else {
                stopCameraInternal()
            }
        }
        return Result.success(Unit)
    }

    override fun switchCamera() {
        submit {
            val capturer = videoCapturer ?: return@submit
            if (!capturerRunning) return@submit
            capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFront: Boolean) {
                    isFrontCamera = isFront
                    listener?.onCameraFacingChanged(isFront)
                }

                override fun onCameraSwitchError(errorDescription: String?) {
                    listener?.onError(errorDescription ?: "Could not switch camera.")
                }
            })
        }
    }

    override fun setAudioRoute(route: AudioRoute) {
        submit {
            audioRouter?.setRoute(route)
        }
    }

    fun attachLocalRenderer(sink: VideoSink) {
        stateLock.withLock {
            localSink?.let { old -> localVideoTrack?.removeSink(old) }
            localSink = sink
            if (!disposed.get()) localVideoTrack?.addSink(sink)
        }
    }

    fun detachLocalRenderer(sink: VideoSink) {
        stateLock.withLock {
            if (localSink === sink) {
                localVideoTrack?.removeSink(sink)
                localSink = null
            }
        }
    }

    fun attachRemoteRenderer(sink: VideoSink) {
        stateLock.withLock {
            remoteSink?.let { old -> remoteVideoTrack?.removeSink(old) }
            remoteSink = sink
            if (!disposed.get()) remoteVideoTrack?.addSink(sink)
        }
    }

    fun detachRemoteRenderer(sink: VideoSink) {
        stateLock.withLock {
            if (remoteSink === sink) {
                remoteVideoTrack?.removeSink(sink)
                remoteSink = null
            }
        }
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        listener = null
        executor.execute {
            runCatching { audioRouter?.release() }
            audioRouter = null
            stateLock.withLock {
                localSink?.let { s -> runCatching { localVideoTrack?.removeSink(s) } }
                remoteSink?.let { s -> runCatching { remoteVideoTrack?.removeSink(s) } }
                localSink = null
                remoteSink = null
                remoteVideoTrack = null
            }
            if (capturerRunning) {
                runCatching { videoCapturer?.stopCapture() }
                capturerRunning = false
            }
            runCatching { videoCapturer?.dispose() }
            videoCapturer = null
            runCatching { surfaceTextureHelper?.dispose() }
            surfaceTextureHelper = null
            runCatching { peerConnection?.close() }
            runCatching { peerConnection?.dispose() }
            peerConnection = null
            runCatching { localAudioTrack?.dispose() }
            localAudioTrack = null
            runCatching { audioSource?.dispose() }
            audioSource = null
            runCatching { localVideoTrack?.dispose() }
            localVideoTrack = null
            runCatching { videoSource?.dispose() }
            videoSource = null
            runCatching { factory?.dispose() }
            factory = null
            runCatching { audioDeviceModule?.release() }
            audioDeviceModule = null
            stateLock.withLock {
                runCatching { eglBase?.release() }
                eglBase = null
            }
        }
        executor.shutdown()
    }

    private fun startCameraInternal() {
        if (disposed.get()) return
        val vSource = videoSource ?: return
        val egl = eglBase ?: return
        if (videoCapturer == null) {
            val created = createCameraCapturer()
            if (created == null) {
                listener?.onError("No usable camera found on this device.")
                return
            }
            val (capturer, front) = created
            isFrontCamera = front
            val helper = SurfaceTextureHelper.create("nexa-capture", egl.eglBaseContext)
            capturer.initialize(helper, appContext, vSource.capturerObserver)
            surfaceTextureHelper = helper
            videoCapturer = capturer
            listener?.onCameraFacingChanged(front)
        }
        if (!capturerRunning) {
            runCatching {
                videoCapturer?.startCapture(CAPTURE_WIDTH, CAPTURE_HEIGHT, CAPTURE_FPS)
                capturerRunning = true
            }.onFailure { err ->
                listener?.onError(err.localizedMessage ?: "Could not start camera capture.")
            }
        }
        localVideoTrack?.setEnabled(capturerRunning)
    }

    private fun stopCameraInternal() {
        localVideoTrack?.setEnabled(false)
        if (capturerRunning) {
            runCatching { videoCapturer?.stopCapture() }
            capturerRunning = false
        }
    }

    private fun createCameraCapturer(): Pair<CameraVideoCapturer, Boolean>? {
        val enumerator = if (Camera2Enumerator.isSupported(appContext)) {
            Camera2Enumerator(appContext)
        } else {
            Camera1Enumerator(false)
        }
        val names = enumerator.deviceNames
        val frontName = names.firstOrNull { enumerator.isFrontFacing(it) }
        if (frontName != null) {
            enumerator.createCapturer(frontName, null)?.let { return it to true }
        }
        for (name in names) {
            if (!enumerator.isFrontFacing(name)) {
                enumerator.createCapturer(name, null)?.let { return it to false }
            }
        }
        return null
    }

    private fun createObserver(): PeerConnection.Observer = object : PeerConnection.Observer {
        override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
            val mapped = when (newState) {
                PeerConnection.IceConnectionState.NEW -> EngineIceState.NEW
                PeerConnection.IceConnectionState.CHECKING -> EngineIceState.CHECKING
                PeerConnection.IceConnectionState.CONNECTED -> EngineIceState.CONNECTED
                PeerConnection.IceConnectionState.COMPLETED -> EngineIceState.COMPLETED
                PeerConnection.IceConnectionState.DISCONNECTED -> EngineIceState.DISCONNECTED
                PeerConnection.IceConnectionState.FAILED -> EngineIceState.FAILED
                PeerConnection.IceConnectionState.CLOSED -> EngineIceState.CLOSED
                null -> return
            }
            listener?.onIceConnectionStateChanged(mapped)
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

        override fun onIceCandidate(candidate: IceCandidate?) {
            if (candidate == null || disposed.get()) return
            listener?.onLocalIceCandidate(
                IceCandidateData(
                    sdpMid = candidate.sdpMid.orEmpty(),
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    sdp = candidate.sdp
                )
            )
        }

        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onDataChannel(dataChannel: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit

        override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
            handleRemoteTrack(receiver?.track())
        }

        override fun onTrack(transceiver: RtpTransceiver?) {
            handleRemoteTrack(transceiver?.receiver?.track())
        }
    }

    private fun handleRemoteTrack(track: MediaStreamTrack?) {
        val videoTrack = track as? VideoTrack ?: return
        stateLock.withLock {
            if (disposed.get() || remoteVideoTrack === videoTrack) return
            remoteSink?.let { sink -> remoteVideoTrack?.removeSink(sink) }
            remoteVideoTrack = videoTrack
            videoTrack.setEnabled(true)
            remoteSink?.let { sink -> videoTrack.addSink(sink) }
        }
        listener?.onRemoteVideoTrackChanged(true)
    }

    private fun parseSdpType(raw: String): SessionDescription.Type =
        if (raw.equals("answer", ignoreCase = true)) SessionDescription.Type.ANSWER
        else SessionDescription.Type.OFFER

    private fun createSdpObserver(deferred: CompletableDeferred<Result<SessionDescriptionData>>) =
        object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp == null) {
                    deferred.complete(Result.failure(IllegalStateException("Empty SDP generated.")))
                } else {
                    val type = if (sdp.type == SessionDescription.Type.ANSWER) "answer" else "offer"
                    deferred.complete(Result.success(SessionDescriptionData(type, sdp.description)))
                }
            }

            override fun onCreateFailure(error: String?) {
                deferred.complete(Result.failure(IllegalStateException(error ?: "Failed to create SDP.")))
            }

            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }

    private fun setSdpObserver(deferred: CompletableDeferred<Result<Unit>>) =
        object : SdpObserver {
            override fun onSetSuccess() {
                deferred.complete(Result.success(Unit))
            }

            override fun onSetFailure(error: String?) {
                deferred.complete(Result.failure(IllegalStateException(error ?: "Failed to apply SDP.")))
            }

            override fun onCreateSuccess(sdp: SessionDescription?) = Unit
            override fun onCreateFailure(error: String?) = Unit
        }

    private fun submit(block: () -> Unit) {
        if (disposed.get() || executor.isShutdown) return
        runCatching { executor.execute(block) }
    }

    private suspend fun <T> runOnEngine(block: () -> T): Result<T> = withContext(Dispatchers.Default) {
        if (disposed.get() || executor.isShutdown) {
            return@withContext Result.failure(IllegalStateException("Call engine is disposed."))
        }
        val deferred = CompletableDeferred<Result<T>>()
        try {
            executor.execute {
                deferred.complete(runCatching(block))
            }
        } catch (e: Exception) {
            deferred.complete(Result.failure(e))
        }
        deferred.await()
    }
}

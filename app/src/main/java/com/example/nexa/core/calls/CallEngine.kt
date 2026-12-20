package com.example.nexa.core.calls

enum class AudioRoute(val label: String) {
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED("Headset")
}

enum class EngineIceState {
    NEW,
    CHECKING,
    CONNECTED,
    COMPLETED,
    DISCONNECTED,
    FAILED,
    CLOSED
}

data class SessionDescriptionData(
    val type: String, // "offer" | "answer"
    val sdp: String
)

data class IceCandidateData(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val sdp: String
)

interface CallEngine {
    interface Listener {
        fun onLocalIceCandidate(candidate: IceCandidateData)
        fun onIceConnectionStateChanged(state: EngineIceState)
        fun onRemoteVideoTrackChanged(available: Boolean)
        fun onAudioRoutesChanged(active: AudioRoute, available: List<AudioRoute>)
        fun onCameraFacingChanged(isFront: Boolean)
        fun onError(message: String)
    }

    suspend fun initialize(
        iceServers: List<IceServerSpec>,
        isVideo: Boolean,
        enableCamera: Boolean,
        listener: Listener
    ): Result<Unit>

    suspend fun createOffer(iceRestart: Boolean = false): Result<SessionDescriptionData>
    suspend fun createAnswer(): Result<SessionDescriptionData>
    suspend fun setLocalDescription(description: SessionDescriptionData): Result<Unit>
    suspend fun setRemoteDescription(description: SessionDescriptionData): Result<Unit>
    suspend fun addIceCandidate(candidate: IceCandidateData): Result<Unit>

    fun setMicrophoneEnabled(enabled: Boolean)
    fun setCameraEnabled(enabled: Boolean): Result<Unit>
    fun switchCamera()
    fun setAudioRoute(route: AudioRoute)
    fun dispose()
}

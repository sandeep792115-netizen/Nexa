package com.example.nexa.data.calls

import com.example.nexa.domain.model.CallSession
import com.example.nexa.domain.model.IceCandidateRecord
import kotlinx.coroutines.flow.Flow

interface CallSignalingGateway {
    fun observeCalls(uid: String): Flow<List<CallSession>>
    fun observeCall(callId: String, uid: String): Flow<CallSession?>

    suspend fun startCall(
        conversationId: String,
        callerName: String,
        calleeId: String,
        calleeName: String,
        callType: String
    ): Result<String>

    suspend fun publishOffer(
        callId: String,
        sdp: String,
        iceRestartCount: Long = 0L,
        markReconnecting: Boolean = false
    ): Result<Unit>

    suspend fun publishAnswer(
        callId: String,
        sdp: String,
        acceptCall: Boolean = false
    ): Result<Unit>

    suspend fun addIceCandidate(
        callId: String,
        participantUids: List<String>,
        role: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit>

    fun observeIceCandidates(callId: String, uid: String): Flow<List<IceCandidateRecord>>

    suspend fun updateCallStatus(
        callId: String,
        newStatus: String,
        durationSeconds: Long = 0L
    ): Result<Unit>
}

package com.example.nexa.core.calls

import com.example.BuildConfig
import com.example.nexa.core.common.Validators
import org.webrtc.PeerConnection
import java.util.Locale

data class IceServerSpec(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
) {
    val isTurn: Boolean
        get() = urls.any {
            val lower = it.lowercase(Locale.US)
            lower.startsWith("turn:") || lower.startsWith("turns:")
        }
}

object IceServerConfig {
    private val DEFAULT_STUN_URLS = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302"
    )

    fun isConfiguredSecret(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        return !trimmed.startsWith("YOUR_TURN_", ignoreCase = true)
    }

    fun hasBuildConfigTurnCredentials(): Boolean =
        isConfiguredSecret(BuildConfig.TURN_USERNAME) && isConfiguredSecret(BuildConfig.TURN_CREDENTIAL)

    fun resolveSpecs(
        customStunUrl: String?,
        customTurnUrl: String?,
        buildTurnUrlsRaw: String?,
        buildTurnUsername: String?,
        buildTurnCredential: String?
    ): List<IceServerSpec> {
        val result = mutableListOf<IceServerSpec>()
        val stunSet = linkedSetOf<String>()
        stunSet.addAll(DEFAULT_STUN_URLS)
        customStunUrl?.trim()?.takeIf { Validators.isSafeIceUrl(it, allowTurn = false) }?.let {
            stunSet.add(it)
        }
        stunSet.forEach { url -> result.add(IceServerSpec(urls = listOf(url))) }

        val username = buildTurnUsername?.trim()?.takeIf { isConfiguredSecret(it) }
        val credential = buildTurnCredential?.trim()?.takeIf { isConfiguredSecret(it) }

        val buildTurnUrls = linkedSetOf<String>()
        buildTurnUrlsRaw.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { isConfiguredSecret(it) && Validators.isSafeIceUrl(it, allowTurn = true) && isTurnUrl(it) }
            .forEach { buildTurnUrls.add(it) }

        // Only send build-configured credentials to build-configured TURN URLs.
        // Never leak them to arbitrary user-entered custom TURN URLs.
        if (buildTurnUrls.isNotEmpty() && username != null && credential != null) {
            result.add(
                IceServerSpec(
                    urls = buildTurnUrls.toList(),
                    username = username,
                    credential = credential
                )
            )
        } else {
            val custom = customTurnUrl?.trim()
                ?.takeIf { isConfiguredSecret(it) && Validators.isSafeIceUrl(it, allowTurn = true) && isTurnUrl(it) }
            if (custom != null) {
                result.add(IceServerSpec(urls = listOf(custom)))
            }
        }
        return result
    }

    fun fromEnvironment(customStunUrl: String? = null, customTurnUrl: String? = null): List<IceServerSpec> =
        resolveSpecs(
            customStunUrl = customStunUrl,
            customTurnUrl = customTurnUrl,
            buildTurnUrlsRaw = BuildConfig.TURN_SERVER_URL,
            buildTurnUsername = BuildConfig.TURN_USERNAME,
            buildTurnCredential = BuildConfig.TURN_CREDENTIAL
        )

    fun hasTurnWithCredentials(specs: List<IceServerSpec>): Boolean =
        specs.any { it.isTurn && !it.username.isNullOrBlank() && !it.credential.isNullOrBlank() }

    fun toWebRtcIceServers(specs: List<IceServerSpec>): List<PeerConnection.IceServer> =
        specs.map { spec ->
            val builder = PeerConnection.IceServer.builder(spec.urls)
            if (!spec.username.isNullOrBlank()) builder.setUsername(spec.username)
            if (!spec.credential.isNullOrBlank()) builder.setPassword(spec.credential)
            builder.createIceServer()
        }

    private fun isTurnUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.startsWith("turn:") || lower.startsWith("turns:")
    }
}

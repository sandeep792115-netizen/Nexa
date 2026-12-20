package com.example

import com.example.nexa.core.calls.IceServerConfig
import com.example.nexa.core.common.Validators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAndCallUnitTest {

    @Test
    fun `isSafeMediaUrl allows only configured Firebase Storage bucket HTTPS URLs`() {
        val validApp = "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/conversations%2Fc1%2Fmessages%2Fu1%2Fm1.jpg?alt=media&token=abc-123"
        val validAppspot = "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.appspot.com/o/file_1.mp4?alt=media"
        assertTrue(Validators.isSafeMediaUrl(validApp))
        assertTrue(Validators.isSafeMediaUrl(validAppspot))

        assertFalse(Validators.isSafeMediaUrl("https://firebasestorage.googleapis.com/v0/b/other-project.firebasestorage.app/o/a.jpg"))
        assertFalse(Validators.isSafeMediaUrl("https://firebasestorage.googleapis.com.evil.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/a.jpg"))
        assertFalse(Validators.isSafeMediaUrl("https://evil.com/https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/a.jpg"))
        assertFalse(Validators.isSafeMediaUrl("http://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/a.jpg"))
        assertFalse(Validators.isSafeMediaUrl("https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/bad space.jpg"))
        assertFalse(Validators.isSafeMediaUrl("   "))
        assertFalse(Validators.isSafeMediaUrl(null))

        val tooLong = "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/" +
            "a".repeat(Validators.MAX_MEDIA_URL_LENGTH)
        assertFalse(Validators.isSafeMediaUrl(tooLong))
    }

    @Test
    fun `isSafeIceUrl validates scheme, allowTurn flag, placeholders, and whitespace`() {
        assertTrue(Validators.isSafeIceUrl("stun:stun.l.google.com:19302"))
        assertTrue(Validators.isSafeIceUrl("STUNS:stun.example.com:5349", allowTurn = false))
        assertTrue(Validators.isSafeIceUrl("turn:turn.example.com:3478?transport=tcp", allowTurn = true))
        assertTrue(Validators.isSafeIceUrl("turns:turn.example.com:5349", allowTurn = true))

        assertFalse(Validators.isSafeIceUrl("turn:turn.example.com:3478", allowTurn = false))
        assertFalse(Validators.isSafeIceUrl("turns:turn.example.com:5349", allowTurn = false))
        assertFalse(Validators.isSafeIceUrl("YOUR_TURN_SERVER_URL"))
        assertFalse(Validators.isSafeIceUrl("https://turn.example.com:5349"))
        assertFalse(Validators.isSafeIceUrl("stun:bad host:19302"))
        assertFalse(Validators.isSafeIceUrl("  "))
        assertFalse(Validators.isSafeIceUrl(null))
    }

    @Test
    fun `safeExtensionForMime, messageTypeForMime, and sanitizeFileName handle edge cases`() {
        assertEquals("jpg", Validators.safeExtensionForMime("IMAGE/JPEG; charset=utf-8"))
        assertEquals("m4a", Validators.safeExtensionForMime("audio/mp4"))
        assertEquals("mp4", Validators.safeExtensionForMime("video/mp4"))
        assertEquals("pdf", Validators.safeExtensionForMime("application/pdf"))
        assertEquals("bin", Validators.safeExtensionForMime("application/x-unknown"))
        assertEquals("bin", Validators.safeExtensionForMime(null))

        assertEquals("image", Validators.messageTypeForMime("image/webp"))
        assertEquals("video", Validators.messageTypeForMime("video/webm"))
        assertEquals("audio", Validators.messageTypeForMime("audio/mpeg", isVoiceNote = false))
        assertEquals("voice_note", Validators.messageTypeForMime("audio/mp4", isVoiceNote = true))
        assertEquals("document", Validators.messageTypeForMime("application/pdf"))

        assertEquals("photo.jpg", Validators.sanitizeFileName("../../etc/photo.jpg"))
        assertEquals("doc_pdf", Validators.sanitizeFileName("C:\\temp\\doc..pdf"))
        assertEquals("env", Validators.sanitizeFileName(".env"))
        assertEquals("a_b_c_d.txt", Validators.sanitizeFileName("a<b>c:d.txt"))
        assertEquals("fallback.bin", Validators.sanitizeFileName("   ", "fallback.bin"))
        val dots = Validators.sanitizeFileName("...", "fallback")
        assertFalse(dots.contains(".."))
    }

    @Test
    fun `IceServerConfig resolveSpecs resolves STUN defaults, placeholders, build TURN, and custom overrides`() {
        val defaultOnly = IceServerConfig.resolveSpecs(
            customStunUrl = null,
            customTurnUrl = null,
            buildTurnUrlsRaw = "YOUR_TURN_SERVER_URL",
            buildTurnUsername = "YOUR_TURN_USERNAME",
            buildTurnCredential = "YOUR_TURN_CREDENTIAL"
        )
        assertEquals(2, defaultOnly.size)
        assertFalse(IceServerConfig.hasTurnWithCredentials(defaultOnly))

        val withBuildTurn = IceServerConfig.resolveSpecs(
            customStunUrl = "stun:custom.example.com:3478",
            customTurnUrl = "turn:ignored-custom.example.com:3478",
            buildTurnUrlsRaw = "turn:t1.example.com:3478, turns:t2.example.com:5349",
            buildTurnUsername = "alice_turn",
            buildTurnCredential = "secret_cred"
        )
        assertTrue(IceServerConfig.hasTurnWithCredentials(withBuildTurn))
        assertEquals(4, withBuildTurn.size)
        val turnSpec = withBuildTurn.first { it.isTurn }
        assertEquals(listOf("turn:t1.example.com:3478", "turns:t2.example.com:5349"), turnSpec.urls)
        assertEquals("alice_turn", turnSpec.username)
        assertEquals("secret_cred", turnSpec.credential)

        val customTurnWithCreds = IceServerConfig.resolveSpecs(
            customStunUrl = "turn:not-a-stun.example.com:3478",
            customTurnUrl = "turns:fallback.example.com:5349",
            buildTurnUrlsRaw = "",
            buildTurnUsername = "u",
            buildTurnCredential = "p"
        )
        assertEquals(3, customTurnWithCreds.size) // 2 default STUN (turn rejected in customStun) + 1 unauthenticated custom TURN
        assertFalse(IceServerConfig.hasTurnWithCredentials(customTurnWithCreds))
        assertTrue(customTurnWithCreds.any { it.isTurn })
        assertEquals(listOf("turns:fallback.example.com:5349"), customTurnWithCreds.last().urls)
        assertEquals(null, customTurnWithCreds.last().username)
        assertEquals(null, customTurnWithCreds.last().credential)

        val customTurnNoCreds = IceServerConfig.resolveSpecs(
            customStunUrl = null,
            customTurnUrl = "turns:fallback.example.com:5349",
            buildTurnUrlsRaw = "",
            buildTurnUsername = "YOUR_TURN_USERNAME",
            buildTurnCredential = ""
        )
        assertEquals(3, customTurnNoCreds.size)
        assertFalse(IceServerConfig.hasTurnWithCredentials(customTurnNoCreds))
    }
}

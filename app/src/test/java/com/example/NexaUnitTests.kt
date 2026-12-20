package com.example

import com.example.nexa.core.common.Validators
import com.example.nexa.core.database.PendingMessageEntity
import com.example.nexa.core.database.filterUnconfirmedPendingMessages
import com.example.nexa.core.security.PrivacySanitizer
import com.example.nexa.domain.model.ConversationType
import com.example.nexa.domain.model.Message
import com.example.nexa.domain.model.MessageType
import com.example.nexa.domain.model.compareTimestamps
import com.example.nexa.domain.model.sortMessagesChronologically
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaUnitTests {

    @Test
    fun `username validation accepts valid handles and rejects invalid ones`() {
        assertTrue(Validators.validateUsername("alex_dev99").valid)
        assertTrue(Validators.validateUsername("@Alex_Dev").valid)
        assertEquals("alex_dev", Validators.normalizeUsername("  @Alex_Dev  "))
        assertFalse(Validators.validateUsername("ab").valid)
        assertFalse(Validators.validateUsername("a".repeat(25)).valid)
        assertFalse(Validators.validateUsername("bad-handle!").valid)
        assertFalse(Validators.validateUsername("has space").valid)
    }

    @Test
    fun `display name bio and message length checks enforce limits`() {
        assertFalse(Validators.validateDisplayName("   ").valid)
        assertTrue(Validators.validateDisplayName("Maya Lin").valid)
        assertFalse(Validators.validateDisplayName("M".repeat(61)).valid)

        assertTrue(Validators.validateBio("a".repeat(240)).valid)
        assertFalse(Validators.validateBio("a".repeat(241)).valid)

        assertFalse(Validators.validateMessageBody("   ").valid)
        assertTrue(Validators.validateMessageBody("Hello Nexa").valid)
        assertFalse(Validators.validateMessageBody("x".repeat(4001)).valid)
    }

    @Test
    fun `safe https url check blocks non-https schemes`() {
        assertTrue(Validators.isSafeHttpsUrl("https://lh3.googleusercontent.com/photo.jpg"))
        assertFalse(Validators.isSafeHttpsUrl("http://example.com/a.jpg"))
        assertFalse(Validators.isSafeHttpsUrl("javascript:alert(1)"))
        assertFalse(Validators.isSafeHttpsUrl("file:///etc/passwd"))
        assertFalse(Validators.isSafeHttpsUrl(null))
    }

    @Test
    fun `direct conversation ID is deterministic and symmetric`() {
        val ab = Validators.directConversationId("uid_alpha", "uid_beta")
        val ba = Validators.directConversationId("uid_beta", "uid_alpha")
        assertEquals(ab, ba)
        assertEquals("dm_uid_alpha_uid_beta", ab)
        assertEquals("saved_uid_alpha", Validators.savedConversationId("uid_alpha"))
    }

    @Test
    fun `attachment validator enforces mime size and prevents traversal`() {
        assertTrue(Validators.validateAttachment("image/jpeg", 1024L, "photo.jpg").valid)
        assertTrue(Validators.validateAttachment("application/pdf", 5000L, "doc.pdf").valid)
        assertFalse(Validators.validateAttachment("application/x-msdownload", 100L, "app.exe").valid)
        assertFalse(Validators.validateAttachment("image/png", 0L, "empty.png").valid)
        assertFalse(Validators.validateAttachment("image/png", Validators.MAX_IMAGE_BYTES + 1, "huge.png").valid)
        assertFalse(Validators.validateAttachment("text/plain", 10L, "../secret.txt").valid)
        assertFalse(Validators.validateAttachment("text/plain", 10L, "dir/file.txt").valid)
    }

    @Test
    fun `invite code uses expected length and safe alphabet`() {
        val code = Validators.generateInviteCode()
        assertEquals(16, code.length)
        assertTrue(code.all { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" })
    }

    @Test
    fun `generateSortableMessageId is valid monotonic and sorts after legacy hex UUIDs`() {
        val legacyMax = "msg_ffffffffffffffffffffffff"
        val id1 = Validators.generateSortableMessageId(epochMs = 1_700_000_000_000L, sequence = 1L)
        val id2 = Validators.generateSortableMessageId(epochMs = 1_700_000_000_000L, sequence = 2L)
        val id3 = Validators.generateSortableMessageId(epochMs = 1_700_000_000_001L, sequence = 0L)

        assertTrue(Validators.isValidId(id1))
        assertTrue(Validators.isValidId(id2))
        assertTrue(Validators.isValidId(id3))
        assertTrue("Expected $id1 > $legacyMax", id1 > legacyMax)
        assertTrue("Expected $id2 > $id1", id2 > id1)
        assertTrue("Expected $id3 > $id2", id3 > id2)
    }

    @Test
    fun `compareTimestamps compares seconds nanoseconds and null safely`() {
        assertEquals(0, compareTimestamps(null, null))
        assertTrue(compareTimestamps(null, Timestamp(1, 0)) < 0)
        assertTrue(compareTimestamps(Timestamp(1, 0), null) > 0)
        assertTrue(compareTimestamps(Timestamp(10, 100), Timestamp(10, 200)) < 0)
        assertTrue(compareTimestamps(Timestamp(10, 999_999_999), Timestamp(11, 0)) < 0)
        assertEquals(0, compareTimestamps(Timestamp(42, 777), Timestamp(42, 777)))
    }

    @Test
    fun `sortMessagesChronologically orders by timestamp and deduplicates IDs`() {
        val m1 = Message(id = "m1", body = "first", createdAt = Timestamp(100, 0))
        val m2 = Message(id = "m2", body = "second", createdAt = Timestamp(200, 0))
        val m1Dup = Message(id = "m1", body = "first-dup", createdAt = Timestamp(100, 0))
        val mPending = Message(id = "m3", body = "pending", createdAt = null)
        val sorted = sortMessagesChronologically(listOf(mPending, m2, m1, m1Dup))
        assertEquals(listOf("m1", "m2", "m3"), sorted.map { it.id })
    }

    @Test
    fun `sortMessagesChronologically prefers confirmed over pendingWrite and breaks same-timestamp ties`() {
        val sameTs = Timestamp(500, 123_000_000)
        val optimistic = Message(id = "m_a", body = "hi", createdAt = sameTs, clientCreatedAtMs = 1000L, clientSeq = 1L, pendingWrite = true)
        val confirmed = Message(id = "m_a", body = "hi", createdAt = sameTs, clientCreatedAtMs = 1000L, clientSeq = 1L, pendingWrite = false, deliveredToUids = listOf("u1", "u2"))
        val second = Message(id = "m_b", body = "there", createdAt = sameTs, clientCreatedAtMs = 1000L, clientSeq = 2L)
        val third = Message(id = "m_c", body = "friend", createdAt = sameTs, clientCreatedAtMs = 1005L, clientSeq = 1L)
        val legacyNoClient = Message(id = "m_d", body = "legacy", createdAt = sameTs, clientCreatedAtMs = 0L, clientSeq = 0L)

        val sorted = sortMessagesChronologically(listOf(legacyNoClient, third, second, optimistic, confirmed))
        assertEquals(listOf("m_a", "m_b", "m_c", "m_d"), sorted.map { it.id })
        assertFalse(sorted.first().pendingWrite)
        assertEquals(listOf("u1", "u2"), sorted.first().deliveredToUids)

        // Reverse order should still prefer confirmed over pendingWrite
        val reversed = sortMessagesChronologically(listOf(confirmed, optimistic))
        assertEquals(1, reversed.size)
        assertFalse(reversed.first().pendingWrite)
    }

    @Test
    fun `filterUnconfirmedPendingMessages suppresses pending rows present in remote feed`() {
        val remote = listOf(
            Message(id = "msg_1", pendingWrite = true),
            Message(id = "msg_2", pendingWrite = false)
        )
        val pending = listOf(
            PendingMessageEntity("msg_1", "u1", "c1", "A", null, null, null, 1L),
            PendingMessageEntity("msg_2", "u1", "c1", "B", null, null, null, 2L),
            PendingMessageEntity("msg_3", "u1", "c1", "C", null, null, null, 3L)
        )
        val visible = filterUnconfirmedPendingMessages(remote, pending)
        assertEquals(listOf("msg_3"), visible.map { it.messageId })
    }

    @Test
    fun `privacy sanitizer redacts emails and phones and anonymizes speakers`() {
        val redacted = PrivacySanitizer.redactSensitiveText("Reach me at test@example.com or +1 (555) 123-4567.")
        assertTrue(redacted.contains("[redacted-email]"))
        assertTrue(redacted.contains("[redacted-phone]"))
        assertFalse(redacted.contains("test@example.com"))

        val transcript = PrivacySanitizer.anonymizeTranscript(
            listOf("u1" to "Hi!", "u2" to "Hello from u2@mail.org", "u1" to "Great")
        )
        assertTrue(transcript.contains("Speaker 1: Hi!"))
        assertTrue(transcript.contains("Speaker 2: Hello from [redacted-email]"))
        assertTrue(transcript.contains("Speaker 1: Great"))
        assertFalse(transcript.contains("u1"))
    }

    @Test
    fun `enum parsers fall back safely on unknown values`() {
        assertEquals(ConversationType.GROUP, ConversationType.fromRaw("group"))
        assertEquals(ConversationType.DIRECT, ConversationType.fromRaw("unknown"))
        assertEquals(MessageType.POLL, MessageType.fromRaw("poll"))
        assertEquals(MessageType.TEXT, MessageType.fromRaw("unknown"))
    }
}

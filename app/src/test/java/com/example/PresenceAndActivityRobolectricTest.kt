package com.example

import com.example.nexa.core.common.LinkCategory
import com.example.nexa.core.common.LinkUtils
import com.example.nexa.core.common.NexaStickers
import com.example.nexa.core.presence.AggregatedPresence
import com.example.nexa.core.presence.ConnectionState
import com.example.nexa.core.presence.DevicePresenceSession
import com.example.nexa.core.presence.LiveActivity
import com.example.nexa.core.presence.PresenceAggregator
import com.example.nexa.core.presence.PresenceConstants
import com.example.nexa.core.presence.PresenceCoordinator
import com.example.nexa.core.presence.PresenceFormatter
import com.example.nexa.core.presence.PresencePrivacyEvaluator
import com.example.nexa.core.presence.PresenceTransport
import com.example.nexa.core.presence.TypingThrottle
import com.example.nexa.core.presence.VisibilityScope
import com.example.nexa.domain.model.PublicUser
import com.example.nexa.domain.model.StatusUpdate
import com.example.nexa.domain.model.TypingStatus
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class PresenceAndActivityRobolectricTest {

    private class FakePresenceTransport : PresenceTransport {
        val writes = mutableListOf<Triple<String, String, String>>()
        val presenceMap = mutableMapOf<String, MutableStateFlow<AggregatedPresence>>()

        override suspend fun writeSession(
            uid: String,
            deviceId: String,
            state: String,
            expiresAtMs: Long,
            lastHeartbeatMs: Long
        ): Result<Unit> {
            writes.add(Triple(uid, deviceId, state))
            return Result.success(Unit)
        }

        override suspend fun deleteSession(uid: String, deviceId: String): Result<Unit> {
            writes.add(Triple(uid, deviceId, "deleted"))
            return Result.success(Unit)
        }

        override suspend fun pruneStaleSessions(uid: String, sessionIds: List<String>) = Unit

        override fun observeUserPresence(uid: String): Flow<AggregatedPresence> =
            presenceMap.getOrPut(uid) {
                MutableStateFlow(
                    AggregatedPresence(
                        uid = uid,
                        online = false,
                        recentlyActive = false,
                        activeDeviceCount = 0,
                        lastActiveAtMs = null
                    )
                )
            }
    }

    @Test
    fun multiDeviceAggregation_staysOnlineWhileAnyFreshDeviceActive() {
        val now = 1_760_000_000_000L
        val phone = DevicePresenceSession(
            deviceId = "phone",
            state = PresenceConstants.STATE_ONLINE,
            lastHeartbeatMs = now - 10_000L,
            expiresAtMs = now + 140_000L
        )
        val tablet = DevicePresenceSession(
            deviceId = "tablet",
            state = PresenceConstants.STATE_OFFLINE,
            lastHeartbeatMs = now - 60_000L,
            expiresAtMs = now
        )
        val agg = PresenceAggregator.aggregate("u1", listOf(phone, tablet), nowMs = now)
        assertTrue(agg.online)
        assertFalse(agg.recentlyActive)
        assertEquals(1, agg.activeDeviceCount)
        assertEquals(now - 10_000L, agg.lastActiveAtMs)

        // When phone also disconnects within 15 minutes, user becomes recently active.
        val phoneOff = phone.copy(state = PresenceConstants.STATE_OFFLINE, lastHeartbeatMs = now - 120_000L)
        val aggOff = PresenceAggregator.aggregate("u1", listOf(phoneOff, tablet), nowMs = now)
        assertFalse(aggOff.online)
        assertTrue(aggOff.recentlyActive)
        assertEquals(0, aggOff.activeDeviceCount)
    }

    @Test
    fun staleSessions_areFilteredOutAndIdentifiedForPruning() {
        val now = 1_760_000_000_000L
        val crashed = DevicePresenceSession(
            deviceId = "dev_crash",
            state = PresenceConstants.STATE_ONLINE,
            lastHeartbeatMs = now - (PresenceConstants.STALE_SESSION_THRESHOLD_MS + 5_000L),
            expiresAtMs = now - 5_000L
        )
        val expiredByTtl = DevicePresenceSession(
            deviceId = "dev_ttl",
            state = PresenceConstants.STATE_ONLINE,
            lastHeartbeatMs = now - 5_000L,
            expiresAtMs = now - 1L
        )
        val agg = PresenceAggregator.aggregate("u1", listOf(crashed, expiredByTtl), nowMs = now)
        assertFalse(agg.online)
        assertEquals(0, agg.activeDeviceCount)

        val staleIds = PresenceAggregator.findStaleSessionIds(listOf(crashed, expiredByTtl), nowMs = now)
        assertTrue("dev_crash" in staleIds)
        assertTrue("dev_ttl" in staleIds)
    }

    @Test
    fun formatLastSeen_andDetailedFormat_respectTimezoneAndBoundaries() {
        val tz = TimeZone.getTimeZone("UTC")
        val locale = Locale.US
        val cal = Calendar.getInstance(tz, locale).apply {
            set(2026, Calendar.DECEMBER, 19, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis

        assertEquals("Last seen just now", PresenceFormatter.formatLastSeen(now - 20_000L, now, tz, locale))
        assertEquals("Last seen 1 minute ago", PresenceFormatter.formatLastSeen(now - 60_000L, now, tz, locale))
        assertEquals("Last seen 30 minutes ago", PresenceFormatter.formatLastSeen(now - 30 * 60_000L, now, tz, locale))
        assertEquals("Last seen 2 hours ago", PresenceFormatter.formatLastSeen(now - 2 * 3_600_000L, now, tz, locale))

        val yesterday = (cal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 30)
        }.timeInMillis
        assertEquals("Last seen yesterday at 8:30 PM", PresenceFormatter.formatLastSeen(yesterday, now, tz, locale))

        val prevYear = Calendar.getInstance(tz, locale).apply {
            set(2025, Calendar.DECEMBER, 18, 19, 45, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(
            "Last active 18 December 2025 at 7:45 PM",
            PresenceFormatter.formatLastSeen(prevYear, now, tz, locale)
        )
        assertEquals(
            "Last active 18 December 2025 at 7:45 PM",
            PresenceFormatter.formatLastActiveDetailed(prevYear, tz, locale)
        )
    }

    @Test
    fun formatTypingAndActivity_handlesDirectGroupAndStaleStatuses() {
        val now = 1_760_000_000_000L
        fun freshStatus(uid: String, name: String, activity: String = LiveActivity.TYPING.raw) = TypingStatus(
            uid = uid,
            displayName = name,
            typing = true,
            activity = activity,
            clientUpdatedAtMs = now - 1_000L
        )

        assertEquals(
            "Sandeep is typing…",
            PresenceFormatter.formatTypingAndActivity(listOf(freshStatus("u1", "Sandeep")), isGroup = false, nowMs = now)
        )
        assertEquals(
            "2 people are typing…",
            PresenceFormatter.formatTypingAndActivity(
                listOf(freshStatus("u1", "A"), freshStatus("u2", "B")),
                isGroup = true,
                nowMs = now
            )
        )
        assertEquals(
            "Several people are typing…",
            PresenceFormatter.formatTypingAndActivity(
                listOf(freshStatus("u1", "A"), freshStatus("u2", "B"), freshStatus("u3", "C")),
                isGroup = true,
                nowMs = now
            )
        )
        assertEquals(
            "Alex: Recording voice message…",
            PresenceFormatter.formatTypingAndActivity(
                listOf(freshStatus("u1", "Sandeep"), freshStatus("u2", "Alex", LiveActivity.RECORDING_VOICE.raw)),
                isGroup = true,
                nowMs = now
            )
        )
        assertEquals(
            "Uploading a photo…",
            PresenceFormatter.formatTypingAndActivity(
                listOf(freshStatus("u1", "Alex", LiveActivity.UPLOADING_PHOTO.raw)),
                isGroup = false,
                nowMs = now
            )
        )

        val stale = TypingStatus(
            uid = "u1",
            displayName = "Ghost",
            typing = true,
            activity = LiveActivity.TYPING.raw,
            clientUpdatedAtMs = now - (PresenceConstants.TYPING_STALE_TTL_MS + 1_000L)
        )
        assertNull(PresenceFormatter.formatTypingAndActivity(listOf(stale), isGroup = false, nowMs = now))
    }

    @Test
    fun typingThrottle_throttlesRepeatedEventsAndFlushesIdleImmediately() {
        var fakeNow = 10_000L
        val throttle = TypingThrottle(minIntervalMs = 2_500L, clockMs = { fakeNow })

        assertTrue(throttle.shouldSend("c1", LiveActivity.TYPING))
        fakeNow += 500L
        assertFalse(throttle.shouldSend("c1", LiveActivity.TYPING))
        fakeNow += 2_100L
        assertTrue(throttle.shouldSend("c1", LiveActivity.TYPING))
        // Context switch sends immediately
        assertTrue(throttle.shouldSend("c1", LiveActivity.RECORDING_VOICE))
        // Stopping sends immediately once
        assertTrue(throttle.shouldSend("c1", LiveActivity.IDLE))
        assertFalse(throttle.shouldSend("c1", LiveActivity.IDLE))
    }

    @Test
    fun privacyEvaluator_enforcesScopesHideWhileUsingAndBlocks() {
        val now = 1_760_000_000_000L
        val agg = AggregatedPresence(
            uid = "target",
            online = true,
            recentlyActive = false,
            activeDeviceCount = 1,
            lastActiveAtMs = now - 5_000L
        )
        val baseTarget = PublicUser(
            uid = "target",
            onlineVisibility = VisibilityScope.CONTACTS.raw,
            lastSeenVisibility = VisibilityScope.CONTACTS.raw,
            typingVisibility = VisibilityScope.CONTACTS.raw,
            online = true,
            lastSeenAt = Timestamp(java.util.Date(now - 5_000L))
        )

        // Stranger cannot see CONTACTS-only presence or typing
        val strangerView = PresencePrivacyEvaluator.resolveUserPresence(
            target = baseTarget,
            aggregated = agg,
            viewerUid = "stranger",
            targetHasViewerAsContact = false,
            blockedByTarget = false,
            blockedByViewer = false,
            nowMs = now
        )
        assertFalse(strangerView.showGreenDot)
        assertTrue(strangerView.hiddenByPrivacy)
        assertFalse(
            PresencePrivacyEvaluator.canShowTypingFrom(baseTarget, "stranger", false, false, false)
        )

        // Contact sees green dot and typing
        val contactView = PresencePrivacyEvaluator.resolveUserPresence(
            target = baseTarget,
            aggregated = agg,
            viewerUid = "friend",
            targetHasViewerAsContact = true,
            blockedByTarget = false,
            blockedByViewer = false,
            nowMs = now
        )
        assertTrue(contactView.showGreenDot)
        assertEquals("Online", contactView.statusText)
        assertTrue(
            PresencePrivacyEvaluator.canShowTypingFrom(baseTarget, "friend", true, false, false)
        )

        // hideOnlineWhileUsing masks online dot even for Everyone
        val stealthTarget = baseTarget.copy(
            onlineVisibility = VisibilityScope.EVERYONE.raw,
            hideOnlineWhileUsing = true
        )
        val stealthView = PresencePrivacyEvaluator.resolveUserPresence(
            target = stealthTarget,
            aggregated = agg,
            viewerUid = "friend",
            targetHasViewerAsContact = true,
            blockedByTarget = false,
            blockedByViewer = false,
            nowMs = now
        )
        assertFalse(stealthView.showGreenDot)
        assertFalse(stealthView.isOnlineVisible)

        // Blocked viewer never sees online, last seen, or typing
        val blockedView = PresencePrivacyEvaluator.resolveUserPresence(
            target = baseTarget.copy(onlineVisibility = VisibilityScope.EVERYONE.raw),
            aggregated = agg,
            viewerUid = "blocked",
            targetHasViewerAsContact = true,
            blockedByTarget = true,
            blockedByViewer = false,
            nowMs = now
        )
        assertFalse(blockedView.showGreenDot)
        assertFalse(blockedView.showGreyDot)
        assertTrue(blockedView.hiddenByPrivacy)
        assertFalse(
            PresencePrivacyEvaluator.canShowTypingFrom(baseTarget, "blocked", true, true, false)
        )
    }

    @Test
    fun connectionStatus_formatsAllStates() {
        assertNull(PresenceFormatter.formatConnectionStatus(ConnectionState.CONNECTED))
        assertEquals("Connecting…", PresenceFormatter.formatConnectionStatus(ConnectionState.CONNECTING))
        assertEquals("Reconnecting…", PresenceFormatter.formatConnectionStatus(ConnectionState.RECONNECTING))
        assertEquals("Waiting for network…", PresenceFormatter.formatConnectionStatus(ConnectionState.OFFLINE))
    }

    @Test
    fun presenceCoordinator_handlesForegroundBackgroundGraceAndSignOut() = runTest {
        val transport = FakePresenceTransport()
        val coordinator = PresenceCoordinator(
            transport = transport,
            scope = this
        )

        coordinator.startSession("u1", "dev1", initiallyOnline = true, hideOnline = false)
        runCurrent()
        assertEquals(ConnectionState.CONNECTED, coordinator.connectionState.value)
        assertEquals(PresenceConstants.STATE_ONLINE, transport.writes.last().third)

        // Brief network blip stays inside grace period before transitioning to offline
        coordinator.onNetworkChanged(false)
        assertEquals(ConnectionState.RECONNECTING, coordinator.connectionState.value)
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(ConnectionState.RECONNECTING, coordinator.connectionState.value)

        // Network returns before grace window expires
        coordinator.onNetworkChanged(true)
        runCurrent()
        assertEquals(ConnectionState.CONNECTED, coordinator.connectionState.value)

        // Prolonged loss transitions to OFFLINE after grace window
        coordinator.onNetworkChanged(false)
        advanceTimeBy(PresenceConstants.DISCONNECT_GRACE_PERIOD_MS + 500L)
        runCurrent()
        assertEquals(ConnectionState.OFFLINE, coordinator.connectionState.value)

        // Background + reconnect + logout
        coordinator.onNetworkChanged(true)
        runCurrent()
        coordinator.onAppBackground()
        runCurrent()
        assertEquals(PresenceConstants.STATE_BACKGROUND, transport.writes.last().third)

        coordinator.markOfflineAndStop()
        assertEquals(PresenceConstants.STATE_OFFLINE, transport.writes.last().third)
    }

    @Test
    fun linkUtils_extractsSafeHttpsAndRejectsUnsafeSchemes() {
        val text = "Watch https://youtu.be/abc123, join https://t.me/nexa_app. Also http://insecure.example/x and https://github.com/google/tink!"
        val links = LinkUtils.extractLinks(text)
        assertEquals(3, links.size)
        assertEquals(LinkCategory.YOUTUBE, links[0].category)
        assertEquals("https://youtu.be/abc123", links[0].url)
        assertEquals(LinkCategory.TELEGRAM, links[1].category)
        assertEquals("https://t.me/nexa_app", links[1].url)
        assertEquals(LinkCategory.GITHUB, links[2].category)
        assertEquals("https://github.com/google/tink", links[2].url)
        assertEquals("YouTube Video", LinkUtils.previewTitleFor(links[0]))

        val wa = LinkUtils.firstLink("Message me at https://wa.me/15551234567")
        assertNotNull(wa)
        assertEquals(LinkCategory.WHATSAPP, wa?.category)
    }

    @Test
    fun stickersAndStatuses_haveValidMetadataAndExpiry() {
        assertTrue(NexaStickers.PACK.size >= 10)
        assertEquals(NexaStickers.PACK.size, NexaStickers.PACK.map { it.id }.distinct().size)
        assertNotNull(NexaStickers.findById("stk_rocket"))
        assertTrue(NexaStickers.EMOJI_CATEGORIES.isNotEmpty())

        val now = 1_760_000_000_000L
        val active = StatusUpdate(id = "s1", expiresAtMs = now + 60_000L)
        val expired = StatusUpdate(id = "s2", expiresAtMs = now - 1L)
        assertFalse(active.isExpired(now))
        assertTrue(expired.isExpired(now))
    }
}

package com.example.nexa.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.nexaDataStore: DataStore<Preferences> by preferencesDataStore(name = "nexa_prefs")

enum class AppearanceMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    AMOLED("AMOLED Black")
}

enum class AccentPreset(val label: String) {
    INDIGO("Indigo"),
    VIOLET("Violet"),
    ELECTRIC_BLUE("Electric Blue"),
    CYAN("Cyan"),
    ROSE("Rose")
}

enum class WallpaperPreset(val label: String) {
    NONE("Minimal"),
    MIDNIGHT_MESH("Midnight Mesh"),
    NEBULA_GLOW("Nebula Glow"),
    GRID_SLATE("Precision Grid")
}

enum class BubbleStyle(val label: String) {
    ROUNDED("Rounded"),
    TAIL("Tail"),
    MINIMAL("Minimal")
}

enum class NotificationSound(val label: String) {
    DEFAULT("System Default"),
    PULSE("Nexa Pulse"),
    CHIME("Soft Chime"),
    SILENT("Silent")
}

data class AppPreferences(
    val appearance: AppearanceMode = AppearanceMode.DARK,
    val accent: AccentPreset = AccentPreset.INDIGO,
    val wallpaper: WallpaperPreset = WallpaperPreset.MIDNIGHT_MESH,
    val bubbleStyle: BubbleStyle = BubbleStyle.TAIL,
    val fontScale: Float = 1.0f,
    val onboardingSeen: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val showMessagePreviews: Boolean = true,
    val notificationSound: NotificationSound = NotificationSound.DEFAULT,
    val aiEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val chatFolders: List<String> = emptyList(),
    val deviceId: String = "",
    val stunServerUrl: String = "stun:stun.l.google.com:19302",
    val turnServerUrl: String = ""
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val APPEARANCE = stringPreferencesKey("appearance")
        val ACCENT = stringPreferencesKey("accent")
        val WALLPAPER = stringPreferencesKey("wallpaper")
        val BUBBLE_STYLE = stringPreferencesKey("bubble_style")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val ONBOARDING_SEEN = booleanPreferencesKey("onboarding_seen")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SHOW_PREVIEWS = booleanPreferencesKey("show_previews")
        val SOUND = stringPreferencesKey("notification_sound")
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val CHAT_FOLDERS = stringPreferencesKey("chat_folders")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val STUN_URL = stringPreferencesKey("stun_url")
        val TURN_URL = stringPreferencesKey("turn_url")
    }

    val preferencesFlow: Flow<AppPreferences> = context.nexaDataStore.data.map { p ->
        val rawFolders = p[Keys.CHAT_FOLDERS].orEmpty()
        val parsedFolders = rawFolders.split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
        AppPreferences(
            appearance = AppearanceMode.entries.firstOrNull { it.name == p[Keys.APPEARANCE] }
                ?: AppearanceMode.DARK,
            accent = AccentPreset.entries.firstOrNull { it.name == p[Keys.ACCENT] }
                ?: AccentPreset.INDIGO,
            wallpaper = WallpaperPreset.entries.firstOrNull { it.name == p[Keys.WALLPAPER] }
                ?: WallpaperPreset.MIDNIGHT_MESH,
            bubbleStyle = BubbleStyle.entries.firstOrNull { it.name == p[Keys.BUBBLE_STYLE] }
                ?: BubbleStyle.TAIL,
            fontScale = (p[Keys.FONT_SCALE] ?: 1.0f).coerceIn(0.85f, 1.25f),
            onboardingSeen = p[Keys.ONBOARDING_SEEN] ?: false,
            notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
            showMessagePreviews = p[Keys.SHOW_PREVIEWS] ?: true,
            notificationSound = NotificationSound.entries.firstOrNull { it.name == p[Keys.SOUND] }
                ?: NotificationSound.DEFAULT,
            aiEnabled = p[Keys.AI_ENABLED] ?: true,
            appLockEnabled = p[Keys.APP_LOCK_ENABLED] ?: false,
            chatFolders = parsedFolders,
            deviceId = p[Keys.DEVICE_ID].orEmpty(),
            stunServerUrl = p[Keys.STUN_URL] ?: "stun:stun.l.google.com:19302",
            turnServerUrl = p[Keys.TURN_URL].orEmpty()
        )
    }

    suspend fun getOrCreateDeviceId(): String {
        var resolved = ""
        context.nexaDataStore.edit { prefs ->
            val existing = prefs[Keys.DEVICE_ID]
            if (!existing.isNullOrBlank()) {
                resolved = existing
            } else {
                resolved = "dev_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                prefs[Keys.DEVICE_ID] = resolved
            }
        }
        return resolved
    }

    suspend fun setAppearance(mode: AppearanceMode) = context.nexaDataStore.edit { it[Keys.APPEARANCE] = mode.name }
    suspend fun setAccent(preset: AccentPreset) = context.nexaDataStore.edit { it[Keys.ACCENT] = preset.name }
    suspend fun setWallpaper(preset: WallpaperPreset) = context.nexaDataStore.edit { it[Keys.WALLPAPER] = preset.name }
    suspend fun setBubbleStyle(style: BubbleStyle) = context.nexaDataStore.edit { it[Keys.BUBBLE_STYLE] = style.name }
    suspend fun setFontScale(scale: Float) = context.nexaDataStore.edit { it[Keys.FONT_SCALE] = scale.coerceIn(0.85f, 1.25f) }
    suspend fun setOnboardingSeen(seen: Boolean) = context.nexaDataStore.edit { it[Keys.ONBOARDING_SEEN] = seen }
    suspend fun setNotificationsEnabled(enabled: Boolean) = context.nexaDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    suspend fun setShowMessagePreviews(show: Boolean) = context.nexaDataStore.edit { it[Keys.SHOW_PREVIEWS] = show }
    suspend fun setNotificationSound(sound: NotificationSound) = context.nexaDataStore.edit { it[Keys.SOUND] = sound.name }
    suspend fun setAiEnabled(enabled: Boolean) = context.nexaDataStore.edit { it[Keys.AI_ENABLED] = enabled }
    suspend fun setAppLockEnabled(enabled: Boolean) = context.nexaDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    suspend fun setChatFolders(folders: List<String>) = context.nexaDataStore.edit { prefs ->
        prefs[Keys.CHAT_FOLDERS] = folders
            .map { it.replace("|", "").trim().take(24) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
            .joinToString("|")
    }
    suspend fun setIceServers(stun: String, turn: String) = context.nexaDataStore.edit {
        it[Keys.STUN_URL] = stun.trim().take(200)
        it[Keys.TURN_URL] = turn.trim().take(200)
    }
}

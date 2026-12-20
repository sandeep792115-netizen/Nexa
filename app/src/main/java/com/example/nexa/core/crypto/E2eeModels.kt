package com.example.nexa.core.crypto

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONObject

object E2eeConstants {
    const val PROTOCOL_VERSION = 1
    const val PROTOCOL_NAME = "tink-hpke-x25519-ed25519-aes256gcm-v1"
    const val HPKE_TEMPLATE = "DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM"
    const val SIGNING_TEMPLATE = "ED25519"
    const val AEAD_TEMPLATE = "AES256_GCM"
    const val STREAMING_AEAD_TEMPLATE = "AES256_GCM_HKDF_4KB"
    const val ENCRYPTED_MEDIA_MIME = "application/octet-stream"
    const val ENCRYPTED_MEDIA_FILENAME = "encrypted.enc"
    const val MAX_RECIPIENTS = 50
    const val MAX_CIPHERTEXT_B64_LEN = 24_000
    const val MAX_WRAPPED_KEY_B64_LEN = 512
    const val MAX_SIGNATURE_B64_LEN = 256
    const val MAX_PUBLIC_KEY_B64_LEN = 1_024
}

object E2eeDecryptionStatus {
    const val NONE = "none"
    const val DECRYPTED = "decrypted"
    const val KEY_CHANGED = "key_changed"
    const val FAILED = "failed"
}

/**
 * Public-only E2EE key bundle published to `/keyBundles/{uid}`.
 * Contains zero private key material and zero personal information.
 */
@Keep
@IgnoreExtraProperties
data class PublicKeyBundle(
    @DocumentId val id: String = "",
    val uid: String = "",
    val protocol: String = E2eeConstants.PROTOCOL_NAME,
    val keyVersion: Int = 1,
    val deviceId: String = "",
    val hpkePublicKeyB64: String = "",
    val signingPublicKeyB64: String = "",
    val fingerprint: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val effectiveUid: String get() = uid.ifBlank { id }
}

data class DecryptedMessagePayload(
    val version: Int = E2eeConstants.PROTOCOL_VERSION,
    val body: String = "",
    val replyToPreview: String? = null,
    val locationLat: Double? = null,
    val locationLng: Double? = null,
    val locationLabel: String? = null,
    val mediaKeyB64: String? = null,
    val mediaSha256B64: String? = null,
    val mediaMimeType: String? = null,
    val mediaFileName: String? = null,
    val mediaSizeBytes: Long? = null
) {
    fun toJsonBytes(): ByteArray {
        val obj = JSONObject()
        obj.put("v", version)
        obj.put("body", body)
        replyToPreview?.let { obj.put("replyToPreview", it) }
        locationLat?.let { obj.put("locationLat", it) }
        locationLng?.let { obj.put("locationLng", it) }
        locationLabel?.let { obj.put("locationLabel", it) }
        mediaKeyB64?.let { obj.put("mediaKeyB64", it) }
        mediaSha256B64?.let { obj.put("mediaSha256B64", it) }
        mediaMimeType?.let { obj.put("mediaMimeType", it) }
        mediaFileName?.let { obj.put("mediaFileName", it) }
        mediaSizeBytes?.let { obj.put("mediaSizeBytes", it) }
        return obj.toString().toByteArray(Charsets.UTF_8)
    }

    companion object {
        fun fromJsonBytes(bytes: ByteArray): DecryptedMessagePayload {
            val obj = JSONObject(String(bytes, Charsets.UTF_8))
            return DecryptedMessagePayload(
                version = obj.optInt("v", E2eeConstants.PROTOCOL_VERSION),
                body = obj.optString("body", ""),
                replyToPreview = if (obj.has("replyToPreview") && !obj.isNull("replyToPreview")) obj.getString("replyToPreview") else null,
                locationLat = if (obj.has("locationLat") && !obj.isNull("locationLat")) obj.getDouble("locationLat") else null,
                locationLng = if (obj.has("locationLng") && !obj.isNull("locationLng")) obj.getDouble("locationLng") else null,
                locationLabel = if (obj.has("locationLabel") && !obj.isNull("locationLabel")) obj.getString("locationLabel") else null,
                mediaKeyB64 = if (obj.has("mediaKeyB64") && !obj.isNull("mediaKeyB64")) obj.getString("mediaKeyB64") else null,
                mediaSha256B64 = if (obj.has("mediaSha256B64") && !obj.isNull("mediaSha256B64")) obj.getString("mediaSha256B64") else null,
                mediaMimeType = if (obj.has("mediaMimeType") && !obj.isNull("mediaMimeType")) obj.getString("mediaMimeType") else null,
                mediaFileName = if (obj.has("mediaFileName") && !obj.isNull("mediaFileName")) obj.getString("mediaFileName") else null,
                mediaSizeBytes = if (obj.has("mediaSizeBytes") && !obj.isNull("mediaSizeBytes")) obj.getLong("mediaSizeBytes") else null
            )
        }
    }
}

data class EncryptedEnvelope(
    val version: Int,
    val ciphertextB64: String,
    val recipients: Map<String, String>,
    val signatureB64: String,
    val senderKeyVersion: Int,
    val senderFingerprint: String
)

data class EncryptedMediaDescriptor(
    val mediaKeyB64: String,
    val mediaSha256B64: String,
    val ciphertextSizeBytes: Long
)

data class PeerVerificationInfo(
    val peerUid: String,
    val myFingerprint: String,
    val peerFingerprint: String,
    val myKeyVersion: Int,
    val peerKeyVersion: Int,
    val safetyNumber: String,
    val verified: Boolean,
    val keyChanged: Boolean,
    val previousPeerFingerprint: String?
)

fun encryptedConversationPreview(messageType: String): String = when (messageType) {
    "image" -> "Encrypted photo"
    "video" -> "Encrypted video"
    "voice_note" -> "Encrypted voice message"
    "audio" -> "Encrypted audio"
    "document" -> "Encrypted document"
    "location" -> "Encrypted location"
    else -> "Encrypted message"
}

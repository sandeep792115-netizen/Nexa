package com.example.nexa.core.crypto

import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.signature.SignatureConfig
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure Google Tink cryptographic engine implementing established RFC-standardized primitives:
 * - RFC 9180 HPKE (`DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM`) for per-recipient DEK wrapping
 * - RFC 8032 Ed25519 (`ED25519`) for sender authentication over the full envelope and routing headers
 * - NIST SP 800-38D AES-256-GCM (`AES256_GCM`) for per-message content encryption with AAD binding
 * - AES-256-GCM-HKDF-4KB (`AES256_GCM_HKDF_4KB`) StreamingAead for large encrypted media attachments
 * - Iterative SHA-512 60-digit symmetric safety numbers (5,200 rounds per party)
 *
 * Honest scope note: this protocol does NOT implement the Signal Double Ratchet or MLS treekem.
 * Each message uses a fresh ephemeral X25519 HPKE sender key and fresh 256-bit DEK, plus immediate
 * exclusion of removed group members, but does NOT provide per-message forward secrecy or
 * post-compromise security if a recipient's long-term static HPKE private key is compromised.
 */
object E2eeCryptoEngine {
    private val registered = AtomicBoolean(false)
    private const val SAFETY_NUMBER_ITERATIONS = 5200
    private const val SAFETY_NUMBER_VERSION = 0

    data class GeneratedIdentity(
        val hpkePrivateHandle: KeysetHandle,
        val signingPrivateHandle: KeysetHandle,
        val hpkePublicKeyB64: String,
        val signingPublicKeyB64: String,
        val fingerprint: String
    )

    fun ensureRegistered() {
        if (registered.compareAndSet(false, true)) {
            AeadConfig.register()
            HybridConfig.register()
            SignatureConfig.register()
            StreamingAeadConfig.register()
        }
    }

    fun generateIdentity(): GeneratedIdentity {
        ensureRegistered()
        val hpkePriv = KeysetHandle.generateNew(KeyTemplates.get(E2eeConstants.HPKE_TEMPLATE))
        val signPriv = KeysetHandle.generateNew(KeyTemplates.get(E2eeConstants.SIGNING_TEMPLATE))
        val hpkePubBytes = TinkProtoKeysetFormat.serializeKeysetWithoutSecret(hpkePriv.publicKeysetHandle)
        val signPubBytes = TinkProtoKeysetFormat.serializeKeysetWithoutSecret(signPriv.publicKeysetHandle)
        val fp = computeFingerprint(hpkePubBytes, signPubBytes)
        return GeneratedIdentity(
            hpkePrivateHandle = hpkePriv,
            signingPrivateHandle = signPriv,
            hpkePublicKeyB64 = b64Encode(hpkePubBytes),
            signingPublicKeyB64 = b64Encode(signPubBytes),
            fingerprint = fp
        )
    }

    fun serializeEncryptedKeyset(handle: KeysetHandle, masterAead: Aead, aad: ByteArray): ByteArray {
        ensureRegistered()
        return TinkProtoKeysetFormat.serializeEncryptedKeyset(handle, masterAead, aad)
    }

    fun parseEncryptedKeyset(serialized: ByteArray, masterAead: Aead, aad: ByteArray): KeysetHandle {
        ensureRegistered()
        return TinkProtoKeysetFormat.parseEncryptedKeyset(serialized, masterAead, aad)
    }

    fun parsePublicKeyset(publicKeyB64: String): KeysetHandle {
        ensureRegistered()
        return TinkProtoKeysetFormat.parseKeysetWithoutSecret(b64Decode(publicKeyB64))
    }

    fun computeFingerprint(hpkePublicKeyB64: String, signingPublicKeyB64: String): String =
        computeFingerprint(b64Decode(hpkePublicKeyB64), b64Decode(signingPublicKeyB64))

    fun computeFingerprint(hpkePubBytes: ByteArray, signPubBytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val input = lengthPrefixedBytes(
            "nexa-id-fp-v1".toByteArray(Charsets.UTF_8),
            hpkePubBytes,
            signPubBytes
        )
        return md.digest(input).joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun sha256FileB64(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return b64Encode(md.digest())
    }

    /**
     * Generates a 60-digit symmetric safety number (12 groups of 5 digits) identical for both parties.
     */
    fun computeSafetyNumber(
        uidA: String,
        fingerprintA: String,
        uidB: String,
        fingerprintB: String
    ): String {
        val first = partyNumericFingerprint(uidA, fingerprintA)
        val second = partyNumericFingerprint(uidB, fingerprintB)
        val combined = if (first <= second) "$first$second" else "$second$first"
        return combined.chunked(5).joinToString(" ")
    }

    private fun partyNumericFingerprint(uid: String, fingerprintHex: String): String {
        val md = MessageDigest.getInstance("SHA-512")
        val keyBytes = fingerprintHex.lowercase().toByteArray(Charsets.UTF_8)
        val uidBytes = uid.toByteArray(Charsets.UTF_8)
        var hash = lengthPrefixedBytes(
            byteArrayOf((SAFETY_NUMBER_VERSION shr 8).toByte(), SAFETY_NUMBER_VERSION.toByte()),
            keyBytes,
            uidBytes
        )
        repeat(SAFETY_NUMBER_ITERATIONS) {
            md.reset()
            md.update(hash)
            md.update(keyBytes)
            hash = md.digest()
        }
        // Encode the first 30 bytes as six 5-digit blocks (mod 100000), matching Signal's numeric display convention.
        val sb = StringBuilder(30)
        for (i in 0 until 6) {
            val offset = i * 5
            var value = 0L
            for (b in 0 until 5) {
                value = (value shl 8) or (hash[offset + b].toLong() and 0xFFL)
            }
            sb.append(String.format(java.util.Locale.US, "%05d", value % 100_000L))
        }
        return sb.toString()
    }

    fun encryptMessage(
        senderUid: String,
        senderSigningHandle: KeysetHandle,
        senderKeyVersion: Int,
        senderFingerprint: String,
        conversationId: String,
        messageId: String,
        messageType: String,
        payload: DecryptedMessagePayload,
        recipientBundles: Map<String, PublicKeyBundle>
    ): EncryptedEnvelope {
        ensureRegistered()
        require(recipientBundles.isNotEmpty() && recipientBundles.size <= E2eeConstants.MAX_RECIPIENTS) {
            "Invalid recipient count for E2EE message."
        }
        val dekHandle = KeysetHandle.generateNew(KeyTemplates.get(E2eeConstants.AEAD_TEMPLATE))
        val dekAead = dekHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        val aad = messageAad(E2eeConstants.PROTOCOL_VERSION, conversationId, messageId, senderUid, messageType)
        val ciphertext = dekAead.encrypt(payload.toJsonBytes(), aad)
        val dekRaw = TinkProtoKeysetFormat.serializeKeyset(dekHandle, InsecureSecretKeyAccess.get())

        val wrappedMap = LinkedHashMap<String, String>(recipientBundles.size)
        try {
            for (uid in recipientBundles.keys.sorted()) {
                val bundle = recipientBundles.getValue(uid)
                val expectedFp = computeFingerprint(bundle.hpkePublicKeyB64, bundle.signingPublicKeyB64)
                if (!constantTimeEquals(expectedFp, bundle.fingerprint)) {
                    throw GeneralSecurityException("Recipient key bundle fingerprint mismatch for $uid.")
                }
                val pubHandle = parsePublicKeyset(bundle.hpkePublicKeyB64)
                val encryptor = pubHandle.getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java)
                val info = wrapContextInfo(E2eeConstants.PROTOCOL_VERSION, conversationId, messageId, uid)
                val wrapped = encryptor.encrypt(dekRaw, info)
                wrappedMap[uid] = b64Encode(wrapped)
            }
        } finally {
            dekRaw.fill(0)
        }

        val sigInput = signatureTranscript(
            version = E2eeConstants.PROTOCOL_VERSION,
            conversationId = conversationId,
            messageId = messageId,
            senderId = senderUid,
            messageType = messageType,
            senderKeyVersion = senderKeyVersion,
            senderFingerprint = senderFingerprint,
            ciphertext = ciphertext,
            recipients = wrappedMap
        )
        val signer = senderSigningHandle.getPrimitive(RegistryConfiguration.get(), PublicKeySign::class.java)
        val signature = signer.sign(sigInput)

        return EncryptedEnvelope(
            version = E2eeConstants.PROTOCOL_VERSION,
            ciphertextB64 = b64Encode(ciphertext),
            recipients = wrappedMap,
            signatureB64 = b64Encode(signature),
            senderKeyVersion = senderKeyVersion,
            senderFingerprint = senderFingerprint
        )
    }

    fun decryptMessage(
        recipientUid: String,
        recipientHpkePrivateHandle: KeysetHandle,
        senderSigningPublicKeyB64: String,
        senderId: String,
        conversationId: String,
        messageId: String,
        messageType: String,
        envelope: EncryptedEnvelope
    ): DecryptedMessagePayload {
        ensureRegistered()
        if (envelope.version != E2eeConstants.PROTOCOL_VERSION) {
            throw GeneralSecurityException("Unsupported encryption protocol version: ${envelope.version}")
        }
        val ciphertext = b64Decode(envelope.ciphertextB64)
        val signature = b64Decode(envelope.signatureB64)

        // 1. Verify Ed25519 sender signature BEFORE touching recipient key unwrap or decryption.
        val sigInput = signatureTranscript(
            version = envelope.version,
            conversationId = conversationId,
            messageId = messageId,
            senderId = senderId,
            messageType = messageType,
            senderKeyVersion = envelope.senderKeyVersion,
            senderFingerprint = envelope.senderFingerprint,
            ciphertext = ciphertext,
            recipients = envelope.recipients
        )
        val verifyHandle = parsePublicKeyset(senderSigningPublicKeyB64)
        val verifier = verifyHandle.getPrimitive(RegistryConfiguration.get(), PublicKeyVerify::class.java)
        verifier.verify(signature, sigInput)

        // 2. Unwrap the per-message DEK using RFC 9180 HPKE with recipient-bound context info.
        val wrappedB64 = envelope.recipients[recipientUid]
            ?: throw GeneralSecurityException("This message was not encrypted for your account.")
        val wrapped = b64Decode(wrappedB64)
        val decryptor = recipientHpkePrivateHandle.getPrimitive(RegistryConfiguration.get(), HybridDecrypt::class.java)
        val info = wrapContextInfo(envelope.version, conversationId, messageId, recipientUid)
        val dekRaw = decryptor.decrypt(wrapped, info)

        // 3. Decrypt JSON payload with routing-bound AAD.
        val plaintext = try {
            val dekHandle = TinkProtoKeysetFormat.parseKeyset(dekRaw, InsecureSecretKeyAccess.get())
            val dekAead = dekHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            val aad = messageAad(envelope.version, conversationId, messageId, senderId, messageType)
            dekAead.decrypt(ciphertext, aad)
        } finally {
            dekRaw.fill(0)
        }
        return DecryptedMessagePayload.fromJsonBytes(plaintext)
    }

    fun encryptMediaFile(
        sourcePlaintextFile: File,
        destCiphertextFile: File,
        conversationId: String,
        messageId: String
    ): EncryptedMediaDescriptor {
        ensureRegistered()
        val keyHandle = KeysetHandle.generateNew(KeyTemplates.get(E2eeConstants.STREAMING_AEAD_TEMPLATE))
        val streaming = keyHandle.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
        val aad = mediaAad(conversationId, messageId)
        val keyRaw = TinkProtoKeysetFormat.serializeKeyset(keyHandle, InsecureSecretKeyAccess.get())
        try {
            FileInputStream(sourcePlaintextFile).use { input ->
                streaming.newEncryptingStream(FileOutputStream(destCiphertextFile), aad).use { encOut ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        encOut.write(buf, 0, read)
                    }
                    encOut.flush()
                }
            }
            val shaB64 = sha256FileB64(destCiphertextFile)
            return EncryptedMediaDescriptor(
                mediaKeyB64 = b64Encode(keyRaw),
                mediaSha256B64 = shaB64,
                ciphertextSizeBytes = destCiphertextFile.length()
            )
        } finally {
            keyRaw.fill(0)
        }
    }

    fun decryptMediaFile(
        sourceCiphertextFile: File,
        destPlaintextFile: File,
        conversationId: String,
        messageId: String,
        mediaKeyB64: String,
        expectedSha256B64: String
    ) {
        ensureRegistered()
        val actualSha = sha256FileB64(sourceCiphertextFile)
        if (!constantTimeEquals(actualSha, expectedSha256B64)) {
            throw GeneralSecurityException("Encrypted media digest mismatch — file may have been altered.")
        }
        val keyRaw = b64Decode(mediaKeyB64)
        try {
            val keyHandle = TinkProtoKeysetFormat.parseKeyset(keyRaw, InsecureSecretKeyAccess.get())
            val streaming = keyHandle.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
            val aad = mediaAad(conversationId, messageId)
            streaming.newDecryptingStream(FileInputStream(sourceCiphertextFile), aad).use { decIn ->
                FileOutputStream(destPlaintextFile).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = decIn.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    out.flush()
                }
            }
        } catch (e: Exception) {
            runCatching { destPlaintextFile.delete() }
            throw e
        } finally {
            keyRaw.fill(0)
        }
    }

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private fun messageAad(
        version: Int,
        conversationId: String,
        messageId: String,
        senderId: String,
        messageType: String
    ): ByteArray = lengthPrefixedBytes(
        "nexa-e2ee-aad-v1".toByteArray(Charsets.UTF_8),
        intToBytes(version),
        conversationId.toByteArray(Charsets.UTF_8),
        messageId.toByteArray(Charsets.UTF_8),
        senderId.toByteArray(Charsets.UTF_8),
        messageType.toByteArray(Charsets.UTF_8)
    )

    private fun wrapContextInfo(
        version: Int,
        conversationId: String,
        messageId: String,
        recipientUid: String
    ): ByteArray = lengthPrefixedBytes(
        "nexa-e2ee-wrap-v1".toByteArray(Charsets.UTF_8),
        intToBytes(version),
        conversationId.toByteArray(Charsets.UTF_8),
        messageId.toByteArray(Charsets.UTF_8),
        recipientUid.toByteArray(Charsets.UTF_8)
    )

    private fun mediaAad(conversationId: String, messageId: String): ByteArray = lengthPrefixedBytes(
        "nexa-media-v1".toByteArray(Charsets.UTF_8),
        conversationId.toByteArray(Charsets.UTF_8),
        messageId.toByteArray(Charsets.UTF_8)
    )

    private fun signatureTranscript(
        version: Int,
        conversationId: String,
        messageId: String,
        senderId: String,
        messageType: String,
        senderKeyVersion: Int,
        senderFingerprint: String,
        ciphertext: ByteArray,
        recipients: Map<String, String>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { dos ->
            fun writeChunk(bytes: ByteArray) {
                dos.writeInt(bytes.size)
                dos.write(bytes)
            }
            writeChunk("nexa-e2ee-sig-v1".toByteArray(Charsets.UTF_8))
            dos.writeInt(version)
            writeChunk(conversationId.toByteArray(Charsets.UTF_8))
            writeChunk(messageId.toByteArray(Charsets.UTF_8))
            writeChunk(senderId.toByteArray(Charsets.UTF_8))
            writeChunk(messageType.toByteArray(Charsets.UTF_8))
            dos.writeInt(senderKeyVersion)
            writeChunk(senderFingerprint.toByteArray(Charsets.UTF_8))
            writeChunk(ciphertext)
            dos.writeInt(recipients.size)
            for (uid in recipients.keys.sorted()) {
                writeChunk(uid.toByteArray(Charsets.UTF_8))
                writeChunk(recipients.getValue(uid).toByteArray(Charsets.UTF_8))
            }
        }
        return baos.toByteArray()
    }

    private fun lengthPrefixedBytes(vararg parts: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { dos ->
            for (p in parts) {
                dos.writeInt(p.size)
                dos.write(p)
            }
        }
        return baos.toByteArray()
    }

    private fun intToBytes(v: Int): ByteArray = byteArrayOf(
        (v shr 24).toByte(),
        (v shr 16).toByte(),
        (v shr 8).toByte(),
        v.toByte()
    )

    fun b64Encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    fun b64Decode(str: String): ByteArray = Base64.decode(str, Base64.NO_WRAP)
}

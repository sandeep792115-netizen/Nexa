package com.example.nexa.core.crypto

import com.example.nexa.core.database.E2eeDao
import com.example.nexa.core.database.E2eeDecryptedCacheEntity
import com.example.nexa.core.database.E2eeIdentityEntity
import com.example.nexa.core.database.E2eeTrustedPeerEntity
import com.example.nexa.domain.model.Message
import com.google.crypto.tink.KeysetHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.GeneralSecurityException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MissingRecipientKeyException(val missingUids: List<String>) : Exception(
    if (missingUids.size == 1) {
        "Recipient has not published an encryption key yet. Ask them to open Nexa once."
    } else {
        "${missingUids.size} recipients have not published an encryption key yet."
    }
)

class PeerKeyChangedException(val peerUid: String) : Exception(
    "A recipient's security key changed. Verify their safety number before sending."
)

data class LocalIdentitySummary(
    val ownerUid: String,
    val keyVersion: Int,
    val deviceId: String,
    val fingerprint: String,
    val publishedToServer: Boolean,
    val updatedAtMs: Long
)

/**
 * Coordinates per-user E2EE identity keys (wrapped at rest via [LocalKeyWrapper]),
 * public key bundle fetching, TOFU peer pinning and key-change detection,
 * authenticated envelope encryption/decryption, encrypted local payload caching,
 * and streaming media file encryption.
 */
class E2eeManager(
    private val dao: E2eeDao,
    private val keyBundleGateway: KeyBundleGateway,
    private val keyWrapper: LocalKeyWrapper = AndroidKeystoreKeyWrapper(),
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class UnlockedIdentity(
        val entity: E2eeIdentityEntity,
        val hpkePrivate: KeysetHandle,
        val signingPrivate: KeysetHandle
    )

    private data class CachedBundle(
        val bundle: PublicKeyBundle,
        val fetchedAtMs: Long
    )

    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private val unlockedCache = ConcurrentHashMap<String, UnlockedIdentity>()
    private val bundleCache = ConcurrentHashMap<String, CachedBundle>()

    companion object {
        private const val BUNDLE_CACHE_TTL_MS = 60_000L
        private fun identityAlias(ownerUid: String): String = "identity_$ownerUid"
        private fun hpkeAad(ownerUid: String): ByteArray = "nexa-hpke-key-$ownerUid".toByteArray(Charsets.UTF_8)
        private fun signAad(ownerUid: String): ByteArray = "nexa-sign-key-$ownerUid".toByteArray(Charsets.UTF_8)
        private fun cacheAad(ownerUid: String, messageId: String): ByteArray =
            "nexa-cache-v1|$ownerUid|$messageId".toByteArray(Charsets.UTF_8)
        private fun secretAad(ownerUid: String, purpose: String): ByteArray =
            "nexa-secret-v1|$ownerUid|$purpose".toByteArray(Charsets.UTF_8)
    }

    private fun mutexFor(uid: String): Mutex = mutexes.getOrPut(uid) { Mutex() }

    fun observeIdentity(ownerUid: String): Flow<E2eeIdentityEntity?> = dao.observeIdentity(ownerUid)

    fun observeTrustedPeers(ownerUid: String): Flow<List<E2eeTrustedPeerEntity>> = dao.observeTrustedPeers(ownerUid)

    suspend fun getLocalIdentitySummary(ownerUid: String): LocalIdentitySummary? = withContext(Dispatchers.IO) {
        dao.getIdentity(ownerUid)?.let {
            LocalIdentitySummary(
                ownerUid = it.ownerUid,
                keyVersion = it.keyVersion,
                deviceId = it.deviceId,
                fingerprint = it.fingerprint,
                publishedToServer = it.publishedToServer,
                updatedAtMs = it.updatedAtMs
            )
        }
    }

    /**
     * Ensures [ownerUid] has a local Keystore-wrapped identity keypair and publishes the public-only
     * bundle to `/keyBundles/{ownerUid}` if not yet published (or when [forcePublish] is true).
     */
    suspend fun ensureIdentityReady(ownerUid: String, forcePublish: Boolean = false): Result<LocalIdentitySummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val unlocked = getOrCreateUnlockedIdentity(ownerUid)
                var entity = unlocked.entity
                if (!entity.publishedToServer || forcePublish) {
                    val publishRes = keyBundleGateway.publishPublicKeyBundle(
                        uid = ownerUid,
                        keyVersion = entity.keyVersion,
                        deviceId = entity.deviceId,
                        hpkePublicKeyB64 = entity.hpkePublicKeyB64,
                        signingPublicKeyB64 = entity.signingPublicKeyB64,
                        fingerprint = entity.fingerprint
                    )
                    if (publishRes.isSuccess) {
                        entity = entity.copy(publishedToServer = true, updatedAtMs = nowMs())
                        dao.upsertIdentity(entity)
                        unlockedCache[ownerUid] = unlocked.copy(entity = entity)
                        bundleCache[ownerUid] = CachedBundle(entity.toPublicBundle(), nowMs())
                    } else if (forcePublish) {
                        throw publishRes.exceptionOrNull() ?: IllegalStateException("Failed to publish encryption key.")
                    }
                }
                entity.toSummary()
            }
        }

    /**
     * Generates a fresh HPKE + Ed25519 identity keypair, increments keyVersion, and publishes it.
     * Peers will see a key-change alert until they re-verify the updated safety number.
     */
    suspend fun rotateIdentity(ownerUid: String): Result<LocalIdentitySummary> = withContext(Dispatchers.IO) {
        runCatching {
            val updated = mutexFor(ownerUid).withLock {
                val existing = dao.getIdentity(ownerUid)
                val remote = keyBundleGateway.getPublicKeyBundle(ownerUid)
                val nextVersion = maxOf(existing?.keyVersion ?: 0, remote?.keyVersion ?: 0) + 1
                val deviceId = existing?.deviceId ?: UUID.randomUUID().toString()
                val generated = E2eeCryptoEngine.generateIdentity()
                val now = nowMs()
                val masterAead = keyWrapper.asTinkAead(identityAlias(ownerUid))
                val hpkeEnc = E2eeCryptoEngine.serializeEncryptedKeyset(generated.hpkePrivateHandle, masterAead, hpkeAad(ownerUid))
                val signEnc = E2eeCryptoEngine.serializeEncryptedKeyset(generated.signingPrivateHandle, masterAead, signAad(ownerUid))

                keyBundleGateway.publishPublicKeyBundle(
                    uid = ownerUid,
                    keyVersion = nextVersion,
                    deviceId = deviceId,
                    hpkePublicKeyB64 = generated.hpkePublicKeyB64,
                    signingPublicKeyB64 = generated.signingPublicKeyB64,
                    fingerprint = generated.fingerprint
                ).getOrThrow()

                val entity = E2eeIdentityEntity(
                    ownerUid = ownerUid,
                    keyVersion = nextVersion,
                    deviceId = deviceId,
                    hpkePrivateEncryptedB64 = E2eeCryptoEngine.b64Encode(hpkeEnc),
                    signingPrivateEncryptedB64 = E2eeCryptoEngine.b64Encode(signEnc),
                    hpkePublicKeyB64 = generated.hpkePublicKeyB64,
                    signingPublicKeyB64 = generated.signingPublicKeyB64,
                    fingerprint = generated.fingerprint,
                    publishedToServer = true,
                    createdAtMs = now,
                    updatedAtMs = now
                )
                dao.upsertIdentity(entity)
                unlockedCache[ownerUid] = UnlockedIdentity(entity, generated.hpkePrivateHandle, generated.signingPrivateHandle)
                bundleCache[ownerUid] = CachedBundle(entity.toPublicBundle(), now)
                entity
            }
            updated.toSummary()
        }
    }

    suspend fun encryptMessageForMembers(
        senderUid: String,
        conversationId: String,
        messageId: String,
        messageType: String,
        memberUids: List<String>,
        payload: DecryptedMessagePayload
    ): Result<EncryptedEnvelope> = withContext(Dispatchers.IO) {
        runCatching {
            val unlocked = getOrCreateUnlockedIdentity(senderUid)
            if (!unlocked.entity.publishedToServer) {
                keyBundleGateway.publishPublicKeyBundle(
                    uid = senderUid,
                    keyVersion = unlocked.entity.keyVersion,
                    deviceId = unlocked.entity.deviceId,
                    hpkePublicKeyB64 = unlocked.entity.hpkePublicKeyB64,
                    signingPublicKeyB64 = unlocked.entity.signingPublicKeyB64,
                    fingerprint = unlocked.entity.fingerprint
                ).onSuccess {
                    val refreshed = unlocked.entity.copy(publishedToServer = true, updatedAtMs = nowMs())
                    dao.upsertIdentity(refreshed)
                    unlockedCache[senderUid] = unlocked.copy(entity = refreshed)
                }
            }

            val targets = (memberUids + senderUid).filter { it.isNotBlank() }.distinct().sorted()
            val bundles = LinkedHashMap<String, PublicKeyBundle>(targets.size)
            val missing = mutableListOf<String>()

            for (uid in targets) {
                if (uid == senderUid) {
                    bundles[uid] = unlocked.entity.toPublicBundle()
                    continue
                }
                val bundle = fetchValidatedBundle(uid, forceRefresh = false)
                if (bundle == null) {
                    missing.add(uid)
                    continue
                }
                val pinned = dao.getTrustedPeer(senderUid, uid)
                if (pinned == null) {
                    dao.upsertTrustedPeer(bundle.toTrustedPeer(ownerUid = senderUid, verified = false, keyChanged = false, previousFingerprint = null, now = nowMs()))
                } else if (pinned.keyChanged || !E2eeCryptoEngine.constantTimeEquals(pinned.fingerprint, bundle.fingerprint)) {
                    if (!E2eeCryptoEngine.constantTimeEquals(pinned.fingerprint, bundle.fingerprint)) {
                        dao.upsertTrustedPeer(bundle.toTrustedPeer(ownerUid = senderUid, verified = false, keyChanged = true, previousFingerprint = pinned.fingerprint, now = nowMs()))
                    }
                    throw PeerKeyChangedException(uid)
                }
                bundles[uid] = bundle
            }
            if (missing.isNotEmpty()) {
                throw MissingRecipientKeyException(missing)
            }

            val envelope = E2eeCryptoEngine.encryptMessage(
                senderUid = senderUid,
                senderSigningHandle = unlocked.signingPrivate,
                senderKeyVersion = unlocked.entity.keyVersion,
                senderFingerprint = unlocked.entity.fingerprint,
                conversationId = conversationId,
                messageId = messageId,
                messageType = messageType,
                payload = payload,
                recipientBundles = bundles
            )
            // Cache locally (encrypted with Keystore master key) so the sender retains read access
            // even if they later rotate their own identity keypair.
            storeCachedPayload(
                ownerUid = senderUid,
                conversationId = conversationId,
                messageId = messageId,
                ciphertextB64 = envelope.ciphertextB64,
                payload = payload,
                status = E2eeDecryptionStatus.DECRYPTED
            )
            envelope
        }
    }

    suspend fun decryptMessage(ownerUid: String, message: Message): Message = withContext(Dispatchers.IO) {
        if (message.e2eeVersion <= 0 || message.deletedForEveryone) {
            return@withContext message.copy(e2eeStatus = E2eeDecryptionStatus.NONE)
        }
        val ciphertextB64 = message.e2eeCiphertext
        val recipients = message.e2eeRecipients
        val signatureB64 = message.e2eeSignature
        val senderFp = message.e2eeSenderFingerprint
        if (ciphertextB64.isNullOrBlank() || recipients.isNullOrEmpty() || signatureB64.isNullOrBlank() || senderFp.isNullOrBlank()) {
            return@withContext message.copy(
                body = "Encrypted message (incomplete envelope)",
                e2eeStatus = E2eeDecryptionStatus.FAILED,
                e2eeError = "Incomplete encrypted envelope."
            )
        }

        val ctHash = E2eeCryptoEngine.sha256Hex(ciphertextB64).take(24)
        val cached = loadCachedPayload(ownerUid, message.id, ctHash)
        if (cached != null) {
            val (payload, cachedStatus) = cached
            return@withContext applyDecryptedPayload(message, payload, cachedStatus)
        }

        val envelope = EncryptedEnvelope(
            version = message.e2eeVersion,
            ciphertextB64 = ciphertextB64,
            recipients = recipients,
            signatureB64 = signatureB64,
            senderKeyVersion = message.e2eeSenderKeyVersion,
            senderFingerprint = senderFp
        )

        return@withContext try {
            val unlocked = getOrCreateUnlockedIdentity(ownerUid)
            val senderSigningKeyB64: String
            var resultStatus = E2eeDecryptionStatus.DECRYPTED

            if (message.senderId == ownerUid) {
                if (!E2eeCryptoEngine.constantTimeEquals(senderFp, unlocked.entity.fingerprint)) {
                    throw GeneralSecurityException("Sent with an earlier device key version no longer stored on this device.")
                }
                senderSigningKeyB64 = unlocked.entity.signingPublicKeyB64
            } else {
                val pinned = dao.getTrustedPeer(ownerUid, message.senderId)
                if (pinned != null && E2eeCryptoEngine.constantTimeEquals(pinned.fingerprint, senderFp)) {
                    senderSigningKeyB64 = pinned.signingPublicKeyB64
                    if (pinned.keyChanged) resultStatus = E2eeDecryptionStatus.KEY_CHANGED
                } else {
                    val fresh = fetchValidatedBundle(message.senderId, forceRefresh = true)
                        ?: throw GeneralSecurityException("Sender's encryption key is unavailable.")
                    if (!E2eeCryptoEngine.constantTimeEquals(fresh.fingerprint, senderFp)) {
                        throw GeneralSecurityException("Sender's key changed after this message was encrypted.")
                    }
                    senderSigningKeyB64 = fresh.signingPublicKeyB64
                    if (pinned == null) {
                        dao.upsertTrustedPeer(fresh.toTrustedPeer(ownerUid, verified = false, keyChanged = false, previousFingerprint = null, now = nowMs()))
                    } else {
                        dao.upsertTrustedPeer(fresh.toTrustedPeer(ownerUid, verified = false, keyChanged = true, previousFingerprint = pinned.fingerprint, now = nowMs()))
                        resultStatus = E2eeDecryptionStatus.KEY_CHANGED
                    }
                }
            }

            val payload = E2eeCryptoEngine.decryptMessage(
                recipientUid = ownerUid,
                recipientHpkePrivateHandle = unlocked.hpkePrivate,
                senderSigningPublicKeyB64 = senderSigningKeyB64,
                senderId = message.senderId,
                conversationId = message.conversationId,
                messageId = message.id,
                messageType = message.type,
                envelope = envelope
            )
            storeCachedPayload(ownerUid, message.conversationId, message.id, ciphertextB64, payload, resultStatus)
            applyDecryptedPayload(message, payload, resultStatus)
        } catch (e: Exception) {
            message.copy(
                body = "Unable to decrypt message",
                replyToPreview = null,
                locationLat = null,
                locationLng = null,
                locationLabel = null,
                e2eeStatus = E2eeDecryptionStatus.FAILED,
                e2eeError = e.localizedMessage?.take(180) ?: "Decryption failed."
            )
        }
    }

    suspend fun getPeerVerificationInfo(ownerUid: String, peerUid: String): Result<PeerVerificationInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val mine = getOrCreateUnlockedIdentity(ownerUid).entity
                val fresh = fetchValidatedBundle(peerUid, forceRefresh = true)
                val pinned = dao.getTrustedPeer(ownerUid, peerUid)
                val peerRecord = when {
                    fresh != null && pinned == null -> {
                        fresh.toTrustedPeer(ownerUid, verified = false, keyChanged = false, previousFingerprint = null, now = nowMs()).also {
                            dao.upsertTrustedPeer(it)
                        }
                    }
                    fresh != null && pinned != null && !E2eeCryptoEngine.constantTimeEquals(pinned.fingerprint, fresh.fingerprint) -> {
                        fresh.toTrustedPeer(ownerUid, verified = false, keyChanged = true, previousFingerprint = pinned.fingerprint, now = nowMs()).also {
                            dao.upsertTrustedPeer(it)
                        }
                    }
                    pinned != null -> pinned
                    else -> throw MissingRecipientKeyException(listOf(peerUid))
                }
                PeerVerificationInfo(
                    peerUid = peerUid,
                    myFingerprint = mine.fingerprint,
                    peerFingerprint = peerRecord.fingerprint,
                    myKeyVersion = mine.keyVersion,
                    peerKeyVersion = peerRecord.keyVersion,
                    safetyNumber = E2eeCryptoEngine.computeSafetyNumber(
                        ownerUid,
                        mine.fingerprint,
                        peerUid,
                        peerRecord.fingerprint
                    ),
                    verified = peerRecord.verified,
                    keyChanged = peerRecord.keyChanged,
                    previousPeerFingerprint = peerRecord.previousFingerprint
                )
            }
        }

    suspend fun updatePeerTrust(ownerUid: String, peerUid: String, verified: Boolean, acknowledgeChange: Boolean = true): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pinned = dao.getTrustedPeer(ownerUid, peerUid)
                    ?: error("No encryption key loaded for this contact.")
                dao.upsertTrustedPeer(
                    pinned.copy(
                        verified = verified,
                        keyChanged = if (acknowledgeChange) false else pinned.keyChanged,
                        updatedAtMs = nowMs()
                    )
                )
            }
        }

    suspend fun encryptMediaFile(
        sourcePlaintextFile: File,
        destCiphertextFile: File,
        conversationId: String,
        messageId: String
    ): Result<EncryptedMediaDescriptor> = withContext(Dispatchers.IO) {
        runCatching {
            E2eeCryptoEngine.encryptMediaFile(sourcePlaintextFile, destCiphertextFile, conversationId, messageId)
        }
    }

    suspend fun decryptMediaFile(
        sourceCiphertextFile: File,
        destPlaintextFile: File,
        conversationId: String,
        messageId: String,
        mediaKeyB64: String,
        expectedSha256B64: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            E2eeCryptoEngine.decryptMediaFile(
                sourceCiphertextFile,
                destPlaintextFile,
                conversationId,
                messageId,
                mediaKeyB64,
                expectedSha256B64
            )
        }
    }

    fun wrapLocalSecret(ownerUid: String, purpose: String, plaintextUtf8: String): String {
        val enc = keyWrapper.encrypt(identityAlias(ownerUid), plaintextUtf8.toByteArray(Charsets.UTF_8), secretAad(ownerUid, purpose))
        return E2eeCryptoEngine.b64Encode(enc)
    }

    fun unwrapLocalSecret(ownerUid: String, purpose: String, wrappedB64: String): String {
        val dec = keyWrapper.decrypt(identityAlias(ownerUid), E2eeCryptoEngine.b64Decode(wrappedB64), secretAad(ownerUid, purpose))
        return String(dec, Charsets.UTF_8)
    }

    suspend fun deleteCachedMessage(ownerUid: String, messageId: String) = withContext(Dispatchers.IO) {
        dao.deleteCachedMessage(ownerUid, messageId)
    }

    suspend fun deleteCachedForConversation(ownerUid: String, conversationId: String) = withContext(Dispatchers.IO) {
        dao.deleteCachedForConversation(ownerUid, conversationId)
    }

    fun clearMemoryCache() {
        unlockedCache.clear()
        bundleCache.clear()
    }

    /**
     * Permanently deletes local E2EE private keys, Keystore master key, trusted peer pins,
     * encrypted message cache, and the remote public key bundle (used on account deletion).
     */
    suspend fun wipeAllForUser(ownerUid: String) = withContext(Dispatchers.IO) {
        mutexFor(ownerUid).withLock {
            unlockedCache.remove(ownerUid)
            bundleCache.clear()
            runCatching { keyBundleGateway.deletePublicKeyBundle(ownerUid) }
            runCatching { dao.deleteAllCachedMessages(ownerUid) }
            runCatching { dao.deleteAllTrustedPeers(ownerUid) }
            runCatching { dao.deleteIdentity(ownerUid) }
            runCatching { keyWrapper.deleteKey(identityAlias(ownerUid)) }
        }
    }

    private suspend fun getOrCreateUnlockedIdentity(ownerUid: String): UnlockedIdentity {
        unlockedCache[ownerUid]?.let { return it }
        return mutexFor(ownerUid).withLock {
            unlockedCache[ownerUid]?.let { return@withLock it }
            val existing = dao.getIdentity(ownerUid)
            val masterAead = keyWrapper.asTinkAead(identityAlias(ownerUid))
            if (existing != null) {
                val hpkePriv = E2eeCryptoEngine.parseEncryptedKeyset(
                    E2eeCryptoEngine.b64Decode(existing.hpkePrivateEncryptedB64),
                    masterAead,
                    hpkeAad(ownerUid)
                )
                val signPriv = E2eeCryptoEngine.parseEncryptedKeyset(
                    E2eeCryptoEngine.b64Decode(existing.signingPrivateEncryptedB64),
                    masterAead,
                    signAad(ownerUid)
                )
                return@withLock UnlockedIdentity(existing, hpkePriv, signPriv).also {
                    unlockedCache[ownerUid] = it
                }
            }
            val remote = keyBundleGateway.getPublicKeyBundle(ownerUid)
            val nextVersion = (remote?.keyVersion ?: 0) + 1
            val generated = E2eeCryptoEngine.generateIdentity()
            val now = nowMs()
            val hpkeEnc = E2eeCryptoEngine.serializeEncryptedKeyset(generated.hpkePrivateHandle, masterAead, hpkeAad(ownerUid))
            val signEnc = E2eeCryptoEngine.serializeEncryptedKeyset(generated.signingPrivateHandle, masterAead, signAad(ownerUid))
            val entity = E2eeIdentityEntity(
                ownerUid = ownerUid,
                keyVersion = nextVersion,
                deviceId = UUID.randomUUID().toString(),
                hpkePrivateEncryptedB64 = E2eeCryptoEngine.b64Encode(hpkeEnc),
                signingPrivateEncryptedB64 = E2eeCryptoEngine.b64Encode(signEnc),
                hpkePublicKeyB64 = generated.hpkePublicKeyB64,
                signingPublicKeyB64 = generated.signingPublicKeyB64,
                fingerprint = generated.fingerprint,
                publishedToServer = false,
                createdAtMs = now,
                updatedAtMs = now
            )
            dao.upsertIdentity(entity)
            UnlockedIdentity(entity, generated.hpkePrivateHandle, generated.signingPrivateHandle).also {
                unlockedCache[ownerUid] = it
            }
        }
    }

    private suspend fun fetchValidatedBundle(uid: String, forceRefresh: Boolean): PublicKeyBundle? {
        val now = nowMs()
        if (!forceRefresh) {
            val cached = bundleCache[uid]
            if (cached != null && now - cached.fetchedAtMs <= BUNDLE_CACHE_TTL_MS) {
                return cached.bundle
            }
        }
        val fetched = keyBundleGateway.getPublicKeyBundle(uid) ?: return null
        if (fetched.effectiveUid != uid || fetched.protocol != E2eeConstants.PROTOCOL_NAME) return null
        val computedFp = runCatching {
            E2eeCryptoEngine.computeFingerprint(fetched.hpkePublicKeyB64, fetched.signingPublicKeyB64)
        }.getOrNull() ?: return null
        if (!E2eeCryptoEngine.constantTimeEquals(computedFp, fetched.fingerprint)) return null
        bundleCache[uid] = CachedBundle(fetched, now)
        return fetched
    }

    private suspend fun storeCachedPayload(
        ownerUid: String,
        conversationId: String,
        messageId: String,
        ciphertextB64: String,
        payload: DecryptedMessagePayload,
        status: String
    ) {
        runCatching {
            val ctHash = E2eeCryptoEngine.sha256Hex(ciphertextB64).take(24)
            val encrypted = keyWrapper.encrypt(identityAlias(ownerUid), payload.toJsonBytes(), cacheAad(ownerUid, messageId))
            dao.upsertCachedMessage(
                E2eeDecryptedCacheEntity(
                    ownerUid = ownerUid,
                    messageId = messageId,
                    conversationId = conversationId,
                    ciphertextHash = ctHash,
                    payloadEncryptedB64 = E2eeCryptoEngine.b64Encode(encrypted),
                    status = status,
                    updatedAtMs = nowMs()
                )
            )
        }
    }

    private suspend fun loadCachedPayload(
        ownerUid: String,
        messageId: String,
        expectedCtHash: String
    ): Pair<DecryptedMessagePayload, String>? = runCatching {
        val row = dao.getCachedMessage(ownerUid, messageId) ?: return null
        if (row.ciphertextHash != expectedCtHash) return null
        val decrypted = keyWrapper.decrypt(
            identityAlias(ownerUid),
            E2eeCryptoEngine.b64Decode(row.payloadEncryptedB64),
            cacheAad(ownerUid, messageId)
        )
        DecryptedMessagePayload.fromJsonBytes(decrypted) to row.status
    }.getOrNull()

    private fun applyDecryptedPayload(
        message: Message,
        payload: DecryptedMessagePayload,
        status: String
    ): Message = message.copy(
        body = payload.body,
        replyToPreview = payload.replyToPreview ?: message.replyToPreview,
        locationLat = payload.locationLat ?: message.locationLat,
        locationLng = payload.locationLng ?: message.locationLng,
        locationLabel = payload.locationLabel ?: message.locationLabel,
        mediaMimeType = payload.mediaMimeType ?: message.mediaMimeType,
        mediaFileName = payload.mediaFileName ?: message.mediaFileName,
        mediaSizeBytes = payload.mediaSizeBytes ?: message.mediaSizeBytes,
        e2eeStatus = status,
        e2eeError = null,
        e2eeMediaKeyB64 = payload.mediaKeyB64,
        e2eeMediaSha256B64 = payload.mediaSha256B64,
        e2eeMediaEncrypted = !payload.mediaKeyB64.isNullOrBlank() && !payload.mediaSha256B64.isNullOrBlank()
    )

    private fun E2eeIdentityEntity.toPublicBundle(): PublicKeyBundle = PublicKeyBundle(
        id = ownerUid,
        uid = ownerUid,
        protocol = E2eeConstants.PROTOCOL_NAME,
        keyVersion = keyVersion,
        deviceId = deviceId,
        hpkePublicKeyB64 = hpkePublicKeyB64,
        signingPublicKeyB64 = signingPublicKeyB64,
        fingerprint = fingerprint
    )

    private fun E2eeIdentityEntity.toSummary(): LocalIdentitySummary = LocalIdentitySummary(
        ownerUid = ownerUid,
        keyVersion = keyVersion,
        deviceId = deviceId,
        fingerprint = fingerprint,
        publishedToServer = publishedToServer,
        updatedAtMs = updatedAtMs
    )

    private fun PublicKeyBundle.toTrustedPeer(
        ownerUid: String,
        verified: Boolean,
        keyChanged: Boolean,
        previousFingerprint: String?,
        now: Long
    ): E2eeTrustedPeerEntity = E2eeTrustedPeerEntity(
        ownerUid = ownerUid,
        peerUid = effectiveUid,
        keyVersion = keyVersion,
        hpkePublicKeyB64 = hpkePublicKeyB64,
        signingPublicKeyB64 = signingPublicKeyB64,
        fingerprint = fingerprint,
        verified = verified,
        keyChanged = keyChanged,
        previousFingerprint = previousFingerprint,
        updatedAtMs = now
    )
}

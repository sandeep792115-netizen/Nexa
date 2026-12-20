package com.example.nexa.core.crypto

import com.example.nexa.core.common.Validators
import com.example.nexa.core.security.OperationType
import com.example.nexa.core.security.handleFirestoreError
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Abstraction for storing and fetching public-only E2EE key bundles (`/keyBundles/{uid}`).
 */
interface KeyBundleGateway {
    suspend fun getPublicKeyBundle(uid: String): PublicKeyBundle?
    suspend fun publishPublicKeyBundle(
        uid: String,
        keyVersion: Int,
        deviceId: String,
        hpkePublicKeyB64: String,
        signingPublicKeyB64: String,
        fingerprint: String
    ): Result<Unit>
    suspend fun deletePublicKeyBundle(uid: String): Result<Unit>
}

class FirestoreKeyBundleGateway(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) : KeyBundleGateway {
    private val collection = db.collection("keyBundles")

    override suspend fun getPublicKeyBundle(uid: String): PublicKeyBundle? {
        if (!Validators.isValidId(uid)) return null
        return runCatching {
            collection.document(uid).get().await().toObject(PublicKeyBundle::class.java)
        }.onFailure { err ->
            handleFirestoreError(err, OperationType.GET, "keyBundles/$uid")
        }.getOrNull()
    }

    override suspend fun publishPublicKeyBundle(
        uid: String,
        keyVersion: Int,
        deviceId: String,
        hpkePublicKeyB64: String,
        signingPublicKeyB64: String,
        fingerprint: String
    ): Result<Unit> = runCatching {
        val current = auth.currentUser?.uid ?: error("Sign in required.")
        require(current == uid && Validators.isValidId(uid)) { "Invalid identity key owner." }
        val data = hashMapOf<String, Any>(
            "uid" to uid,
            "protocol" to E2eeConstants.PROTOCOL_NAME,
            "keyVersion" to keyVersion,
            "deviceId" to deviceId.take(64),
            "hpkePublicKeyB64" to hpkePublicKeyB64,
            "signingPublicKeyB64" to signingPublicKeyB64,
            "fingerprint" to fingerprint,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        collection.document(uid).set(data).await()
        Unit
    }.onFailure { err ->
        handleFirestoreError(err, OperationType.WRITE, "keyBundles/$uid")
    }

    override suspend fun deletePublicKeyBundle(uid: String): Result<Unit> = runCatching {
        val current = auth.currentUser?.uid ?: return@runCatching
        if (current == uid && Validators.isValidId(uid)) {
            collection.document(uid).delete().await()
        }
    }
}

package com.example.nexa.core.security

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

/**
 * Formats and logs Firestore errors without emitting PII (email addresses, raw user IDs in release,
 * or message contents) to Android Logcat.
 */
fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        Firebase.auth.currentUser
    } catch (_: Exception) {
        null
    }

    val errorCode = (rootError as? FirebaseFirestoreException)?.code?.name ?: rootError.javaClass.simpleName
    val providerIds = currentUser?.providerData?.map { it.providerId }?.distinct() ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("isSignedIn", currentUser != null)
        put("emailVerified", currentUser?.isEmailVerified ?: false)
        put("providers", JSONArray(providerIds))
    }

    val sanitizedPath = path?.split("/")?.mapIndexed { idx, seg ->
        if (idx % 2 == 1 && seg.length > 12) "${seg.take(4)}…${seg.takeLast(2)}" else seg
    }?.joinToString("/")

    val errorInfoJson = JSONObject().apply {
        put("code", errorCode)
        put("operationType", operationType.value)
        put("path", sanitizedPath)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    if (BuildConfig.DEBUG) {
        Log.e("FirestoreError", "Firestore Error: $jsonString")
    } else {
        Log.w("FirestoreError", "Firestore ${operationType.value} failed ($errorCode)")
    }
    return jsonString
}

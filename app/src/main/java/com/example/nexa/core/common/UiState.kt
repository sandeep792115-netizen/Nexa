package com.example.nexa.core.common

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

fun unwrapFirestoreErrorOrRethrow(error: Throwable): Throwable {
    val firestoreError = generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
    if (firestoreError == null && error is CancellationException) {
        throw error
    }
    return firestoreError ?: error
}

fun friendlyErrorMessage(error: Throwable, fallback: String): String {
    val msg = error.message.orEmpty()
    return when {
        error is kotlinx.coroutines.TimeoutCancellationException ->
            "Connection timed out. Changes will retry automatically."
        msg.contains("Quota exceeded for quota metric 'Free daily read units", ignoreCase = true) ->
            "Daily free Firestore read limit reached. It resets tomorrow, or check your Firebase database usage."
        msg.contains("Quota exceeded", ignoreCase = true) ->
            "Free tier usage quota reached. Please try again later."
        msg.contains("PERMISSION_DENIED", ignoreCase = true) ->
            "You do not have permission to perform this action."
        msg.contains("UNAVAILABLE", ignoreCase = true) ->
            "Network unavailable. Changes will sync when reconnected."
        msg.contains("ALREADY_EXISTS", ignoreCase = true) ->
            "That item already exists."
        msg.contains("NOT_FOUND", ignoreCase = true) ->
            "The requested record was not found."
        else -> error.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
    }
}

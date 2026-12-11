package com.gundil.lifetracking.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await

/** Stores this device's FCM token in users/{uid}.fcmTokens so the Cloud Function can reach it. */
object PushTokens {
    fun save(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .set(mapOf("fcmTokens" to FieldValue.arrayUnion(token)), SetOptions.merge())
    }

    suspend fun register() {
        runCatching { save(FirebaseMessaging.getInstance().token.await()) }
    }

    /** Call before sign-out, while the user is still authenticated. */
    suspend fun unregister() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            FirebaseFirestore.getInstance().collection("users").document(uid)
                .update("fcmTokens", FieldValue.arrayRemove(token)).await()
        }
    }
}

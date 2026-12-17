package com.gundil.lifetracking.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Stores this device's FCM token in users/{uid}.fcmTokens so the Cloud Function can reach it. */
object PushTokens {
    fun save(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .set(mapOf("fcmTokens" to FieldValue.arrayUnion(token)), SetOptions.merge())
    }

    suspend fun register() {
        runCatching {
            FirebaseMessaging.getInstance().isAutoInitEnabled = true // off while another server was in use
            save(FirebaseMessaging.getInstance().token.await())
        }
    }

    /**
     * Another server (Supabase, PocketBase) is in use: stop Firebase push on this phone.
     * Removes this phone's token from the old Firebase account (so a Cloud Function cannot reach
     * it), deletes the token, turns off token auto-init and signs out of Firebase.
     * Notifications then come only from the location service, which reads the active server.
     */
    fun stopFirebase(context: android.content.Context) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                FirebaseMessaging.getInstance().isAutoInitEnabled = false
                unregister()
                FirebaseMessaging.getInstance().deleteToken().await()
                FirebaseAuth.getInstance().signOut()
            }
        }
    }

    /** True when Firebase is the server in use, so tokens may be saved. */
    fun firebaseActive(context: android.content.Context): Boolean = ServerConfig(context).backend == Backend.FIREBASE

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

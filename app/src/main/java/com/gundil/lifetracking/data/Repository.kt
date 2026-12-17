package com.gundil.lifetracking.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Backend contract. Implemented by [FirebaseRepository], [pocketbase.PocketBaseRepository] (live) and [DemoRepository] (offline). */
interface Repository {
    val isDemo: Boolean
    /** Shown in Settings, e.g. "Live (Firebase)". */
    val backendLabel: String
    val currentUser: StateFlow<UserProfile?>

    suspend fun signIn(email: String, password: String)
    suspend fun signUp(name: String, email: String, password: String)
    suspend fun signOut()
    suspend fun updateName(name: String)

    fun circles(): Flow<List<Circle>>
    suspend fun createCircle(name: String): Circle
    suspend fun joinCircle(inviteCode: String): Circle
    suspend fun leaveCircle(circleId: String)

    fun members(circleId: String): Flow<List<Member>>
    fun places(circleId: String): Flow<List<Place>>
    fun alerts(circleId: String): Flow<List<Alert>>

    /** Returns the new place id. */
    suspend fun addPlace(circleId: String, place: Place): String
    suspend fun updatePlace(circleId: String, place: Place)
    suspend fun removePlace(circleId: String, placeId: String)

    suspend fun publishLocation(location: MyLocation)
    suspend fun setSharing(enabled: Boolean)
    suspend fun postAlert(type: AlertType, message: String, lat: Double? = null, lng: Double? = null, placeId: String? = null)

    /** Last 24 h of [uid]'s positions, readable only by members of [circleId]. */
    fun messages(circleId: String): Flow<List<ChatMessage>>
    suspend fun sendMessage(circleId: String, text: String)

    /**
     * Copies a chat message or alert from another server ("Move to new server"). Server rules allow
     * writes only as the signed-in user, so the copy is sent as me; it keeps its time and sender name.
     */
    suspend fun importMessage(circleId: String, message: ChatMessage)
    suspend fun importAlert(circleId: String, alert: Alert)

    /** Drives of all circle members, last 7 days. */
    fun drives(circleId: String): Flow<List<Drive>>
    suspend fun recordDrive(drive: Drive)
    /** Activity log (stays, walks, drives) of all circle members, last 7 days. */
    fun activities(circleId: String): Flow<List<Activity>>
    suspend fun recordActivity(activity: Activity)

    fun history(circleId: String, uid: String): Flow<List<LocationPoint>>
}

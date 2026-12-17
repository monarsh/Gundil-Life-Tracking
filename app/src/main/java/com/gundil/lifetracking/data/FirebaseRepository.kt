package com.gundil.lifetracking.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Firestore layout:
 *  users/{uid}                         name, email, fcmTokens[]   (owner only)
 *  invites/{code}                      circleId, createdBy        (get by code, no list)
 *  circles/{cid}                       name, inviteCode, ownerId, memberIds[], joinCode
 *  circles/{cid}/members/{uid}/history/{id}   lat, lng, time   (circle members only)
 *  circles/{cid}/members/{uid}         Member
 *  circles/{cid}/places/{pid}          Place
 *  circles/{cid}/alerts/{aid}          Alert
 *  circles/{cid}/messages/{mid}        ChatMessage
 *  circles/{cid}/drives/{did}          Drive
 *  circles/{cid}/activity/{aid}        Activity
 */
class FirebaseRepository : Repository {
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val _user = MutableStateFlow(auth.currentUser?.toProfile())

    override val isDemo = false
    override val backendLabel = "Live (Firebase)"
    override val currentUser: StateFlow<UserProfile?> = _user

    private var sharing = true
    private var lastHistoryLat = Double.NaN
    private var lastHistoryLng = Double.NaN
    private var lastHistoryAt = 0L

    init {
        auth.addAuthStateListener { _user.value = it.currentUser?.toProfile() }
        // Refresh the token on every start; it can change after reinstall or data clear.
        if (auth.currentUser != null) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
            .launch { PushTokens.register() }
    }

    private fun com.google.firebase.auth.FirebaseUser.toProfile() =
        UserProfile(uid, displayName ?: email?.substringBefore('@') ?: "Me", email ?: "")

    private fun uid() = auth.currentUser?.uid ?: error("Not signed in")

    /**
     * Live query that survives errors. Right after creating or joining a circle, the local
     * cache can start a listener before the server knows you are a member; the server then
     * answers PERMISSION_DENIED and Firestore closes that listener for good. Here we listen
     * again after 1 s, 2 s, 4 s ... (max 30 s) until the read is allowed.
     */
    private fun liveQuery(query: Query): Flow<QuerySnapshot> = callbackFlow {
        var reg: ListenerRegistration? = null
        var backoffMs = 1_000L
        fun subscribe() {
            reg = query.addSnapshotListener { snap, err ->
                if (err != null) {
                    reg?.remove()
                    val wait = backoffMs
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    launch { delay(wait); subscribe() }
                    return@addSnapshotListener
                }
                backoffMs = 1_000L
                if (snap != null) trySend(snap)
            }
        }
        subscribe()
        awaitClose { reg?.remove() }
    }

    override suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
        _user.value = auth.currentUser?.toProfile()
        PushTokens.register()
    }

    override suspend fun signUp(name: String, email: String, password: String) {
        auth.createUserWithEmailAndPassword(email.trim(), password).await()
        updateName(name)
        PushTokens.register()
    }

    override suspend fun signOut() {
        PushTokens.unregister()
        auth.signOut()
        _user.value = null
    }

    override suspend fun updateName(name: String) {
        val user = auth.currentUser ?: return
        user.updateProfile(userProfileChangeRequest { displayName = name.trim() }).await()
        db.collection("users").document(user.uid)
            .set(mapOf("name" to name.trim(), "email" to (user.email ?: "")), SetOptions.merge()).await()
        circleIds().forEach {
            db.collection("circles").document(it).collection("members").document(user.uid)
                .set(mapOf("uid" to user.uid, "name" to name.trim()), SetOptions.merge()).await()
        }
        _user.value = user.toProfile().copy(name = name.trim())
    }

    private suspend fun circleIds(): List<String> =
        db.collection("circles").whereArrayContains("memberIds", uid()).get().await().documents.map { it.id }

    override fun circles(): Flow<List<Circle>> {
        val me = auth.currentUser?.uid ?: return emptyFlow()
        return liveQuery(db.collection("circles").whereArrayContains("memberIds", me))
            .map { snap -> snap.documents.mapNotNull { d -> d.toObject(Circle::class.java)?.copy(id = d.id) } }
    }

    private suspend fun addSelfAsMember(circleId: String) {
        val me = currentUser.value ?: return
        db.collection("circles").document(circleId).collection("members").document(me.uid)
            .set(mapOf("uid" to me.uid, "name" to me.name, "sharing" to sharing), SetOptions.merge()).await()
    }

    override suspend fun createCircle(name: String): Circle {
        val ref = db.collection("circles").document()
        var code = InviteCodes.generate()
        while (db.collection("invites").document(code).get().await().exists()) code = InviteCodes.generate()
        val circle = Circle(ref.id, name.trim(), code, uid(), listOf(uid()))
        ref.set(circle.copy(id = "")).await()
        db.collection("invites").document(code).set(mapOf("circleId" to ref.id, "createdBy" to uid())).await()
        addSelfAsMember(ref.id)
        return circle
    }

    override suspend fun joinCircle(inviteCode: String): Circle {
        val code = InviteCodes.normalize(inviteCode)
        val invite = db.collection("invites").document(code).get().await()
        val circleId = invite.getString("circleId") ?: error("No circle found for code $code")
        val ref = db.collection("circles").document(circleId)
        // Rules check that joinCode matches an invite for this circle.
        ref.update(mapOf("memberIds" to FieldValue.arrayUnion(uid()), "joinCode" to code)).await()
        addSelfAsMember(circleId)
        val doc = ref.get().await()
        return doc.toObject(Circle::class.java)!!.copy(id = doc.id)
    }

    override suspend fun leaveCircle(circleId: String) {
        val ref = db.collection("circles").document(circleId)
        ref.collection("members").document(uid()).delete().await()
        ref.update("memberIds", FieldValue.arrayRemove(uid())).await()
    }

    private inline fun <reified T : Any> collectionFlow(
        circleId: String, name: String, crossinline map: (T, String) -> T, orderBy: String? = null,
    ): Flow<List<T>> {
        var q: Query = db.collection("circles").document(circleId).collection(name)
        if (orderBy != null) q = q.orderBy(orderBy, Query.Direction.DESCENDING).limit(100)
        return liveQuery(q).map { snap -> snap.documents.mapNotNull { d -> d.toObject(T::class.java)?.let { map(it, d.id) } } }
    }

    override fun members(circleId: String) = collectionFlow<Member>(circleId, "members", { m, id -> m.copy(uid = id) })
    override fun places(circleId: String) = collectionFlow<Place>(circleId, "places", { p, id -> p.copy(id = id) })
    override fun alerts(circleId: String) = collectionFlow<Alert>(circleId, "alerts", { a, id -> a.copy(id = id) }, "createdAt")

    override suspend fun addPlace(circleId: String, place: Place): String {
        // Write only the fields (not the empty id) so the document matches the rules.
        val data = mapOf("name" to place.name, "lat" to place.lat, "lng" to place.lng, "radiusM" to place.radiusM)
        return db.collection("circles").document(circleId).collection("places").add(data).await().id
    }

    override suspend fun updatePlace(circleId: String, place: Place) {
        db.collection("circles").document(circleId).collection("places").document(place.id)
            .set(mapOf("name" to place.name, "lat" to place.lat, "lng" to place.lng, "radiusM" to place.radiusM), SetOptions.merge()).await()
    }

    override suspend fun removePlace(circleId: String, placeId: String) {
        db.collection("circles").document(circleId).collection("places").document(placeId).delete().await()
    }

    override suspend fun publishLocation(location: MyLocation) {
        val me = currentUser.value ?: return
        if (!sharing) return
        val now = System.currentTimeMillis()
        val data = mutableMapOf<String, Any?>(
            "uid" to me.uid, "name" to me.name, "lat" to location.lat, "lng" to location.lng,
            "accuracy" to location.accuracy, "speedMps" to location.speedMps, "battery" to location.battery,
            "charging" to location.charging, "sharing" to true, "updatedAt" to now,
            "moving" to location.moving,
        )
        location.trail?.let { data["trail"] = it }
        val circles = circleIds()
        circles.forEach {
            db.collection("circles").document(it).collection("members").document(me.uid).set(data, SetOptions.merge())
        }
        // History: at most every 5 min, and only after a 50 m move. A still phone writes nothing,
        // which saves radio wake-ups (history shows a line only when there is movement anyway).
        val movedForHistory = lastHistoryLat.isNaN() ||
            com.gundil.lifetracking.car.distanceM(lastHistoryLat, lastHistoryLng, location.lat, location.lng) >= 50.0
        if (now - lastHistoryAt > 5 * 60_000 && movedForHistory) {
            lastHistoryAt = now
            lastHistoryLat = location.lat; lastHistoryLng = location.lng
            // History lives under each circle so only circle members can read it.
            circles.forEach {
                db.collection("circles").document(it).collection("members").document(me.uid)
                    .collection("history").add(LocationPoint(location.lat, location.lng, now))
            }
        }
    }

    override suspend fun setSharing(enabled: Boolean) {
        sharing = enabled
        val me = uid()
        circleIds().forEach {
            db.collection("circles").document(it).collection("members").document(me)
                .set(mapOf("sharing" to enabled), SetOptions.merge()).await()
        }
    }

    override suspend fun postAlert(type: AlertType, message: String, lat: Double?, lng: Double?, placeId: String?) {
        val me = currentUser.value ?: return
        val alert = Alert("", type.name, message, me.uid, me.name, System.currentTimeMillis(), lat, lng, placeId)
        circleIds().forEach {
            db.collection("circles").document(it).collection("alerts").add(alert).await()
        }
    }

    override fun messages(circleId: String): Flow<List<ChatMessage>> =
        liveQuery(db.collection("circles").document(circleId).collection("messages")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(200))
            .map { snap -> snap.documents.mapNotNull { d -> d.toObject(ChatMessage::class.java)?.copy(id = d.id) }.reversed() }

    override suspend fun sendMessage(circleId: String, text: String) {
        val me = currentUser.value ?: return
        val msg = ChatMessage("", text.trim().take(2000), me.uid, me.name, System.currentTimeMillis())
        db.collection("circles").document(circleId).collection("messages").add(msg).await()
    }

    override suspend fun importMessage(circleId: String, message: ChatMessage) {
        val me = currentUser.value ?: return
        db.collection("circles").document(circleId).collection("messages")
            .add(message.copy(id = "", fromUid = me.uid, text = message.text.take(2000))).await()
    }

    override suspend fun importAlert(circleId: String, alert: Alert) {
        val me = currentUser.value ?: return
        db.collection("circles").document(circleId).collection("alerts").add(alert.copy(id = "", fromUid = me.uid)).await()
    }

    override fun drives(circleId: String): Flow<List<Drive>> {
        val since = System.currentTimeMillis() - 7 * 86_400_000L
        return liveQuery(db.collection("circles").document(circleId).collection("drives")
            .whereGreaterThan("endAt", since).orderBy("endAt", Query.Direction.DESCENDING))
            .map { snap -> snap.documents.mapNotNull { d -> d.toObject(Drive::class.java)?.copy(id = d.id) } }
    }

    override suspend fun recordDrive(drive: Drive) {
        val me = currentUser.value ?: return
        val d = drive.copy(id = "", uid = me.uid, name = me.name)
        circleIds().forEach { db.collection("circles").document(it).collection("drives").add(d).await() }
    }

    override fun activities(circleId: String): Flow<List<Activity>> {
        val since = System.currentTimeMillis() - 7 * 86_400_000L
        return liveQuery(db.collection("circles").document(circleId).collection("activity")
            .whereGreaterThan("endAt", since).orderBy("endAt", Query.Direction.DESCENDING).limit(500))
            .map { snap -> snap.documents.mapNotNull { d -> runCatching { d.toObject(Activity::class.java)?.copy(id = d.id) }.getOrNull() } }
    }

    override suspend fun recordActivity(activity: Activity) {
        val me = currentUser.value ?: return
        val a = activity.copy(id = "", uid = me.uid, name = me.name)
        circleIds().forEach { db.collection("circles").document(it).collection("activity").add(a).await() }
    }

    override fun history(circleId: String, uid: String): Flow<List<LocationPoint>> {
        val since = System.currentTimeMillis() - 24 * 3600_000L
        return liveQuery(db.collection("circles").document(circleId).collection("members").document(uid).collection("history")
            .whereGreaterThan("time", since).orderBy("time"))
            .map { snap -> snap.documents.mapNotNull { it.toObject(LocationPoint::class.java) } }
    }
}

object InviteCodes {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    fun generate(): String = (1..6).map { ALPHABET.random() }.joinToString("")
    fun normalize(code: String) = code.uppercase().filter { it.isLetterOrDigit() }
}

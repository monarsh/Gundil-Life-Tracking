package com.gundil.lifetracking.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.Drive
import com.gundil.lifetracking.data.LocationPoint
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.ServiceLocator
import com.gundil.lifetracking.data.Settings
import com.gundil.lifetracking.location.LocationService
import com.gundil.lifetracking.smarthome.SmartHomeStore
import com.gundil.lifetracking.backup.SettingsBackup
import com.gundil.lifetracking.BuildConfig
import com.gundil.lifetracking.update.AppRelease
import com.gundil.lifetracking.update.SemVer
import com.gundil.lifetracking.update.UpdateChecker
import com.gundil.lifetracking.update.UpdateInstaller
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repo = ServiceLocator.repository(app)
    val settings = Settings(app)

    val user = repo.currentUser
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val sharing = MutableStateFlow(settings.sharingEnabled)
    val emergencyNumber = MutableStateFlow(settings.emergencyNumber)

    val circles: StateFlow<List<Circle>> = user.flatMapLatest { if (it == null) flowOf(emptyList()) else repo.circles() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val selectedId = MutableStateFlow(settings.selectedCircleId)

    val circle: StateFlow<Circle?> = combine(circles, selectedId) { list, id -> list.firstOrNull { it.id == id } ?: list.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun <T> perCircle(block: (String) -> kotlinx.coroutines.flow.Flow<List<T>>): StateFlow<List<T>> =
        circle.flatMapLatest { c -> if (c == null) flowOf(emptyList()) else block(c.id) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val members: StateFlow<List<Member>> = perCircle { repo.members(it) }
    val places: StateFlow<List<Place>> = perCircle { repo.places(it) }
    val alerts: StateFlow<List<Alert>> = perCircle { repo.alerts(it) }
    val messages: StateFlow<List<ChatMessage>> = perCircle { repo.messages(it) }
    val drives: StateFlow<List<Drive>> = perCircle { repo.drives(it) }
    val activities: StateFlow<List<com.gundil.lifetracking.data.Activity>> = perCircle { repo.activities(it) }

    val focusedMember = MutableStateFlow<String?>(null)
    val history: StateFlow<List<LocationPoint>> = combine(focusedMember, circle) { uid, c -> uid to c?.id }.flatMapLatest { (uid, cid) ->
        if (uid == null || cid == null) flowOf(emptyList()) else repo.history(cid, uid)
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        busy.value = true
        try { block() } catch (e: Exception) { message.value = friendlyError(e) } finally { busy.value = false }
    }

    fun signIn(email: String, password: String) = run { repo.signIn(email, password) }
    fun signUp(name: String, email: String, password: String) = run { repo.signUp(name, email, password) }
    fun signOut() = run {
        LocationService.stop(getApplication())
        repo.signOut()
    }
    fun updateName(name: String) = run { repo.updateName(name); message.value = "Name updated" }

    fun selectCircle(id: String) { selectedId.value = id; settings.selectedCircleId = id }
    fun createCircle(name: String) = run { selectCircle(repo.createCircle(name).id); message.value = "Circle \"$name\" created" }
    fun joinCircle(code: String) = run { val c = repo.joinCircle(code); selectCircle(c.id); message.value = "Joined ${c.name}" }
    fun leaveCircle() = run { circle.value?.let { repo.leaveCircle(it.id) } }

    fun addPlace(name: String, lat: Double, lng: Double, radius: Float) = run {
        val c = circle.value ?: error("Join or create a circle first")
        repo.addPlace(c.id, Place(name = name, lat = lat, lng = lng, radiusM = radius))
        message.value = "Place \"$name\" saved"
    }
    fun updatePlace(place: Place) = run {
        val c = circle.value ?: error("Join or create a circle first")
        repo.updatePlace(c.id, place)
        // Smart Life rules match by place id; keep their shown name in step.
        val store = SmartHomeStore(getApplication())
        val rules = store.rules
        if (rules.any { it.placeId == place.id && it.placeName != place.name })
            store.rules = rules.map { if (it.placeId == place.id) it.copy(placeName = place.name) else it }
        message.value = "Place \"${place.name}\" updated"
    }
    fun removePlace(id: String) = run { circle.value?.let { repo.removePlace(it.id, id) } }

    fun setSharing(enabled: Boolean) = run {
        sharing.value = enabled
        settings.sharingEnabled = enabled
        repo.setSharing(enabled)
        if (enabled) LocationService.start(getApplication()) else LocationService.stop(getApplication())
    }

    /** Data saved before a server switch, waiting to be copied here ([ServerMove]). */
    val pendingMove = MutableStateFlow(com.gundil.lifetracking.backup.ServerMove.pending(getApplication()))
    /** "Later" hides the move question until the app starts again. */
    val moveLater = MutableStateFlow(false)

    fun moveData() = run {
        val app = getApplication<Application>()
        val cid = circle.value?.id ?: error("Create or join a circle first.")
        val s = com.gundil.lifetracking.backup.ServerMove.run(app, repo, cid)
        pendingMove.value = null
        settings.selectedCircleId?.let { selectedId.value = it }
        message.value = "Moved: ${s.placesAdded} places, ${s.messagesAdded} messages, ${s.alertsAdded} alerts" +
            (if (s.placesKept > 0) " (${s.placesKept} places were already here)" else "")
    }

    fun discardMove() {
        com.gundil.lifetracking.backup.ServerMove.discard(getApplication())
        pendingMove.value = null
    }

    /** Writes all settings to [uri] (a file the user picked). */
    fun exportSettings(uri: android.net.Uri, includeKeys: Boolean) = run {
        val app = getApplication<Application>()
        val text = SettingsBackup.export(app, repo, includeKeys).toString(2)
        withContext(Dispatchers.IO) {
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Cannot write the file")
        }
        message.value = if (includeKeys) "Settings exported. The file has your Smart Life keys: keep it private." else "Settings exported"
    }

    /** Reads settings from [uri] and applies them now. */
    fun importSettings(uri: android.net.Uri) = run {
        val app = getApplication<Application>()
        val text = withContext(Dispatchers.IO) {
            app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("Cannot read the file")
        }
        val json = runCatching { org.json.JSONObject(text) }.getOrElse { throw IllegalArgumentException("Not a Gundil settings file") }
        val summary = SettingsBackup.import(app, repo, json, circle.value?.id)
        emergencyNumber.value = settings.emergencyNumber
        includePreReleases.value = settings.includePreReleases
        settings.selectedCircleId?.let { selectedId.value = it }
        if (sharing.value != settings.sharingEnabled) {
            sharing.value = settings.sharingEnabled
            repo.setSharing(settings.sharingEnabled)
            if (settings.sharingEnabled) LocationService.start(app) else LocationService.stop(app)
        }
        LocationService.powerSettingChanged(app)
        settingsVersion.value++
        message.value = "Settings imported: ${summary.placesAdded} places added, ${summary.placesKept} kept, ${summary.rules} Smart Life rules" +
            if (summary.hasKeys) "" else ". Connect Smart Life again (no keys in the file)."
    }

    /** Changes when settings are imported, so screens re-read local settings. */
    val settingsVersion = MutableStateFlow(0)

    fun setEmergencyNumber(n: String) { emergencyNumber.value = n; settings.emergencyNumber = n }

    fun sendSos() = run {
        val me = members.value.firstOrNull { it.uid == user.value?.uid }
        repo.postAlert(AlertType.SOS, "${user.value?.name} needs help!", me?.lat, me?.lng)
        message.value = "SOS sent to your circle"
    }

    fun sendMessage(text: String) = run {
        if (text.isBlank()) return@run
        val c = circle.value ?: error("Join or create a circle first")
        repo.sendMessage(c.id, text)
    }

    /** Tells the circle "I'm here", naming the place if inside one. */
    fun checkIn() = run {
        val name = user.value?.name ?: return@run
        val me = members.value.firstOrNull { it.uid == user.value?.uid && it.hasLocation }
            ?: error("No location yet. Wait for GPS and try again.")
        val place = places.value.firstOrNull {
            com.gundil.lifetracking.car.distanceM(me.lat, me.lng, it.lat, it.lng) <= it.radiusM
        }
        val text = if (place != null) "$name checked in at ${place.name}" else "$name checked in"
        repo.postAlert(AlertType.CHECK_IN, text, me.lat, me.lng)
        message.value = "Checked in"
    }

    // ---- Self update from GitHub releases ----
    sealed interface UpdateState {
        data object Idle : UpdateState
        data object Checking : UpdateState
        data object UpToDate : UpdateState
        data class Available(val release: AppRelease) : UpdateState
        data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
        data class NeedsPermission(val release: AppRelease, val apk: File) : UpdateState
        data class Error(val message: String) : UpdateState
    }

    val update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val includePreReleases = MutableStateFlow(settings.includePreReleases)
    private val currentVersion = SemVer.parse(BuildConfig.VERSION_NAME)

    fun setIncludePreReleases(v: Boolean) { includePreReleases.value = v; settings.includePreReleases = v }

    /** [manual] = from the Settings button: always checks and also reports "up to date". */
    fun checkForUpdates(manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!manual && now - settings.lastUpdateCheck < 6 * 3_600_000L) return
        if (update.value is UpdateState.Downloading) return
        viewModelScope.launch {
            update.value = UpdateState.Checking
            try {
                val cur = currentVersion ?: error("Unknown app version ${BuildConfig.VERSION_NAME}")
                val releases = withContext(Dispatchers.IO) { UpdateChecker.fetch(settings.includePreReleases) }
                settings.lastUpdateCheck = now
                val newest = UpdateChecker.newest(releases, cur)
                update.value = when {
                    newest == null -> if (manual) UpdateState.UpToDate else UpdateState.Idle
                    !manual && newest.tag == settings.skippedVersion -> UpdateState.Idle
                    else -> UpdateState.Available(newest)
                }
            } catch (e: Exception) {
                update.value = if (manual) UpdateState.Error(e.message ?: e.toString()) else UpdateState.Idle
            }
        }
    }

    fun skipUpdate(release: AppRelease) { settings.skippedVersion = release.tag; update.value = UpdateState.Idle }
    fun dismissUpdate() { update.value = UpdateState.Idle }

    fun downloadAndInstall(release: AppRelease) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            update.value = UpdateState.Downloading(release, 0f)
            try {
                val apk = withContext(Dispatchers.IO) {
                    UpdateInstaller.download(app, release) { p -> update.value = UpdateState.Downloading(release, p) }
                }
                installOrAsk(release, apk)
            } catch (e: Exception) {
                update.value = UpdateState.Error(e.message ?: e.toString())
            }
        }
    }

    /** Called again when the user comes back from the "install unknown apps" setting. */
    fun installOrAsk(release: AppRelease, apk: File) {
        val app = getApplication<Application>()
        if (UpdateInstaller.canInstall(app)) {
            update.value = UpdateState.Idle
            UpdateInstaller.install(app, apk)
        } else {
            update.value = UpdateState.NeedsPermission(release, apk)
        }
    }

    fun startSharingIfAllowed() { if (sharing.value && user.value != null) LocationService.start(getApplication()) }

    private fun friendlyError(e: Exception): String {
        val raw = e.message ?: e.toString()
        return when {
            "CONFIGURATION_NOT_FOUND" in raw || "OPERATION_NOT_ALLOWED" in raw || "sign-in provider is disabled" in raw ->
                "Email/Password sign-in is off. Turn it on in Firebase console > Authentication."
            "PERMISSION_DENIED" in raw -> "Firestore denied access. Deploy firebase/firestore.rules."
            "NOT_FOUND" in raw && "database" in raw -> "Firestore database not found. Create it in Firebase console."
            else -> raw
        }
    }
}

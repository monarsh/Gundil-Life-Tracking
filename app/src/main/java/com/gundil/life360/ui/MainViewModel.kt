package com.gundil.life360.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gundil.life360.data.Alert
import com.gundil.life360.data.AlertType
import com.gundil.life360.data.Circle
import com.gundil.life360.data.LocationPoint
import com.gundil.life360.data.Member
import com.gundil.life360.data.Place
import com.gundil.life360.data.ServiceLocator
import com.gundil.life360.data.Settings
import com.gundil.life360.location.LocationService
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

    val focusedMember = MutableStateFlow<String?>(null)
    val history: StateFlow<List<LocationPoint>> = focusedMember.flatMapLatest { if (it == null) emptyFlow() else repo.history(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        busy.value = true
        try { block() } catch (e: Exception) { message.value = e.message ?: e.toString() } finally { busy.value = false }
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
    fun removePlace(id: String) = run { circle.value?.let { repo.removePlace(it.id, id) } }

    fun setSharing(enabled: Boolean) = run {
        sharing.value = enabled
        settings.sharingEnabled = enabled
        repo.setSharing(enabled)
        if (enabled) LocationService.start(getApplication()) else LocationService.stop(getApplication())
    }

    fun setEmergencyNumber(n: String) { emergencyNumber.value = n; settings.emergencyNumber = n }

    fun sendSos() = run {
        val me = members.value.firstOrNull { it.uid == user.value?.uid }
        repo.postAlert(AlertType.SOS, "${user.value?.name} needs help!", me?.lat, me?.lng)
        message.value = "SOS sent to your circle"
    }

    fun startSharingIfAllowed() { if (sharing.value && user.value != null) LocationService.start(getApplication()) }
}

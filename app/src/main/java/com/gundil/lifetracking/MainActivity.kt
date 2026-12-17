package com.gundil.lifetracking

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.components.MapController
import com.gundil.lifetracking.ui.components.UpdateDialog
import com.gundil.lifetracking.ui.screens.AlertsScreen
import com.gundil.lifetracking.ui.screens.AuthScreen
import com.gundil.lifetracking.ui.screens.ChatScreen
import com.gundil.lifetracking.ui.screens.CircleScreen
import com.gundil.lifetracking.ui.screens.MapScreen
import com.gundil.lifetracking.ui.screens.PlacesScreen
import com.gundil.lifetracking.ui.screens.SettingsScreen
import com.gundil.lifetracking.ui.screens.SmartHomeScreen
import com.gundil.lifetracking.ui.theme.GundilTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        vm.checkForUpdates(manual = false)   // at most every 6 h
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GundilTheme {
                val user by vm.user.collectAsState()
                val snackbar = remember { SnackbarHostState() }
                val message by vm.message.collectAsState()
                LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }
                Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
                    Box(Modifier.padding(pad)) {
                        if (user == null) AuthScreen(vm) else { RequestPermissions(vm); MainNav(vm); com.gundil.lifetracking.ui.screens.MoveDialog(vm) }
                        UpdateDialog(vm)
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestPermissions(vm: MainViewModel) {
    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.startSharingIfAllowed() }
    val foreground = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        vm.startSharingIfAllowed()
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }
    LaunchedEffect(Unit) {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION) // motion sensor saves battery
        }
        foreground.launch(perms.toTypedArray())
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    MAP("map", "Map", Icons.Filled.Map),
    PLACES("places", "Places", Icons.Filled.Place),
    CHAT("chat", "Chat", Icons.AutoMirrored.Filled.Chat),
    ALERTS("alerts", "Alerts", Icons.Filled.Notifications),
    CIRCLE("circle", "Circle", Icons.Filled.Groups),
}

private const val SETTINGS_ROUTE = "settings"
private const val SMART_HOME_ROUTE = "smarthome"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainNav(vm: MainViewModel) {
    val nav = rememberNavController()
    val mapController = remember { MapController() }
    val current = nav.currentBackStackEntryAsState().value?.destination?.route
    fun go(route: String) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    // Tablets, foldables and landscape: navigation rail on the side. Phones: bottom bar.
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Scaffold(
        topBar = {
            if (current != Tab.MAP.route) TopAppBar(
                title = { Text(Tab.entries.firstOrNull { it.route == current }?.label ?: if (current == SMART_HOME_ROUTE) "Smart Life" else "Settings") },
                actions = {
                    if (current != SETTINGS_ROUTE) IconButton(onClick = { go(SETTINGS_ROUTE) }) { Icon(Icons.Filled.Settings, "Settings") }
                },
            )
        },
        bottomBar = {
            if (!wide) NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(selected = current == t.route, onClick = { go(t.route) },
                        icon = { Icon(t.icon, t.label) }, label = { Text(t.label) })
                }
            }
        },
    ) { pad ->
        Row(Modifier.padding(pad)) {
        if (wide) NavigationRail {
            Tab.entries.forEach { t ->
                NavigationRailItem(selected = current == t.route, onClick = { go(t.route) },
                    icon = { Icon(t.icon, t.label) }, label = { Text(t.label) })
            }
        }
        NavHost(nav, Tab.MAP.route, Modifier.weight(1f)) {
            composable(Tab.MAP.route) { MapScreen(vm, mapController, wide) { go(SETTINGS_ROUTE) } }
            composable(Tab.PLACES.route) { PlacesScreen(vm, mapController) }
            composable(Tab.ALERTS.route) { AlertsScreen(vm, mapController) { go(Tab.MAP.route) } }
            composable(Tab.CIRCLE.route) { CircleScreen(vm) }
            composable(Tab.CHAT.route) { ChatScreen(vm) }
            composable(SETTINGS_ROUTE) { SettingsScreen(vm) { nav.navigate(SMART_HOME_ROUTE) } }
            composable(SMART_HOME_ROUTE) { SmartHomeScreen(vm) }
        }
        }
    }
}

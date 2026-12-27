package com.rackpocket.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.rackpocket.app.Rack
import com.rackpocket.app.core.connector.Connectors
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.ui.add.AddProfileScreen
import com.rackpocket.app.ui.add.PickKindScreen
import com.rackpocket.app.ui.home.HomeScreen
import com.rackpocket.app.ui.settings.SettingsScreen

@Composable
fun AppNav() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpen = { profile -> nav.navigate("service/${profile.id}") },
                onAdd = { nav.navigate("add") },
                onSettings = { nav.navigate("settings") },
            )
        }
        composable("add") {
            PickKindScreen(onBack = { nav.popBackStack() }, onPick = { kind -> nav.navigate("add/${kind.name}") })
        }
        composable("add/{kind}") { entry ->
            val kind = ServiceKind.valueOf(entry.arguments?.getString("kind").orEmpty())
            AddProfileScreen(
                connector = Connectors.of(kind),
                onBack = { nav.popBackStack() },
                onDone = { nav.popBackStack("home", inclusive = false) },
            )
        }
        composable("service/{id}") { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val profiles by Rack.profiles.profiles.collectAsStateWithLifecycle()
            val profile = profiles.firstOrNull { it.id == id }
            if (profile == null) {
                // Removed while open: nothing left to show.
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                Connectors.of(profile.kind).Screen(profile = profile, onBack = { nav.popBackStack() })
            }
        }
        composable("settings") {
            SettingsScreen(onBack = { nav.popBackStack() })
        }
    }
}

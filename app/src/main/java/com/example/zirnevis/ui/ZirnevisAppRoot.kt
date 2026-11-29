package com.example.zirnevis.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.ui.theme.ZirnevisTheme
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class PlayerStudioRoute(val projectId: String)

@Serializable
data object SettingsRoute

@Composable
fun ZirnevisAppRoot(
    viewModel: StudioViewModel = viewModel(),
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val createdProjectId by viewModel.lastCreatedProjectId.collectAsStateWithLifecycle()
    val navController = rememberNavController()

    LaunchedEffect(createdProjectId) {
        val targetId = createdProjectId
        if (targetId != null) {
            viewModel.consumeCreatedProjectNavigation()
            navController.navigate(PlayerStudioRoute(targetId)) {
                launchSingleTop = true
            }
        }
    }

    ZirnevisTheme(darkTheme = preferences.darkTheme) {
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination
        val isPlayerScreen = currentDestination?.hasRoute<PlayerStudioRoute>() == true
        val isHome = currentDestination?.hasRoute<HomeRoute>() != false && !isPlayerScreen
        val isSettings = currentDestination?.hasRoute<SettingsRoute>() == true

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!useRail && !isPlayerScreen) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            NavigationBarItem(
                                selected = isHome,
                                onClick = {
                                    navController.navigate(HomeRoute) {
                                        popUpTo(HomeRoute) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isHome) Icons.Filled.MovieFilter else Icons.Outlined.MovieFilter,
                                        contentDescription = stringResource(R.string.nav_studio),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_studio)) },
                                modifier = Modifier.testTag("nav_studio_tab"),
                            )
                            NavigationBarItem(
                                selected = isSettings,
                                onClick = {
                                    navController.navigate(SettingsRoute) {
                                        popUpTo(HomeRoute) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isSettings) Icons.Filled.Tune else Icons.Outlined.Tune,
                                        contentDescription = stringResource(R.string.nav_settings),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_settings)) },
                                modifier = Modifier.testTag("nav_settings_tab"),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail && !isPlayerScreen) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            NavigationRailItem(
                                selected = isHome,
                                onClick = {
                                    navController.navigate(HomeRoute) {
                                        popUpTo(HomeRoute) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isHome) Icons.Filled.MovieFilter else Icons.Outlined.MovieFilter,
                                        contentDescription = stringResource(R.string.nav_studio),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_studio)) },
                                modifier = Modifier.testTag("rail_studio_tab"),
                            )
                            NavigationRailItem(
                                selected = isSettings,
                                onClick = {
                                    navController.navigate(SettingsRoute) {
                                        popUpTo(HomeRoute) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isSettings) Icons.Filled.Tune else Icons.Outlined.Tune,
                                        contentDescription = stringResource(R.string.nav_settings),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_settings)) },
                                modifier = Modifier.testTag("rail_settings_tab"),
                            )
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                viewModel = viewModel,
                                onOpenProject = { projectId ->
                                    navController.navigate(PlayerStudioRoute(projectId)) {
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }
                        composable<PlayerStudioRoute> { entry ->
                            val route = entry.toRoute<PlayerStudioRoute>()
                            PlayerStudioScreen(
                                projectId = route.projectId,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable<SettingsRoute> {
                            SettingsScreen(viewModel = viewModel)
                        }
                    }
                }
            }
        }
    }
}

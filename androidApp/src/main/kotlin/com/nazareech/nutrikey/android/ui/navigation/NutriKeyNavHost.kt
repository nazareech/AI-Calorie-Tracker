package com.nazareech.nutrikey.android.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.addmeal.AddMealScreen
import com.nazareech.nutrikey.android.ui.dashboard.DashboardScreen
import com.nazareech.nutrikey.android.ui.onboarding.OnboardingScreen
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.presentation.launch.AppLaunchDestination
import com.nazareech.nutrikey.shared.presentation.launch.AppLaunchViewModel
import com.nazareech.nutrikey.shared.presentation.navigation.AddMealLaunchMode
import com.nazareech.nutrikey.shared.presentation.navigation.AppDeepLink

object NutriKeyRoutes {
    const val DASHBOARD = "dashboard"
    const val CHAT = "chat"
    const val PROGRESS = "progress"
    const val FRIENDS = "friends"
    const val SETTINGS = "settings"
    const val WEEKLY_REPORT = "weekly_report"
    const val ADD_MEAL_PATTERN = "add_meal?mode={mode}&date={date}"

    fun addMeal(mode: MealInputSource, date: String = ""): String =
        "add_meal?mode=${mode.name}&date=$date"
}

private enum class MainTab(
    val route: String,
    val labelResId: Int,
    val icon: ImageVector,
) {
    DASHBOARD(NutriKeyRoutes.DASHBOARD, R.string.tab_dashboard, Icons.Rounded.Home),
    CHAT(NutriKeyRoutes.CHAT, R.string.tab_assistant, Icons.Rounded.AutoAwesome),
    PROGRESS(NutriKeyRoutes.PROGRESS, R.string.tab_progress, Icons.AutoMirrored.Rounded.ShowChart),
    FRIENDS(NutriKeyRoutes.FRIENDS, R.string.tab_friends, Icons.Rounded.Group),
    SETTINGS(NutriKeyRoutes.SETTINGS, R.string.tab_settings, Icons.Rounded.Settings),
}

@Composable
fun NutriKeyAppRoot(
    appLaunchViewModel: AppLaunchViewModel,
) {
    val launchState by appLaunchViewModel.uiState.collectAsStateWithLifecycle()

    when (launchState.destination) {
        AppLaunchDestination.LOADING -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }

        AppLaunchDestination.ONBOARDING -> {
            OnboardingScreen()
        }

        AppLaunchDestination.MAIN -> {
            MainAppShell(
                pendingDeepLink = launchState.pendingDeepLink,
                onDeepLinkConsumed = appLaunchViewModel::consumePendingDeepLink,
            )
        }
    }
}

@Composable
private fun MainAppShell(
    pendingDeepLink: AppDeepLink?,
    onDeepLinkConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val mainTabRoutes = MainTab.entries.map { it.route }.toSet()
    val showBottomBar = currentDestination?.route in mainTabRoutes

    LaunchedEffect(pendingDeepLink) {
        val deepLink = pendingDeepLink ?: return@LaunchedEffect
        when (deepLink) {
            AppDeepLink.Dashboard -> {
                navController.navigate(NutriKeyRoutes.DASHBOARD) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                }
            }

            is AppDeepLink.AddMeal -> {
                navController.navigate(NutriKeyRoutes.addMeal(deepLink.mode.toMealInputSource())) {
                    launchSingleTop = true
                }
            }

            AppDeepLink.UpdateProgress -> {
                navController.navigate(NutriKeyRoutes.PROGRESS) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                }
            }

            AppDeepLink.WeeklyReportGenerate -> {
                navController.navigate(NutriKeyRoutes.WEEKLY_REPORT) {
                    launchSingleTop = true
                }
            }

            is AppDeepLink.FriendInvite -> {
                navController.navigate(NutriKeyRoutes.FRIENDS) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                }
            }
        }
        onDeepLinkConsumed()
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    MainTab.entries.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = stringResource(tab.labelResId),
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(tab.labelResId),
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = NutriKeyRoutes.DASHBOARD,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(NutriKeyRoutes.DASHBOARD) {
                DashboardScreen(
                    onOpenAddMeal = { mode, date ->
                        navController.navigate(NutriKeyRoutes.addMeal(mode, date))
                    },
                    onOpenWeeklyReport = {
                        navController.navigate(NutriKeyRoutes.WEEKLY_REPORT)
                    },
                )
            }

            composable(NutriKeyRoutes.CHAT) {
                Phase62bPlaceholderScreen(
                    title = stringResource(R.string.tab_assistant),
                    icon = Icons.Rounded.AutoAwesome,
                )
            }

            composable(NutriKeyRoutes.PROGRESS) {
                Phase62bPlaceholderScreen(
                    title = stringResource(R.string.tab_progress),
                    icon = Icons.AutoMirrored.Rounded.ShowChart,
                )
            }

            composable(NutriKeyRoutes.FRIENDS) {
                Phase62bPlaceholderScreen(
                    title = stringResource(R.string.tab_friends),
                    icon = Icons.Rounded.Group,
                )
            }

            composable(NutriKeyRoutes.SETTINGS) {
                Phase62bPlaceholderScreen(
                    title = stringResource(R.string.tab_settings),
                    icon = Icons.Rounded.Settings,
                )
            }

            composable(NutriKeyRoutes.WEEKLY_REPORT) {
                Phase62bPlaceholderScreen(
                    title = stringResource(R.string.weekly_report_title),
                    icon = Icons.AutoMirrored.Rounded.ShowChart,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(
                route = NutriKeyRoutes.ADD_MEAL_PATTERN,
                arguments = listOf(
                    navArgument("mode") {
                        type = NavType.StringType
                        defaultValue = AddMealLaunchMode.PHOTO.toMealInputSource().name
                    },
                    navArgument("date") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                val rawMode = entry.arguments?.getString("mode").orEmpty()
                val rawDate = entry.arguments?.getString("date").orEmpty()
                val initialMode = MealInputSource.fromStorage(rawMode)
                AddMealScreen(
                    initialMode = initialMode,
                    initialDate = rawDate.takeIf { it.isNotBlank() },
                    onNavigateBack = { navController.popBackStack() },
                    onOpenSettings = {
                        navController.navigate(NutriKeyRoutes.SETTINGS) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Phase62bPlaceholderScreen(
    title: String,
    icon: ImageVector,
    onNavigateBack: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            title = { Text(title) },
            navigationIcon = {
                if (onNavigateBack != null) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.placeholder_phase62b_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

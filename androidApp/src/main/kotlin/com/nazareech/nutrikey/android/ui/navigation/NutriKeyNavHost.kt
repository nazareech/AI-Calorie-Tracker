package com.nazareech.nutrikey.android.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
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
import com.nazareech.nutrikey.android.ui.chat.ChatScreen
import com.nazareech.nutrikey.android.ui.dashboard.DashboardScreen
import com.nazareech.nutrikey.android.ui.friends.FriendsScreen
import com.nazareech.nutrikey.android.ui.onboarding.OnboardingScreen
import com.nazareech.nutrikey.android.ui.progress.ProgressScreen
import com.nazareech.nutrikey.android.ui.settings.EditProfileScreen
import com.nazareech.nutrikey.android.ui.settings.SettingsScreen
import com.nazareech.nutrikey.android.ui.weekly.WeeklyReportScreen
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
    const val EDIT_PROFILE = "edit_profile"
    const val WEEKLY_REPORT_PATTERN = "weekly_report?weekStart={weekStart}"
    const val ADD_MEAL_PATTERN = "add_meal?mode={mode}&date={date}&editMealId={editMealId}"

    fun weeklyReport(weekStartDate: String? = null): String =
        "weekly_report?weekStart=${weekStartDate.orEmpty()}"

    fun addMeal(mode: MealInputSource, date: String = ""): String =
        "add_meal?mode=${mode.name}&date=$date&editMealId="

    fun editMeal(mealId: String): String =
        "add_meal?mode=${MealInputSource.MANUAL.name}&date=&editMealId=${Uri.encode(mealId)}"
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

    var pendingOpenLogWeight by rememberSaveable { mutableStateOf(false) }
    var pendingFriendInvite by remember { mutableStateOf<AppDeepLink.FriendInvite?>(null) }

    val navigateToTopLevelTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingDeepLink) {
        val deepLink = pendingDeepLink ?: return@LaunchedEffect
        when (deepLink) {
            AppDeepLink.Dashboard -> {
                navigateToTopLevelTab(NutriKeyRoutes.DASHBOARD)
            }

            is AppDeepLink.AddMeal -> {
                navController.navigate(NutriKeyRoutes.addMeal(deepLink.mode.toMealInputSource())) {
                    launchSingleTop = true
                }
            }

            AppDeepLink.UpdateProgress -> {
                pendingOpenLogWeight = true
                navigateToTopLevelTab(NutriKeyRoutes.PROGRESS)
            }

            AppDeepLink.WeeklyReportGenerate -> {
                navController.navigate(NutriKeyRoutes.weeklyReport()) {
                    launchSingleTop = true
                }
            }

            is AppDeepLink.FriendInvite -> {
                pendingFriendInvite = deepLink
                navigateToTopLevelTab(NutriKeyRoutes.FRIENDS)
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
                            onClick = { navigateToTopLevelTab(tab.route) },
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
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            composable(NutriKeyRoutes.DASHBOARD) {
                DashboardScreen(
                    onOpenAddMeal = { mode, date ->
                        navController.navigate(NutriKeyRoutes.addMeal(mode, date))
                    },
                    onEditMeal = { mealId ->
                        navController.navigate(NutriKeyRoutes.editMeal(mealId))
                    },
                    onOpenWeeklyReport = {
                        navController.navigate(NutriKeyRoutes.weeklyReport())
                    },
                )
            }

            composable(NutriKeyRoutes.CHAT) {
                ChatScreen(
                    onOpenSettings = { navigateToTopLevelTab(NutriKeyRoutes.SETTINGS) },
                )
            }

            composable(NutriKeyRoutes.PROGRESS) {
                ProgressScreen(
                    openLogWeightOnLaunch = pendingOpenLogWeight,
                    onOpenLogWeightHandled = { pendingOpenLogWeight = false },
                    onOpenWeeklyReport = { weekStart ->
                        navController.navigate(NutriKeyRoutes.weeklyReport(weekStart))
                    },
                    onOpenSettings = { navigateToTopLevelTab(NutriKeyRoutes.SETTINGS) },
                )
            }

            composable(NutriKeyRoutes.FRIENDS) {
                FriendsScreen(
                    pendingInvite = pendingFriendInvite,
                    onPendingInviteHandled = { pendingFriendInvite = null },
                )
            }

            composable(NutriKeyRoutes.SETTINGS) {
                SettingsScreen(
                    onOpenEditProfile = {
                        navController.navigate(NutriKeyRoutes.EDIT_PROFILE) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(NutriKeyRoutes.EDIT_PROFILE) {
                EditProfileScreen(
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(
                route = NutriKeyRoutes.WEEKLY_REPORT_PATTERN,
                arguments = listOf(
                    navArgument("weekStart") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                val rawWeekStart = entry.arguments?.getString("weekStart").orEmpty()
                WeeklyReportScreen(
                    initialWeekStartDate = rawWeekStart.takeIf { it.isNotBlank() },
                    onNavigateBack = { navController.popBackStack() },
                    onOpenSettings = { navigateToTopLevelTab(NutriKeyRoutes.SETTINGS) },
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
                    navArgument("editMealId") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                val rawMode = entry.arguments?.getString("mode").orEmpty()
                val rawDate = entry.arguments?.getString("date").orEmpty()
                val rawEditMealId = entry.arguments?.getString("editMealId").orEmpty()
                val initialMode = MealInputSource.fromStorage(rawMode)
                AddMealScreen(
                    initialMode = initialMode,
                    initialDate = rawDate.takeIf { it.isNotBlank() },
                    editMealId = rawEditMealId.takeIf { it.isNotBlank() },
                    onNavigateBack = { navController.popBackStack() },
                    onOpenSettings = { navigateToTopLevelTab(NutriKeyRoutes.SETTINGS) },
                )
            }
        }
    }
}

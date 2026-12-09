package com.example.smartdryingrack.core.navigation

import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import com.example.smartdryingrack.feature.alerts.NotificationsViewModel
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import com.example.smartdryingrack.feature.voice.VoiceButton
import com.example.smartdryingrack.feature.voice.VoiceFeedback
import com.example.smartdryingrack.feature.voice.VoiceViewModel
import com.example.smartdryingrack.feature.voice.rememberVoiceInput
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavBackStackEntry
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import com.example.smartdryingrack.core.designsystem.LocalDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.feature.settings.SettingsViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.AppColors
import com.example.smartdryingrack.core.designsystem.SmartDryingRackTheme
import com.example.smartdryingrack.feature.alerts.AlertsRoute
import com.example.smartdryingrack.feature.control.ControlRoute
import com.example.smartdryingrack.feature.lighting.HouseLightsRoute
import com.example.smartdryingrack.feature.history.HistoryRoute
import com.example.smartdryingrack.feature.home.HomeRoute
import com.example.smartdryingrack.feature.onboarding.DeviceSetupScreen
import com.example.smartdryingrack.feature.onboarding.OnboardingScreen
import com.example.smartdryingrack.feature.onboarding.WelcomeScreen
import com.example.smartdryingrack.feature.settings.AboutScreen
import com.example.smartdryingrack.feature.settings.AppearanceSettingsScreen
import com.example.smartdryingrack.feature.settings.AutomationSettingsScreen
import com.example.smartdryingrack.feature.settings.DeviceSettingsScreen
import com.example.smartdryingrack.feature.settings.NotificationSettingsScreen
import com.example.smartdryingrack.feature.settings.SettingsRoute

enum class Destination(val route: String, @StringRes val label: Int, @StringRes val title: Int, val icon: ImageVector) {
    HOME("home", R.string.nav_home, R.string.title_home, Icons.Outlined.Home),
    CONTROL("control", R.string.nav_control, R.string.title_control, Icons.Outlined.Tune),
    ALERTS("alerts", R.string.nav_alerts, R.string.title_alerts, Icons.Outlined.WarningAmber),
    HISTORY("history", R.string.nav_history, R.string.title_history, Icons.Outlined.BarChart)
}

/** Secondary screens that keep the app bars, with a back arrow. */
private val SECONDARY_WITH_BARS = mapOf("settings" to R.string.title_settings, "house_lights" to R.string.title_house_lights)
private val TAB_ROUTES = Destination.entries.map { it.route }
const val ONBOARDING_START = "welcome"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartDryingRackRoot(viewModel: SettingsViewModel = hiltViewModel(), startDestination: String? = null) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    // Chosen once: finishing onboarding later must not rebuild the graph under the user.
    val start = remember { startDestination ?: if (viewModel.isOnboardingCompleted()) Destination.HOME.route else ONBOARDING_START }
    val notifications: NotificationsViewModel = hiltViewModel()
    val events by notifications.events.collectAsStateWithLifecycle()
    val unreadAlerts = events.count { !it.read && it.type.isAlert }
    val status: ConnectionStatusViewModel = hiltViewModel()
    val badge by status.badge.collectAsStateWithLifecycle()
    val view = LocalView.current
    val animate = rememberAnimationsEnabled()
    val voice: VoiceViewModel = hiltViewModel()
    val snackbar = remember { SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val listen = rememberVoiceInput(voice) { problem -> scope.launch { snackbar.showSnackbar(problem) } }
    SideEffect {
        val activity = view.context as? android.app.Activity
        activity?.let {
            WindowCompat.getInsetsController(it.window, view).apply {
                isAppearanceLightStatusBars = !settings.darkTheme
                isAppearanceLightNavigationBars = !settings.darkTheme
            }
        }
    }
    SmartDryingRackTheme(darkTheme = settings.darkTheme) {
        val nav = rememberNavController()
        val backStack by nav.currentBackStackEntryAsState()
        val current = backStack?.destination?.route

        BackHandler(enabled = current in TAB_ROUTES && current != Destination.HOME.route) {
            nav.navigateToTab(Destination.HOME)
        }

        val finishOnboarding = {
            viewModel.completeOnboarding()
            // Clear the whole onboarding history, so Back from Home leaves the app.
            nav.navigate(Destination.HOME.route) { popUpTo(nav.graph.id) { inclusive = true }; launchSingleTop = true }
        }
        val showBars = current in TAB_ROUTES || current in SECONDARY_WITH_BARS
        val title = Destination.entries.firstOrNull { it.route == current }?.title ?: SECONDARY_WITH_BARS[current] ?: R.string.title_home

        VoiceFeedback(voice, snackbar, onSpeakAgain = listen)
        Scaffold(
            containerColor = AppColors.Background,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                if (showBars) {
                    TopAppBar(
                        title = { Text(stringResource(title), color = AppColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.Background),
                        navigationIcon = {
                            if (current in SECONDARY_WITH_BARS) IconButton(onClick = { nav.returnToPreviousScreen() }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back), tint = AppColors.TextPrimary)
                            }
                        },
                        actions = {
                            ConnectionChip(badge) { nav.navigate("device_settings") { launchSingleTop = true } }
                            VoiceButton(listen)
                            IconButton(onClick = { nav.navigateToTab(Destination.ALERTS) }) {
                                BadgedBox(badge = { if (unreadAlerts > 0) Badge { Text(if (unreadAlerts > 99) "99+" else unreadAlerts.toString()) } }) {
                                    Icon(Icons.Outlined.Notifications, contentDescription = stringResource(R.string.notifications), tint = AppColors.Primary)
                                }
                            }
                            IconButton(onClick = { nav.navigate("settings") { launchSingleTop = true } }) {
                                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings),
                                    tint = if (current == "settings") AppColors.Primary else AppColors.TextPrimary)
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (showBars) {
                    NeonNavigation(current, unreadAlerts) { destination ->
                        nav.navigateToTab(destination)
                    }
                }
            }
        ) { padding ->
            val tokenRejected by status.tokenRejected.collectAsStateWithLifecycle()
            androidx.compose.foundation.layout.Column(Modifier.padding(padding)) {
            if (showBars && tokenRejected) {
                AccessTokenBanner(
                    onPair = { nav.navigate("device_settings") { launchSingleTop = true } },
                    onSaveToken = status::saveToken
                )
            }
            NavHost(nav, startDestination = start, modifier = Modifier.weight(1f),
                enterTransition = { if (animate) enterFor(this) else EnterTransition.None },
                exitTransition = { if (animate) exitFor(this) else ExitTransition.None },
                popEnterTransition = { if (animate) enterFor(this, pop = true) else EnterTransition.None },
                popExitTransition = { if (animate) exitFor(this, pop = true) else ExitTransition.None }) {
                composable(ONBOARDING_START) {
                    WelcomeScreen(
                        onGetStarted = { nav.navigate("onboarding") },
                        onHaveDevice = { nav.navigate("device_setup") }
                    )
                }
                composable("onboarding") {
                    OnboardingScreen(onFinish = finishOnboarding, onConnect = { nav.navigate("device_setup") })
                }
                composable("device_setup") {
                    DeviceSetupScreen(onFinishSetup = finishOnboarding, onBack = { nav.returnToPreviousScreen() })
                }
                composable(Destination.HOME.route) { HomeRoute(onConnect = { nav.navigate("device_settings") }, onControl = { nav.navigateToTab(Destination.CONTROL) }, onHouseLights = { nav.navigate("house_lights") { launchSingleTop = true } }) }
                composable(Destination.CONTROL.route) { ControlRoute(onHouseLights = { nav.navigate("house_lights") { launchSingleTop = true } }, onConnectionSettings = { nav.navigate("device_settings") { launchSingleTop = true } }) }
                composable(Destination.ALERTS.route) { AlertsRoute() }
                composable("house_lights") { HouseLightsRoute(onConnectionSettings = { nav.navigate("device_settings") { launchSingleTop = true } }) }
                composable(Destination.HISTORY.route) { HistoryRoute() }
                composable("settings") {
                    SettingsRoute(
                        onNavigateDevice = { nav.navigate("device_settings") },
                        onNavigateAutomation = { nav.navigate("automation_settings") },
                        onNavigateNotifications = { nav.navigate("notification_settings") },
                        onNavigateAppearance = { nav.navigate("appearance_settings") },
                        onNavigateAbout = { nav.navigate("about") }
                    )
                }
                composable("device_settings") { DeviceSettingsScreen(onBack = { nav.popBackStack() }) }
                composable("automation_settings") { AutomationSettingsScreen(onBack = { nav.popBackStack() }) }
                composable("notification_settings") { NotificationSettingsScreen(onBack = { nav.popBackStack() }) }
                composable("appearance_settings") { AppearanceSettingsScreen(onBack = { nav.popBackStack() }) }
                composable("about") { AboutScreen(onBack = { nav.popBackStack() }) }
            }
            }
        }
    }
}

/** False when the user turned animations off in Android's developer or accessibility settings. */
@Composable
private fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
}

private const val NAV_MS = 240
private fun isTabSwitch(scope: AnimatedContentTransitionScope<NavBackStackEntry>) =
    scope.initialState.destination.route in TAB_ROUTES && scope.targetState.destination.route in TAB_ROUTES

/** Fade-through between tabs; a short horizontal shared-axis move for pushed screens. */
private fun enterFor(scope: AnimatedContentTransitionScope<NavBackStackEntry>, pop: Boolean = false): EnterTransition =
    if (isTabSwitch(scope)) fadeIn(tween(NAV_MS))
    else fadeIn(tween(NAV_MS)) + slideInHorizontally(tween(NAV_MS)) { width -> (if (pop) -width else width) / 10 }

private fun exitFor(scope: AnimatedContentTransitionScope<NavBackStackEntry>, pop: Boolean = false): ExitTransition =
    if (isTabSwitch(scope)) fadeOut(tween(NAV_MS / 2))
    else fadeOut(tween(NAV_MS / 2)) + slideOutHorizontally(tween(NAV_MS)) { width -> (if (pop) width else -width) / 10 }

/** Always-visible link status; opens device settings. Shown with an icon and text, never colour alone. */
@Composable
private fun ConnectionChip(badge: ConnectionBadge, onClick: () -> Unit) {
    val (label, icon, color) = when (badge) {
        ConnectionBadge.WIFI -> Triple(R.string.connection_wifi, Icons.Outlined.Wifi, AppColors.Success)
        ConnectionBadge.BLUETOOTH -> Triple(R.string.connection_bluetooth, Icons.Outlined.BluetoothConnected, AppColors.Success)
        ConnectionBadge.REMOTE -> Triple(R.string.connection_remote, Icons.Outlined.Cloud, AppColors.Success)
        ConnectionBadge.CONNECTING -> Triple(R.string.connection_connecting, Icons.Outlined.Sync, AppColors.Primary)
        ConnectionBadge.OFFLINE -> Triple(R.string.connection_offline, Icons.Outlined.CloudOff, AppColors.Warning)
    }
    val text = stringResource(label)
    val description = stringResource(R.string.connection_chip_description, text)
    AssistChip(onClick = onClick, label = { Text(text, style = androidx.compose.material3.MaterialTheme.typography.labelMedium) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
        colors = AssistChipDefaults.assistChipColors(labelColor = AppColors.TextPrimary),
        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = color.copy(alpha = .5f)),
        modifier = Modifier.padding(end = 4.dp).semantics(mergeDescendants = true) { contentDescription = description })
}

/** Keep Home as the root, and preserve each other tab's own state without restoring it as Home. */
private fun NavHostController.navigateToTab(destination: Destination) {
    // Auxiliary pages belong to the current visit, not the tab's saved state.
    while (currentDestination?.route !in Destination.entries.map { it.route } && previousBackStackEntry != null) {
        if (!popBackStack()) break
    }
    if (currentDestination?.route == destination.route) return
    navigate(destination.route) {
        popUpTo(Destination.HOME.route) { saveState = true }
        launchSingleTop = true
        restoreState = destination != Destination.HOME
    }
}

private fun NavHostController.returnToPreviousScreen() {
    if (!popBackStack()) navigateToTab(Destination.HOME)
}

@Composable
private fun NeonNavigation(current: String?, unreadAlerts: Int, onNavigate: (Destination) -> Unit) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val cyan = AppColors.Primary
    Row(Modifier.fillMaxWidth().shadow(14.dp, shape, clip = false,
        ambientColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = .45f),
        spotColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = .6f))
        .clip(shape).background(Brush.verticalGradient(listOf(AppColors.Card, AppColors.Background)))
        .border(1.dp, cyan.copy(alpha = .24f), shape).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)) {
        Destination.entries.forEach { destination ->
            val selected = current == destination.route
            val tint = if (selected) cyan else AppColors.TextSecondary
            val destinationLabel = stringResource(destination.label)
            Column(Modifier.weight(1f).heightIn(min = 56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) cyan.copy(alpha = .09f) else androidx.compose.ui.graphics.Color.Transparent)
                .selectable(selected, role = Role.Tab, onClick = { onNavigate(destination) })
                .semantics(mergeDescendants = true) {
                    contentDescription = destinationLabel
                }
                .padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BadgedBox(badge = { if (destination == Destination.ALERTS && unreadAlerts > 0) Badge() }) {
                    Icon(destination.icon, contentDescription = null, tint = tint, modifier = Modifier.size(25.dp)
                        .shadow(if (selected && LocalDarkTheme.current) 6.dp else 0.dp, RoundedCornerShape(12.dp),
                            ambientColor = cyan.copy(alpha = .4f), spotColor = cyan.copy(alpha = .4f)))
                }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(destination.label), style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = tint, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

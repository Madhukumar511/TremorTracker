package com.vvce.tremortracker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vvce.tremortracker.data.auth.AuthState
import com.vvce.tremortracker.service.TremorBackgroundMonitorService
import com.vvce.tremortracker.ui.components.SessionDetailSheet
import com.vvce.tremortracker.ui.components.SettingsSheet
import com.vvce.tremortracker.ui.navigation.Screen
import com.vvce.tremortracker.ui.screens.AuthScreen
import com.vvce.tremortracker.ui.screens.DashboardScreen
import com.vvce.tremortracker.ui.screens.GuidedTestScreen
import com.vvce.tremortracker.ui.screens.HistoryScreen
import com.vvce.tremortracker.ui.screens.ProgressScreen
import com.vvce.tremortracker.ui.screens.TremorChatScreen
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate950
import com.vvce.tremortracker.ui.theme.TremorTheme
import com.vvce.tremortracker.ui.theme.TremorTrackerTheme
import com.vvce.tremortracker.ui.viewmodel.AuthViewModel
import com.vvce.tremortracker.ui.viewmodel.MainViewModel
import com.vvce.tremortracker.ui.viewmodel.TremorChatViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Main Activity host for Jetpack Compose UI.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val authViewModel: AuthViewModel by viewModels()
    private val chatViewModel: TremorChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            val app = application as TremorTrackerApp
            val isDarkMode by app.themePreferences.isDarkMode.collectAsState()

            LaunchedEffect(isDarkMode) {
                val style = if (isDarkMode) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = style,
                    navigationBarStyle = style
                )
            }

            TremorTrackerTheme(darkTheme = isDarkMode) {
                val colors = TremorTheme.colors
                val authState by authViewModel.authState.collectAsState()
                var sawUnauthenticated by remember { mutableStateOf(false) }
                var showWelcome by remember { mutableStateOf(false) }

                LaunchedEffect(authState) {
                    when (val current = authState) {
                        AuthState.Unauthenticated -> {
                            sawUnauthenticated = true
                            showWelcome = false
                            TremorBackgroundMonitorService.stop(this@MainActivity)
                            TremorBackgroundMonitorService.cancelUserAlerts(this@MainActivity)
                            app.backgroundMonitorPreferences.unbindUser()
                            app.themePreferences.unbindUser()
                            viewModel.onUserSignedOut()
                            chatViewModel.clearChat()
                        }
                        is AuthState.Authenticated -> {
                            val userLabel = current.displayName ?: current.email
                            app.aiPrivacyPreferences.bindUser(current.userId)
                            app.themePreferences.bindUser(current.userId)
                            app.backgroundMonitorPreferences.bindUser(current.userId, userLabel)
                            if (app.backgroundMonitorPreferences.isEnabled.value) {
                                if (hasRequiredBgMonitorPermissions(this@MainActivity)) {
                                    TremorBackgroundMonitorService.start(
                                        context = this@MainActivity,
                                        userId = current.userId,
                                        userLabel = userLabel
                                    )
                                } else {
                                    app.backgroundMonitorPreferences.setEnabled(false)
                                }
                            }
                            viewModel.syncWithCloudForUser(current.userId)
                            if (sawUnauthenticated) {
                                showWelcome = true
                                delay(1650L)
                                showWelcome = false
                                sawUnauthenticated = false
                            }
                        }
                        AuthState.Loading -> Unit
                    }
                }

                when (val state = authState) {
                    AuthState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colors.background),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.brandBlue)
                        }
                    }
                    AuthState.Unauthenticated -> {
                        AuthScreen(authViewModel = authViewModel)
                    }
                    is AuthState.Authenticated -> {
                        MainAppScreen(
                            viewModel = viewModel,
                            chatViewModel = chatViewModel,
                            userId = state.userId,
                            userEmail = state.email,
                            userDisplayName = state.displayName,
                            onSignOut = {
                                TremorBackgroundMonitorService.stop(this@MainActivity)
                                TremorBackgroundMonitorService.cancelUserAlerts(this@MainActivity)
                                app.backgroundMonitorPreferences.unbindUser()
                                viewModel.signOutAndClearLocal {
                                    authViewModel.signOut()
                                }
                            }
                        )

                        AnimatedVisibility(
                            visible = showWelcome,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(260))
                        ) {
                            WelcomeCelebrationScreen(
                                displayName = state.displayName,
                                email = state.email
                            )
                        }

                        if (!showWelcome) {
                            FirstLoginAiConsentHost(app = app)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstLoginAiConsentHost(app: TremorTrackerApp) {
    val colors = TremorTheme.colors
    val hasAnsweredConsent by app.aiPrivacyPreferences.hasAnsweredConsent.collectAsState()
    if (!hasAnsweredConsent) {
        AlertDialog(
            onDismissRequest = { app.aiPrivacyPreferences.setShareHistory(false) },
            containerColor = colors.surface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = SignalEmerald,
                    modifier = Modifier.size(30.dp)
                )
            },
            title = {
                Text(
                    text = "Share History with Tracker AI?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Allow Tracker AI to read your saved tremor assessments so it can explain your results and trends.\n\nYou can change this anytime in Settings or Diagnostics.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { app.aiPrivacyPreferences.setShareHistory(true) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalEmerald,
                        contentColor = Slate950
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Allow", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { app.aiPrivacyPreferences.setShareHistory(false) }
                ) {
                    Text("Keep Private", color = colors.textMuted)
                }
            }
        )
    }
}

@Composable
private fun WelcomeCelebrationScreen(
    displayName: String?,
    email: String?
) {
    val iconScale = remember { Animatable(0.3f) }
    val ringScale = remember { Animatable(0.6f) }
    val contentAlpha = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            iconScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch {
            ringScale.animateTo(
                targetValue = 1.35f,
                animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing)
            )
        }
        launch {
            delay(180L)
            contentAlpha.animateTo(1f, animationSpec = tween(450))
        }
        launch {
            progress.animateTo(1f, animationSpec = tween(1700, easing = FastOutSlowInEasing))
        }
    }

    val colors = TremorTheme.colors
    val greetingName = displayName?.trim()?.takeIf { it.isNotEmpty() }
        ?: email?.substringBefore("@")?.replaceFirstChar { it.uppercase() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(130.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .scale(ringScale.value)
                        .alpha((1.4f - ringScale.value).coerceIn(0f, 0.5f))
                        .clip(CircleShape)
                        .border(2.dp, SignalEmerald, CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .scale(iconScale.value)
                        .clip(CircleShape)
                        .background(SignalEmerald.copy(alpha = 0.16f))
                        .border(2.dp, SignalEmerald.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(46.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.alpha(contentAlpha.value)
            ) {
                Text(
                    text = "SIGNED IN",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.brandBlue,
                    letterSpacing = 2.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (greetingName != null) "Welcome, $greetingName!" else "Welcome to TremorTracker!",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Preparing your motor monitor & cloud history...",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(22.dp))
                LinearProgressIndicator(
                    progress = { progress.value },
                    color = SignalEmerald,
                    trackColor = colors.border,
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
        }
    }
}

@Composable
fun MainAppScreen(
    viewModel: MainViewModel,
    chatViewModel: TremorChatViewModel,
    userId: String = "",
    userEmail: String? = null,
    userDisplayName: String? = null,
    onSignOut: () -> Unit = {}
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val statusMessage by viewModel.statusMessage.collectAsState()
    val selectedSessionDetail by viewModel.selectedSessionDetail.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppForeground by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isAppForeground = true
                Lifecycle.Event.ON_STOP -> isAppForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(userId) {
        viewModel.syncWithCloudForUser(userId)
    }

    LaunchedEffect(isAppForeground, currentRoute) {
        viewModel.updateSensorPolicy(isAppForeground, currentRoute)
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val navigationItems = listOf(
        Screen.Dashboard,
        Screen.GuidedTest,
        Screen.TremorAi,
        Screen.History,
        Screen.Progress
    )

    val colors = TremorTheme.colors
    val app = context.applicationContext as TremorTrackerApp
    var showSettingsSheet by remember { mutableStateOf(false) }
    val userLabel = userDisplayName ?: userEmail

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val grantedAll = hasRequiredBgMonitorPermissions(context)
        if (grantedAll && userId.isNotBlank()) {
            app.backgroundMonitorPreferences.setEnabled(true)
            val started = TremorBackgroundMonitorService.start(context, userId, userLabel)
            if (!started) {
                app.backgroundMonitorPreferences.setEnabled(false)
                scope.launch {
                    snackbarHostState.showSnackbar("Unable to start background monitor right now.")
                }
            }
        } else {
            app.backgroundMonitorPreferences.setEnabled(false)
            scope.launch {
                snackbarHostState.showSnackbar(
                    "Allow Activity & Notification permissions to enable background tremor alerts."
                )
            }
        }
    }

    val toggleBackgroundMonitor: (Boolean) -> Unit = { enable ->
        if (!enable) {
            app.backgroundMonitorPreferences.setEnabled(false)
            TremorBackgroundMonitorService.stop(context)
        } else {
            val missing = missingBgMonitorPermissions(context)
            if (missing.isEmpty() && userId.isNotBlank()) {
                app.backgroundMonitorPreferences.setEnabled(true)
                val started = TremorBackgroundMonitorService.start(context, userId, userLabel)
                if (!started) {
                    app.backgroundMonitorPreferences.setEnabled(false)
                    scope.launch {
                        snackbarHostState.showSnackbar("Unable to start background monitor right now.")
                    }
                }
            } else {
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    val density = LocalDensity.current
    val isKeyboardOpen = WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)
    val showBottomBar = !(currentRoute == Screen.TremorAi.route && isKeyboardOpen)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.textPrimary,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(color = colors.border, thickness = 1.dp)
                    NavigationBar(
                        containerColor = colors.navBar,
                        tonalElevation = 0.dp
                    ) {
                        navigationItems.forEach { screen ->
                            val isSelected = currentRoute == screen.route
                            val isSpecialCenter = screen == Screen.TremorAi
                            val iconScale by animateFloatAsState(
                                targetValue = if (isSelected) 1.08f else 1f,
                                animationSpec = tween(durationMillis = 120),
                                label = "nav_icon_scale_${screen.route}"
                            )
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = {
                                    if (currentRoute != screen.route) {
                                        navController.navigate(screen.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    if (isSpecialCenter) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .graphicsLayer {
                                                    scaleX = iconScale
                                                    scaleY = iconScale
                                                }
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) SignalEmerald else SignalEmerald.copy(alpha = 0.18f)
                                                )
                                                .border(
                                                    width = 1.5.dp,
                                                    color = SignalEmerald,
                                                    shape = CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = screen.icon,
                                                contentDescription = screen.title,
                                                tint = if (isSelected) ComposeColor.White else SignalEmerald,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = screen.icon,
                                            contentDescription = screen.title,
                                            modifier = Modifier.graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            }
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = screen.title,
                                        fontSize = 10.sp,
                                        fontWeight = if (isSelected || isSpecialCenter) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = if (isSpecialCenter) ComposeColor.White else colors.brandBlue,
                                    selectedTextColor = if (isSpecialCenter) SignalEmerald else colors.brandBlue,
                                    indicatorColor = if (isSpecialCenter) {
                                        ComposeColor.Transparent
                                    } else {
                                        colors.brandBlue.copy(alpha = 0.14f)
                                    },
                                    unselectedIconColor = colors.textMuted,
                                    unselectedTextColor = if (isSpecialCenter) SignalEmerald else colors.textMuted
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Dashboard.route,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            enterTransition = { fadeIn(animationSpec = tween(75)) },
            exitTransition = { fadeOut(animationSpec = tween(50)) }
        ) {
            composable(Screen.Dashboard.route) {
                DashboardScreen(
                    viewModel = viewModel,
                    onNavigateToTest = {
                        navController.navigate(Screen.GuidedTest.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenSettings = { showSettingsSheet = true }
                )
            }
            composable(Screen.GuidedTest.route) {
                GuidedTestScreen(viewModel = viewModel)
            }
            composable(Screen.TremorAi.route) {
                TremorChatScreen(chatViewModel = chatViewModel)
            }
            composable(Screen.History.route) {
                HistoryScreen(viewModel = viewModel)
            }
            composable(Screen.Progress.route) {
                ProgressScreen(
                    viewModel = viewModel,
                    userEmail = userEmail,
                    onToggleBackgroundMonitor = toggleBackgroundMonitor,
                    onSignOut = onSignOut
                )
            }
        }
    }

    if (showSettingsSheet) {
        val isDarkMode by app.themePreferences.isDarkMode.collectAsState()
        val shareAiHistory by app.aiPrivacyPreferences.shareHistoryEnabled.collectAsState()
        val bgMonitorEnabled by app.backgroundMonitorPreferences.isEnabled.collectAsState()
        val bgMonitorStatus by app.backgroundMonitorPreferences.statusText.collectAsState()
        SettingsSheet(
            isDarkMode = isDarkMode,
            onSelectDarkMode = { app.themePreferences.setDarkMode(it) },
            shareAiHistory = shareAiHistory,
            onToggleShareAiHistory = { app.aiPrivacyPreferences.setShareHistory(it) },
            backgroundMonitorEnabled = bgMonitorEnabled,
            backgroundMonitorStatus = bgMonitorStatus,
            onToggleBackgroundMonitor = toggleBackgroundMonitor,
            onDismiss = { showSettingsSheet = false }
        )
    }

    selectedSessionDetail?.let { detail ->
        SessionDetailSheet(
            detail = detail,
            onDismiss = { viewModel.closeSessionDetail() },
            onExportCsv = {
                scope.launch {
                    val shareIntent = viewModel.createExportShareIntent(detail)
                    if (shareIntent != null) {
                        context.startActivity(
                            Intent.createChooser(shareIntent, "Export Raw IMU CSV")
                        )
                    }
                }
            }
        )
    }
}

private fun missingBgMonitorPermissions(context: Context): List<String> {
    val missing = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION)
        != PackageManager.PERMISSION_GRANTED
    ) {
        missing.add(Manifest.permission.ACTIVITY_RECOGNITION)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED
    ) {
        missing.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return missing
}

private fun hasRequiredBgMonitorPermissions(context: Context): Boolean =
    missingBgMonitorPermissions(context).isEmpty()

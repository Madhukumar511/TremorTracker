package com.vvce.tremortracker

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
import com.vvce.tremortracker.ui.components.SessionDetailSheet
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
import com.vvce.tremortracker.ui.theme.Slate200
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate50
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate850
import com.vvce.tremortracker.ui.theme.Slate900
import com.vvce.tremortracker.ui.theme.Slate950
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
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            TremorTrackerTheme {
                val app = application as TremorTrackerApp
                val authState by authViewModel.authState.collectAsState()
                var sawUnauthenticated by remember { mutableStateOf(false) }
                var showWelcome by remember { mutableStateOf(false) }

                LaunchedEffect(authState) {
                    when (val current = authState) {
                        AuthState.Unauthenticated -> {
                            sawUnauthenticated = true
                            showWelcome = false
                        }
                        is AuthState.Authenticated -> {
                            app.aiPrivacyPreferences.bindUser(current.userId)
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
                                .background(Slate950),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = ClinicalTealLight)
                        }
                    }
                    AuthState.Unauthenticated -> {
                        AuthScreen(authViewModel = authViewModel)
                    }
                    is AuthState.Authenticated -> {
                        MainAppScreen(
                            viewModel = viewModel,
                            chatViewModel = chatViewModel,
                            userEmail = state.email,
                            onSignOut = { authViewModel.signOut() }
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
    val hasAnsweredConsent by app.aiPrivacyPreferences.hasAnsweredConsent.collectAsState()
    if (!hasAnsweredConsent) {
        AlertDialog(
            onDismissRequest = { app.aiPrivacyPreferences.setShareHistory(false) },
            containerColor = Slate900,
            titleContentColor = Slate50,
            textContentColor = Slate200,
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
                    text = "Allow Tracker AI to read your saved tremor assessments so it can explain your results and trends.\n\nYou can change this anytime at the bottom of Diagnostics.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate200,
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
                    Text("Keep Private", color = Slate400)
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

    val greetingName = displayName?.trim()?.takeIf { it.isNotEmpty() }
        ?: email?.substringBefore("@")?.replaceFirstChar { it.uppercase() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Slate950)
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
                    color = ElectricCyan,
                    letterSpacing = 2.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (greetingName != null) "Welcome, $greetingName!" else "Welcome to TremorTracker!",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Slate50,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Preparing your motor monitor & cloud history...",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate400,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(22.dp))
                LinearProgressIndicator(
                    progress = { progress.value },
                    color = SignalEmerald,
                    trackColor = Slate800,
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
    userEmail: String? = null,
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

    LaunchedEffect(Unit) {
        viewModel.restoreCloudSessionsIfEmpty()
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

    val density = LocalDensity.current
    val isKeyboardOpen = WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)
    val showBottomBar = !(currentRoute == Screen.TremorAi.route && isKeyboardOpen)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Slate850,
                    contentColor = Slate200,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(color = Slate800, thickness = 1.dp)
                    NavigationBar(
                        containerColor = Slate900,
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
                                                .size(34.dp)
                                                .graphicsLayer {
                                                    scaleX = iconScale
                                                    scaleY = iconScale
                                                }
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) SignalEmerald else SignalEmerald.copy(alpha = 0.20f)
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
                                                tint = if (isSelected) Slate950 else SignalEmerald,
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
                                    selectedIconColor = if (isSpecialCenter) Slate950 else ClinicalTealLight,
                                    selectedTextColor = if (isSpecialCenter) SignalEmerald else ClinicalTealLight,
                                    indicatorColor = if (isSpecialCenter) {
                                        androidx.compose.ui.graphics.Color.Transparent
                                    } else {
                                        ClinicalTeal.copy(alpha = 0.16f)
                                    },
                                    unselectedIconColor = Slate400,
                                    unselectedTextColor = if (isSpecialCenter) SignalEmerald else Slate400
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
            enterTransition = { fadeIn(animationSpec = tween(120)) },
            exitTransition = { fadeOut(animationSpec = tween(90)) }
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
                    }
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
                    onSignOut = onSignOut
                )
            }
        }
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

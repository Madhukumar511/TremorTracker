package com.vvce.tremortracker.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalAmber
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.SignalRed
import com.vvce.tremortracker.ui.theme.Slate200
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate50
import com.vvce.tremortracker.ui.theme.Slate700
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate850
import com.vvce.tremortracker.ui.theme.Slate900
import com.vvce.tremortracker.ui.theme.Slate950
import com.vvce.tremortracker.ui.viewmodel.AuthViewModel
import kotlin.math.PI
import kotlin.math.sin

private enum class AuthMode {
    SIGN_IN,
    SIGN_UP
}

@Composable
fun AuthScreen(
    authViewModel: AuthViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by authViewModel.uiState.collectAsState()
    val focusManager = LocalFocusManager.current

    var mode by rememberSaveable { mutableStateOf(AuthMode.SIGN_IN) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var localValidationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uiState.shouldSwitchToSignUp) {
        if (uiState.shouldSwitchToSignUp) {
            mode = AuthMode.SIGN_UP
            confirmPassword = ""
            localValidationError = null
            authViewModel.consumeSwitchToSignUp()
        }
    }

    val displayedError = localValidationError ?: uiState.errorMessage

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Slate950)
            .systemBarsPadding()
            .imePadding()
    ) {
        // Subtle clinical radial glow behind header
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ClinicalTeal.copy(alpha = 0.16f),
                        ElectricCyan.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.16f),
                    radius = size.width * 0.72f
                ),
                center = Offset(size.width * 0.5f, size.height * 0.16f),
                radius = size.width * 0.72f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Brand Emblem
            Box(
                modifier = Modifier.size(80.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(ClinicalTeal.copy(alpha = 0.10f))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.25f), CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    ClinicalTeal.copy(alpha = 0.30f),
                                    ElectricCyan.copy(alpha = 0.18f)
                                )
                            )
                        )
                        .border(1.5.dp, ClinicalTealLight.copy(alpha = 0.75f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MonitorHeart,
                        contentDescription = null,
                        tint = ClinicalTealLight,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "TREMORTRACKER",
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan,
                letterSpacing = 2.2.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(4.dp))

            AnimatedContent(
                targetState = mode,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "auth_title"
            ) { currentMode ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (currentMode == AuthMode.SIGN_IN) "Welcome Back" else "Create Your Account",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate50,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (currentMode == AuthMode.SIGN_IN) {
                            "Sign in to sync your assessments & Tracker AI"
                        } else {
                            "Set up your private tremor tracking profile"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate400,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Static clinical wave accent strip (zero continuous frame redraws)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .height(22.dp)
            ) {
                val path = Path()
                val midY = size.height / 2f
                val steps = 56
                for (i in 0..steps) {
                    val t = i.toFloat() / steps.toFloat()
                    val x = t * size.width
                    val envelope = sin(t * PI).toFloat()
                    val y = midY + sin(t * 6.0 * PI).toFloat() * (size.height * 0.36f) * envelope
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, ClinicalTealLight, ElectricCyan, Color.Transparent)
                    ),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (!authViewModel.isSupabaseConfigured) {
                StatusBanner(
                    message = "Supabase keys are not set yet. Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties.",
                    accent = SignalAmber
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Main Auth Card with subtle top accent border
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Slate900, Slate900.copy(alpha = 0.96f))
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(ElectricCyan.copy(alpha = 0.32f), Slate800)
                        ),
                        shape = RoundedCornerShape(22.dp)
                    )
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AuthModeToggle(
                    selected = mode,
                    onSelect = { nextMode ->
                        mode = nextMode
                        localValidationError = null
                        authViewModel.clearMessages()
                    }
                )

                AnimatedVisibility(visible = mode == AuthMode.SIGN_UP) {
                    AuthTextField(
                        value = fullName,
                        onValueChange = {
                            fullName = it
                            localValidationError = null
                        },
                        label = "Full Name (optional)",
                        leadingIcon = Icons.Rounded.Person,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next
                        )
                    )
                }

                AuthTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        localValidationError = null
                    },
                    label = "Email Address",
                    leadingIcon = Icons.Rounded.Email,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    )
                )

                AuthTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        localValidationError = null
                    },
                    label = "Password",
                    leadingIcon = Icons.Rounded.Lock,
                    isPassword = true,
                    passwordVisible = passwordVisible,
                    onTogglePasswordVisibility = { passwordVisible = !passwordVisible },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (mode == AuthMode.SIGN_IN) ImeAction.Done else ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus()
                            if (mode == AuthMode.SIGN_IN && !uiState.isLoading) {
                                authViewModel.signInWithEmail(email, password)
                            }
                        }
                    )
                )

                AnimatedVisibility(visible = mode == AuthMode.SIGN_UP) {
                    AuthTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            localValidationError = null
                        },
                        label = "Confirm Password",
                        leadingIcon = Icons.Rounded.Lock,
                        isPassword = true,
                        passwordVisible = passwordVisible,
                        onTogglePasswordVisibility = { passwordVisible = !passwordVisible },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { focusManager.clearFocus() }
                        )
                    )
                }

                AnimatedVisibility(visible = displayedError != null) {
                    displayedError?.let {
                        StatusBanner(message = it, accent = SignalRed)
                    }
                }

                AnimatedVisibility(visible = uiState.infoMessage != null) {
                    uiState.infoMessage?.let {
                        StatusBanner(message = it, accent = SignalEmerald)
                    }
                }

                Button(
                    onClick = {
                        focusManager.clearFocus()
                        localValidationError = null
                        if (mode == AuthMode.SIGN_IN) {
                            authViewModel.signInWithEmail(email, password)
                        } else {
                            if (password != confirmPassword) {
                                localValidationError = "Passwords do not match."
                            } else {
                                authViewModel.signUpWithEmail(email, password, fullName)
                            }
                        }
                    },
                    enabled = !uiState.isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClinicalTealLight,
                        contentColor = Slate950,
                        disabledContainerColor = Slate700,
                        disabledContentColor = Slate400
                    )
                ) {
                    if (uiState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Slate950
                        )
                    } else {
                        Text(
                            text = if (mode == AuthMode.SIGN_IN) "Sign In" else "Create Account",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = ClinicalTealLight.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Protected by Row-Level Security • Private clinical storage",
                    fontSize = 11.sp,
                    color = Slate400
                )
            }
        }
    }
}

@Composable
private fun AuthModeToggle(
    selected: AuthMode,
    onSelect: (AuthMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Slate950)
            .border(1.dp, Slate800, RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AuthMode.entries.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) Slate850 else Color.Transparent
                    )
                    .then(
                        if (isSelected) {
                            Modifier.border(1.dp, ClinicalTeal.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onSelect(option) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (option == AuthMode.SIGN_IN) "Sign In" else "Sign Up",
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) ClinicalTealLight else Slate400
                )
            }
        }
    }
}

@Composable
private fun AuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    isPassword: Boolean = false,
    passwordVisible: Boolean = false,
    onTogglePasswordVisibility: (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        leadingIcon = {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = Slate400,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = if (isPassword && onTogglePasswordVisibility != null) {
            {
                IconButton(onClick = onTogglePasswordVisibility) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                        tint = Slate400
                    )
                }
            }
        } else {
            null
        },
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ClinicalTealLight,
            unfocusedBorderColor = Slate700,
            focusedLabelColor = ClinicalTealLight,
            unfocusedLabelColor = Slate400,
            focusedTextColor = Slate50,
            unfocusedTextColor = Slate50,
            cursorColor = ClinicalTealLight,
            focusedContainerColor = Slate950.copy(alpha = 0.7f),
            unfocusedContainerColor = Slate950.copy(alpha = 0.45f)
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun StatusBanner(
    message: String,
    accent: Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = Slate200,
            lineHeight = 18.sp
        )
    }
}

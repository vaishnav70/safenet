package com.vaishnav.safenet

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.vaishnav.safenet.service.RecognizerFactory
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.data.ApiResult
import com.vaishnav.safenet.data.DispatchManager
import com.vaishnav.safenet.data.DispatchRecord
import com.vaishnav.safenet.data.IncidentCreator
import com.vaishnav.safenet.data.TileCache
import com.vaishnav.safenet.data.UpdateChecker
import com.vaishnav.safenet.data.EvidenceNote
import com.vaishnav.safenet.data.Guardian
import com.vaishnav.safenet.data.Incident
import com.vaishnav.safenet.data.Journey
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.data.SafetyZone
import com.vaishnav.safenet.data.Session
import com.vaishnav.safenet.domain.AckTimelineLogic
import com.vaishnav.safenet.domain.DiscreetLogic
import com.vaishnav.safenet.domain.EvidenceExportLogic
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.SafetyScoreInput
import com.vaishnav.safenet.domain.SafetyScoreLogic
import com.vaishnav.safenet.domain.AppVersion
import com.vaishnav.safenet.domain.IncidentLogic
import com.vaishnav.safenet.domain.SafetyPolicyLogic
import com.vaishnav.safenet.domain.TripleTapDetector
import com.vaishnav.safenet.domain.UpdateInfo
import com.vaishnav.safenet.domain.VoiceAnswer
import com.vaishnav.safenet.domain.VoiceAnswerLogic
import com.vaishnav.safenet.domain.WakePhrase
import com.vaishnav.safenet.service.JourneyService
import com.vaishnav.safenet.ui.Amber
import com.vaishnav.safenet.ui.Danger
import com.vaishnav.safenet.ui.GlassFill
import com.vaishnav.safenet.ui.GlassFillStrong
import com.vaishnav.safenet.ui.GlassLine
import com.vaishnav.safenet.ui.Mint
import com.vaishnav.safenet.ui.Muted
import com.vaishnav.safenet.ui.NavyDeep
import com.vaishnav.safenet.ui.SafeNetGradient
import com.vaishnav.safenet.ui.InteractiveTutorialDialog
import com.vaishnav.safenet.ui.SafeNetMap
import com.vaishnav.safenet.ui.VoiceEnrollmentSection
import com.vaishnav.safenet.ui.WhatsAppAutoSection
import com.vaishnav.safenet.ui.downloadMapLibreOfflineRegion
import com.vaishnav.safenet.ui.SafeNetTheme
import com.vaishnav.safenet.ui.Teal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var deepLinkSession by mutableStateOf<Session?>(null)
    private var deepLinkError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 2.3.0: sensitive screens cannot be screenshotted/recorded or
        // previewed in Recents (guardians, location, incidents).
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        handleIntent(intent)
        val app = application as SafeNetApp
        setContent {
            var largeText by remember { mutableStateOf(app.localStore.largeText) }
            var highContrast by remember { mutableStateOf(app.localStore.highContrast) }
            var themeMode by remember { mutableStateOf(app.localStore.themeMode) }
            val darkTheme = com.vaishnav.safenet.domain.ThemeModeLogic
                .isDark(themeMode, isSystemInDarkTheme())
            SafeNetTheme(
                largeText = largeText, highContrast = highContrast,
                darkTheme = darkTheme
            ) {
                SafeNetRoot(
                    app = app,
                    deepLinkSession = deepLinkSession,
                    deepLinkError = deepLinkError,
                    onAccessibilityChange = { lt, hc ->
                        largeText = lt; highContrast = hc
                        app.localStore.largeText = lt; app.localStore.highContrast = hc
                    },
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        themeMode = mode; app.localStore.themeMode = mode
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "com.vaishnav.safenet" && data.host == "login-callback") {
            val app = application as SafeNetApp
            val session = app.supabase.sessionFromRedirect(data.fragment, data.query)
            if (session != null) {
                deepLinkSession = session
                deepLinkError = null
            } else {
                val err = data.getQueryParameter("error_description")
                    ?: data.fragment?.substringAfter("error_description=", "")?.substringBefore("&")
                deepLinkError = if (err.isNullOrBlank()) "Google login did not complete. Please try again."
                    else java.net.URLDecoder.decode(err, "UTF-8")
            }
        }
    }
}

private enum class Tab { HOME, GUARDIANS, JOURNEY, WATCH, MORE }

@Composable
private fun SafeNetRoot(
    app: SafeNetApp,
    deepLinkSession: Session?,
    deepLinkError: String?,
    onAccessibilityChange: (Boolean, Boolean) -> Unit,
    themeMode: String = "system",
    onThemeModeChange: (String) -> Unit = {}
) {
    var showSplash by remember { mutableStateOf(true) }
    var session by remember { mutableStateOf(app.sessionStore.load()) }
    var loginMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(deepLinkSession) {
        if (deepLinkSession != null) {
            session = deepLinkSession
            loginMessage = "Signed in with Google."
            syncProfile(app, deepLinkSession)
        }
    }
    LaunchedEffect(deepLinkError) { if (deepLinkError != null) loginMessage = deepLinkError }
    LaunchedEffect(Unit) {
        // Refresh an existing session in the background; never block the UI.
        val refreshed = app.supabase.refreshIfNeeded()
        if (refreshed != null) session = refreshed
    }

    if (showSplash) {
        SplashScreen { showSplash = false }
        return
    }
    if (session == null) {
        LoginScreen(
            app = app,
            message = loginMessage,
            onSignedIn = { s ->
                session = s
                scope.launch { syncProfile(app, s) }
            }
        )
    } else {
        MainShell(
            app = app,
            session = session!!,
            onSignOut = {
                scope.launch { app.supabase.signOut() }
                session = null
            },
            onAccessibilityChange = onAccessibilityChange,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange
        )
    }
}

private suspend fun syncProfile(app: SafeNetApp, session: Session) {
    // Profile row is auto-created by a database trigger; fetch, then upsert name/phone.
    when (val r = app.supabase.fetchProfile()) {
        is ApiResult.Ok -> {
            val profile = r.value
            if (profile != null && profile.fullName.isNotBlank()) {
                app.localStore.displayName = profile.fullName
            } else {
                app.supabase.upsertProfile(app.localStore.displayName, session.phone)
            }
        }
        is ApiResult.Err -> { /* offline: local data still works, sync later */ }
    }
    // Pull guardians from backend into local store (backend wins when reachable).
    val g = app.supabase.fetchGuardians()
    if (g is ApiResult.Ok && g.value.isNotEmpty()) {
        g.value.forEach { app.localStore.saveGuardian(it) }
    }
}


// ---------------------------------------------------------------- design
/** True when the high-contrast accessibility theme is active (white bg). */
@Composable
private fun isHighContrast(): Boolean =
    MaterialTheme.colorScheme.background == Color.White

/** True in the light theme (not high contrast). */
@Composable
private fun isLightTheme(): Boolean =
    !isHighContrast() &&
        MaterialTheme.colorScheme.background != NavyDeep

/** Mint accent on dark; deep teal on light / high contrast. */
@Composable
private fun accentColor(): Color =
    if (isHighContrast() || isLightTheme()) Color(0xFF0F766E) else Mint

@Composable
private fun mutedColor(): Color =
    MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun inkColor(): Color = MaterialTheme.colorScheme.onBackground

@Composable
private fun glassFillColor(): Color =
    if (isLightTheme()) Color.White.copy(alpha = 0.85f) else GlassFill

@Composable
private fun glassFillStrongColor(): Color =
    if (isLightTheme()) Color.White else GlassFillStrong

@Composable
private fun glassLineColor(): Color =
    if (isLightTheme()) Color(0xFFB9D6D0) else GlassLine

/** Discreet in-app SOS gesture: three quick taps (shared detector logic,
 *  same window/cooldown as the accessibility floating handle). */
@Composable
private fun Modifier.tripleTap(onTripleTap: () -> Unit): Modifier {
    val current by rememberUpdatedState(onTripleTap)
    val detector = remember { TripleTapDetector() }
    return this.pointerInput(Unit) {
        detectTapGestures(onTap = {
            if (detector.onTap(System.currentTimeMillis())) current()
        })
    }
}

/** Glass tab title with the SafeNet logo mark (Circle / Journey / More). */
@Composable
private fun ScreenTitle(title: String, subtitle: String) {
    val hc = isHighContrast()
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.safenet_logo),
            contentDescription = "SafeNet logo",
            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                .border(1.dp, if (hc) Color.Black else glassLineColor(), RoundedCornerShape(12.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = mutedColor())
        }
    }
}

/**
 * Backdrop (2.0.0): plain gradient only. The giant shield/SAFENET
 * watermarks were removed - they overlapped cards and hurt contrast.
 * Falls back to a plain surface in high contrast.
 */
@Composable
private fun SafeNetBackground(content: @Composable () -> Unit) {
    if (isHighContrast()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
        return
    }
    val light = isLightTheme()
    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (light) listOf(
                        Color(0xFFF2F7F5), Color(0xFFE4F0EC), Color(0xFFD9EDE6)
                    ) else SafeNetGradient
                )
            )
    ) { content() }
}

/** Prototype phone header: logo mark, SafeNet + status, Call 112 pill. */
@Composable
private fun PrototypeHeader(
    statusText: String,
    onTripleTapLogo: () -> Unit = {},
    onCall112: () -> Unit
) {
    val hc = isHighContrast()
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.safenet_logo),
            contentDescription = "SafeNet logo",
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                .border(1.dp, if (hc) Color.Black else glassLineColor(), RoundedCornerShape(12.dp))
                // Discreet SOS: triple-tap the logo from any tab.
                .tripleTap(onTripleTapLogo)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "SafeNet",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (hc) Color.Black else inkColor()
            )
            Text(
                statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (hc) Color.Black else mutedColor(),
                maxLines = 2
            )
        }
        Box(
            Modifier.clip(RoundedCornerShape(50))
                .background(Danger)
                .clickable { onCall112() }
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Call, contentDescription = "Call 112",
                    tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("112", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun StatusChip(label: String, accent: Color) {
    val hc = isHighContrast()
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (hc) Color.White else glassFillStrongColor())
            .border(1.dp, if (hc) Color.Black else glassLineColor(), RoundedCornerShape(50))
            .heightIn(min = 32.dp).padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = if (hc) Color.Black else inkColor())
        }
    }
}

@Composable
private fun QuickStat(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val hc = isHighContrast()
    Card(
        modifier.then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (hc) Color.White else glassFillColor()
        ),
        border = BorderStroke(1.dp, if (hc) Color.Black else glassLineColor()),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Icon(icon, contentDescription = null,
                tint = if (hc) Color.Black else Mint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(6.dp))
            Text(value, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium)
            Text(label, style = MaterialTheme.typography.bodySmall,
                color = if (hc) Color.Black else mutedColor())
        }
    }
}

@Composable
private fun ChecklistRow(
    done: Boolean,
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: (() -> Unit)? = null
) {
    val hc = isHighContrast()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (done) "Done" else "Needs setup",
            tint = when {
                hc -> Color.Black
                done -> Mint
                else -> Amber
            },
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = if (hc) Color.Black else mutedColor())
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(actionLabel) }
        }
    }
}

@Composable
private fun TimelineRow(title: String, subtitle: String, accent: Color) {
    val hc = isHighContrast()
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(10.dp).clip(CircleShape)
                .background(if (hc) Color.Black else accent))
            Box(Modifier.width(2.dp).height(26.dp)
                .background(if (hc) Color.Black else glassLineColor()))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = if (hc) Color.Black else mutedColor())
        }
    }
}

// ---------------------------------------------------------------- splash
@Composable
private fun SplashScreen(onDone: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (started) 1f else 0.7f, tween(900), label = "logoScale")
    val alpha by animateFloatAsState(if (started) 1f else 0f, tween(900), label = "logoAlpha")
    val ring by animateFloatAsState(if (started) 1.35f else 0.9f, tween(1600), label = "ring")
    LaunchedEffect(Unit) {
        started = true
        delay(2000)
        onDone()
    }
    SafeNetBackground {
      Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(190.dp).scale(ring).alpha(0.35f * alpha)
                .border(2.dp, Mint, CircleShape)
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(alpha)) {
            Image(
                painter = painterResource(R.drawable.safenet_logo),
                contentDescription = "SafeNet logo",
                modifier = Modifier.size(150.dp).scale(scale).clip(RoundedCornerShape(32.dp))
            )
            Spacer(Modifier.height(20.dp))
            Text("SafeNet", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Your voice. Your safety. Help on the way.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "v${AppVersion.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = if (isHighContrast()) Color.Black else Muted
            )
        }
      }
    }
}

// ---------------------------------------------------------------- login
@Composable
private fun LoginScreen(app: SafeNetApp, message: String?, onSignedIn: (Session) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var phone by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var otpSent by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showEmail by remember { mutableStateOf(false) }

    SafeNetBackground {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.safenet_logo),
            contentDescription = "SafeNet logo",
            modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp))
        )
        Spacer(Modifier.height(16.dp))
        Text("Welcome to SafeNet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Your guardian circle, Safe Journey and Guardian Call — in one place.",
            textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp)
        )
        if (message != null) Text(message, color = accentColor(), textAlign = TextAlign.Center)
        if (error != null) Text(error!!, color = Danger, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(app.supabase.googleAuthUrl()))
                context.startActivity(intent)
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) { Text("Continue with Google") }

        Spacer(Modifier.height(20.dp))
        Text("or continue with phone", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = phone, onValueChange = { phone = it },
            label = { Text("Mobile number") }, placeholder = { Text("98XXXXXXXX") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (otpSent) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = otp, onValueChange = { otp = it.filter { c -> c.isDigit() }.take(6) },
                label = { Text("6-digit OTP") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                if (!IncidentLogic.isValidIndianMobile(phone)) {
                    error = "Enter a valid 10-digit Indian mobile number."; return@OutlinedButton
                }
                busy = true; error = null
                val e164 = IncidentLogic.normalizeIndianMobile(phone)
                scope.launch {
                    if (!otpSent) {
                        when (val r = app.supabase.sendPhoneOtp(e164)) {
                            is ApiResult.Ok -> otpSent = true
                            is ApiResult.Err -> error = r.message
                        }
                    } else {
                        when (val r = app.supabase.verifyPhoneOtp(e164, otp)) {
                            is ApiResult.Ok -> onSignedIn(r.value)
                            is ApiResult.Err -> error = r.message
                        }
                    }
                    busy = false
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp))
            else Text(if (otpSent) "Verify OTP and continue" else "Send OTP")
        }

        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { showEmail = !showEmail }) {
            Text(if (showEmail) "Hide email testing login" else "Email login (testing only)")
        }
        if (showEmail) {
            OutlinedTextField(
                value = email, onValueChange = { email = it }, label = { Text("Email") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password, onValueChange = { password = it }, label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        busy = true; error = null
                        scope.launch {
                            when (val r = app.supabase.signInEmail(email.trim(), password)) {
                                is ApiResult.Ok -> onSignedIn(r.value)
                                is ApiResult.Err -> error = r.message
                            }
                            busy = false
                        }
                    },
                    enabled = !busy, modifier = Modifier.weight(1f).height(50.dp)
                ) { Text("Sign in") }
                OutlinedButton(
                    onClick = {
                        busy = true; error = null
                        scope.launch {
                            when (val r = app.supabase.signUpEmail(email.trim(), password)) {
                                is ApiResult.Ok -> {
                                    if (r.value != null) onSignedIn(r.value)
                                    else error = "Account created. Confirm your email, then sign in."
                                }
                                is ApiResult.Err -> error = r.message
                            }
                            busy = false
                        }
                    },
                    enabled = !busy, modifier = Modifier.weight(1f).height(50.dp)
                ) { Text("Create account") }
            }
        }

        Spacer(Modifier.height(28.dp))
        Button(
            onClick = { dial(context, "112") },
            colors = ButtonDefaults.buttonColors(containerColor = Danger),
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Filled.Call, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Call 112 — Emergency", fontWeight = FontWeight.Bold)
        }
        Text(
            "Emergency help is never blocked by login. SafeNet does not replace 112.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp)
        )
        Spacer(Modifier.height(18.dp))
        Text(
            "SafeNet v${AppVersion.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = if (isHighContrast()) Color.Black else Muted
        )
    }
    }
}

private fun dial(context: Context, number: String) {
    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
}

// ---------------------------------------------------------------- shell
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainShell(
    app: SafeNetApp,
    session: Session,
    onSignOut: () -> Unit,
    onAccessibilityChange: (Boolean, Boolean) -> Unit,
    themeMode: String = "system",
    onThemeModeChange: (String) -> Unit = {}
) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    // Bumped by a logo triple-tap; Home consumes it once (silent SOS).
    var tripleTapSignal by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    LaunchedEffect(Unit) {
        // Silent on failure: an update check never blocks the app.
        val info = UpdateChecker.check()
        if (info != null && info.isNewerThanCurrent) availableUpdate = info
    }
    availableUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { availableUpdate = null },
            title = { Text("SafeNet update available") },
            text = {
                Text(
                    "Version ${update.versionName} is ready " +
                        "(you have ${AppVersion.VERSION_NAME}).\n\n${update.changelog}\n\n" +
                        "Android will ask you to confirm the install — SafeNet " +
                        "cannot install updates silently outside the Play Store."
                )
            },
            confirmButton = {
                Button(onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl))
                    )
                    availableUpdate = null
                }) { Text("Download update") }
            },
            dismissButton = {
                TextButton(onClick = { availableUpdate = null }) { Text("Later") }
            }
        )
    }
    var showTutorial by remember { mutableStateOf(!app.localStore.tutorialSeen) }
    if (showTutorial) {
        InteractiveTutorialDialog(app) {
            app.localStore.tutorialSeen = true; showTutorial = false
        }
    }
    val hc = isHighContrast()
    val headerStatus = when {
        app.localStore.incidents().any { it.status != "stood_down" && it.status != "closed" } ->
            "Incident active · Iris is handling it"
        app.localStore.activeJourney() != null -> "Safe Journey monitored"
        else -> "Protected · circle one voice away"
    }
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = accentColor(),
        selectedTextColor = accentColor(),
        indicatorColor = if (hc) Color.LightGray else Teal.copy(alpha = 0.28f),
        unselectedIconColor = if (hc) Color.Black else mutedColor(),
        unselectedTextColor = if (hc) Color.Black else mutedColor()
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PrototypeHeader(
                statusText = headerStatus,
                onTripleTapLogo = { tab = Tab.HOME; tripleTapSignal++ }
            ) { dial(context, "112") }
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                contentColor = if (hc) Color.Black else inkColor()
            ) {
                NavigationBarItem(tab == Tab.HOME, { tab = Tab.HOME },
                    icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Home") },
                    colors = navColors)
                NavigationBarItem(tab == Tab.GUARDIANS, { tab = Tab.GUARDIANS },
                    icon = { Icon(Icons.Filled.Groups, null) }, label = { Text("Circle") },
                    colors = navColors)
                NavigationBarItem(tab == Tab.JOURNEY, { tab = Tab.JOURNEY },
                    icon = { Icon(Icons.Filled.Route, null) }, label = { Text("Journey") },
                    colors = navColors)
                NavigationBarItem(tab == Tab.WATCH, { tab = Tab.WATCH },
                    icon = { Icon(Icons.Filled.Watch, null) }, label = { Text("Safety") },
                    colors = navColors)
                NavigationBarItem(tab == Tab.MORE, { tab = Tab.MORE },
                    icon = { Icon(Icons.Filled.Menu, null) }, label = { Text("More") },
                    colors = navColors)
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            SafeNetBackground {
                when (tab) {
                    Tab.HOME -> HomeScreen(
                        app, session,
                        onOpenCircle = { tab = Tab.GUARDIANS },
                        onOpenJourney = { tab = Tab.JOURNEY },
                        onOpenMore = { tab = Tab.MORE },
                        tripleTapSignal = tripleTapSignal,
                        onTripleTapConsumed = { tripleTapSignal = 0 }
                    )
                    Tab.GUARDIANS -> GuardiansScreen(app, session)
                    Tab.JOURNEY -> JourneyScreen(app, session)
                    Tab.WATCH -> WatchCenterScreen(app)
                    Tab.MORE -> MoreScreen(app, session, onSignOut, onAccessibilityChange, themeMode, onThemeModeChange)
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    accent: Color = Mint,
    content: @Composable () -> Unit
) {
    val hc = isHighContrast()
    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (hc) Color.White else glassFillColor(),
            contentColor = if (hc) Color.Black else inkColor()
        ),
        border = BorderStroke(1.5.dp, if (hc) Color.Black else glassLineColor()),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(16.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape)
                        .background(if (hc) Color.Black else accent)
                )
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

private fun fmtTime(ms: Long): String =
    SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ms))

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private fun lastKnownFix(context: Context): LocationFix? {
    if (!hasLocationPermission(context)) return null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val loc = try {
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
    } catch (e: Exception) { null }
    return loc?.let { LocationFix(it.latitude, it.longitude, it.accuracy, it.time) }
}

// ---------------------------------------------------------------- home
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeScreen(
    app: SafeNetApp,
    session: Session,
    onOpenCircle: () -> Unit,
    onOpenJourney: () -> Unit,
    onOpenMore: () -> Unit,
    tripleTapSignal: Int = 0,
    onTripleTapConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fix by remember { mutableStateOf(app.localStore.lastFix() ?: lastKnownFix(context)) }
    var status by remember { mutableStateOf<String?>(null) }
    val guardians = remember { mutableStateListOf<Guardian>().apply { addAll(app.localStore.guardians()) } }
    val incidents = remember { mutableStateListOf<Incident>().apply { addAll(app.localStore.incidents()) } }
    var activeIncident by remember {
        mutableStateOf(incidents.firstOrNull {
            it.status != "stood_down" && it.status != "closed" &&
                it.id != app.localStore.duressHiddenIncidentId
        })
    }
    var showPinDialog by remember { mutableStateOf(false) }
    var pinEntry by remember { mutableStateOf("") }
    var guardianCallRunning by remember { mutableStateOf(false) }
    val dispatchRecords = remember { mutableStateListOf<DispatchRecord>() }
    var fallDeadlineMs by remember { mutableStateOf(app.localStore.pendingFallDeadlineMs) }
    var autoTrigger by remember { mutableStateOf(app.localStore.lastAutoTrigger) }
    var tileMessage by remember { mutableStateOf<String?>(null) }
    var tileBusy by remember { mutableStateOf(false) }
    var showFullMap by remember { mutableStateOf(false) }
    // Iris takeover (fall expiry / wake phrase / Guardian Call silence),
    // written by JourneyService; polled so the timeline stays live.
    var takeoverId by remember { mutableStateOf(app.localStore.takeoverIncidentId) }
    var takeoverStartedAtMs by remember {
        mutableLongStateOf(app.localStore.takeoverStartedAtMs)
    }
    // Ticks every poll so the fall countdown seconds stay live.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val tileCache = remember { TileCache(context) }
    var tileStatus by remember { mutableStateOf(tileCache.status()) }

    // Actively refresh location while Home is open — previously Home only
    // polled the stored fix, so the timestamp could stay days old
    // (Vaishnav's 1.5.0 screenshot showed "Updated 21 Dec" on 23 Dec).
    DisposableEffect(Unit) {
        var listener: LocationListener? = null
        if (hasLocationPermission(context)) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            listener = LocationListener { loc ->
                val newFix = LocationFix(loc.latitude, loc.longitude, loc.accuracy, loc.time)
                if (newFix.atMs >= (fix?.atMs ?: 0L)) {
                    fix = newFix
                    app.localStore.saveLastFix(newFix)
                }
            }
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .forEach { provider ->
                    runCatching {
                        if (lm.isProviderEnabled(provider)) {
                            lm.requestLocationUpdates(provider, 5_000L, 5f, listener)
                        }
                    }
                }
        }
        onDispose {
            listener?.let { l ->
                runCatching {
                    (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager)
                        .removeUpdates(l)
                }
            }
        }
    }

    // Pick up fall-countdown / wake-phrase incidents created by the service.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            nowMs = System.currentTimeMillis()
            fallDeadlineMs = app.localStore.pendingFallDeadlineMs
            takeoverId = app.localStore.takeoverIncidentId
            takeoverStartedAtMs = app.localStore.takeoverStartedAtMs
            autoTrigger = app.localStore.lastAutoTrigger
            app.localStore.lastFix()?.let { if (it.atMs > (fix?.atMs ?: 0L)) fix = it }
            val latest = app.localStore.incidents()
            if (latest.size != incidents.size || latest.firstOrNull()?.id != incidents.firstOrNull()?.id) {
                incidents.clear(); incidents.addAll(latest)
                activeIncident = latest.firstOrNull {
                    it.status != "stood_down" && it.status != "closed" &&
                        it.id != app.localStore.duressHiddenIncidentId
                }
            }
            val inc = activeIncident
            if (inc != null) {
                val records = app.localStore.dispatchRecords(inc.id)
                if (records.map { it.id + it.state } != dispatchRecords.map { it.id + it.state }) {
                    dispatchRecords.clear(); dispatchRecords.addAll(records)
                }
            }
        }
    }

    fun updateDispatch(record: DispatchRecord, newState: String) {
        val updated = record.copy(state = newState, updatedAtMs = System.currentTimeMillis())
        val idx = dispatchRecords.indexOfFirst { it.id == record.id }
        if (idx >= 0) dispatchRecords[idx] = updated
        scope.launch { DispatchManager.recordStateChange(app, record, newState) }
    }

    fun dispatchFor(guardianId: String, channel: String): DispatchRecord? =
        dispatchRecords.firstOrNull { it.guardianId == guardianId && it.channel == channel }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            fix = lastKnownFix(context) ?: fix
            status = "Location permission granted."
        } else {
            status = "Location permission not granted. Safe Journey location will not work."
        }
    }

    fun requestPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        permissionLauncher.launch(perms.toTypedArray())
    }

    fun createIncident(level: IncidentLevel, trigger: String, note: String) {
        // 2.7.0 P0: EVERY real SOS (triple-tap, Guardian Call madad /
        // silence) goes through the same takeover/dispatch coordinator
        // as tile/widget/voice/fall. No local-only incident that never
        // contacts guardians. UI picks the incident up via polling.
        val ok = JourneyService.startSos(context, trigger, level, note)
        status = if (ok)
            com.vaishnav.safenet.domain.SosCoordinatorLogic.triggerStartedLine(trigger)
        else "SOS could not start. Call 112 or a guardian directly. " +
            "No alert was sent."
    }

    /** Discreet SOS: triple-tap on the hero card or the header logo. */
    fun tripleTapSos() {
        if (activeIncident != null) {
            status = "An incident is already active — Iris is handling it below."
            return
        }
        createIncident(
            IncidentLevel.L2, "triple_tap",
            "Triple-tap silent SOS from inside the app"
        )
        status = "Silent SOS started by triple-tap. Iris is contacting " +
            "your guardians — tap 'I am safe' to stand down if this was a mistake."
    }

    // Logo triple-tap from another tab lands here exactly once.
    LaunchedEffect(tripleTapSignal) {
        if (tripleTapSignal > 0) {
            tripleTapSos()
            onTripleTapConsumed()
        }
    }

    fun downloadTiles() {
        val f = fix ?: return
        tileBusy = true
        tileMessage = "Downloading map area around you…"
        // Primary: MapLibre offline region (free OpenFreeMap style).
        downloadMapLibreOfflineRegion(context, f) { msg -> tileMessage = msg }
        scope.launch {
            val r = tileCache.downloadCurrentArea(f.lat, f.lng) { done, total ->
                tileMessage = "Downloading offline map… $done/$total tiles"
            }
            tileStatus = r.status
            tileMessage = r.message
            tileBusy = false
        }
    }

    fun standDown(reason: String) {
        val inc = activeIncident ?: return
        val updated = inc.copy(status = "stood_down", standDownReason = reason)
        app.localStore.saveIncident(updated)
        app.localStore.addTimeline(inc.id, "Stood down: $reason")
        val idx = incidents.indexOfFirst { it.id == inc.id }
        if (idx >= 0) incidents[idx] = updated
        dispatchRecords.filter { it.state != "acknowledged" }.forEach {
            app.localStore.updateDispatchState(it.id, "done")
        }
        dispatchRecords.clear()
        activeIncident = null
        guardianCallRunning = false
        if (app.localStore.activeJourney() == null) JourneyService.stop(context)
        status = "Incident stood down. Glad you are safe."
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false; pinEntry = "" },
            title = { Text("Enter PIN to stand down") },
            text = {
                Column {
                    Text("Enter your PIN to cancel this alert.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        pinEntry, { pinEntry = it.filter { c -> c.isDigit() }.take(8) },
                        label = { Text("PIN") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val verdict = com.vaishnav.safenet.domain.DuressPinLogic.verdict(
                        pinEntry, app.localStore.safePinHash, app.localStore.duressPinHash)
                    val inc = activeIncident
                    showPinDialog = false
                    pinEntry = ""
                    when (verdict) {
                        com.vaishnav.safenet.domain.PinVerdict.SAFE,
                        com.vaishnav.safenet.domain.PinVerdict.NOT_SET -> {
                            app.localStore.duressHiddenIncidentId = ""
                            standDown("User confirmed safe (PIN)")
                        }
                        com.vaishnav.safenet.domain.PinVerdict.DURESS -> {
                            // Looks cancelled; alert secretly stays active and
                            // the guardian chain keeps running in the service.
                            if (inc != null) {
                                app.localStore.duressHiddenIncidentId = inc.id
                                app.localStore.addTimeline(
                                    inc.id, "Stand-down recorded on this phone.")
                            }
                            activeIncident = null
                            guardianCallRunning = false
                            status = com.vaishnav.safenet.domain.DuressPinLogic
                                .FAKE_CANCELLED_TEXT
                        }
                        com.vaishnav.safenet.domain.PinVerdict.WRONG ->
                            status = "Wrong PIN — alert is still active."
                    }
                }) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false; pinEntry = "" }) {
                    Text("Back")
                }
            }
        )
    }

    if (showFullMap && fix != null) {
        Dialog(
            onDismissRequest = { showFullMap = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            SafeNetBackground {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Live map",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "%.5f, %.5f  (±%.0f m) · %s · %s".format(
                                    fix!!.lat, fix!!.lng,
                                    fix!!.accuracyMeters, fmtTime(fix!!.atMs),
                                    SafetyPolicyLogic.locationFreshnessLabel(
                                        fix!!.atMs, System.currentTimeMillis())
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedColor()
                            )
                        }
                        IconButton(onClick = { showFullMap = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close full map")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SafeNetMap(
                        fix = fix!!,
                        trail = app.localStore.trail(),
                        zones = app.localStore.zones(),
                        modifier = Modifier.weight(1f),
                        mapHeight = null
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Offline tiles: ${tileStatus.tileCount} cached " +
                            "(${"%.1f".format(tileStatus.megabytes)} MB, limit 25 MB)" +
                            if (tileStatus.tileCount > 0)
                                " — this area can load without internet."
                            else " — download once while online for offline use.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (tileMessage != null) Text(tileMessage!!, color = accentColor())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { downloadTiles() },
                            enabled = !tileBusy,
                            modifier = Modifier.weight(1f).height(50.dp)
                        ) {
                            if (tileBusy) CircularProgressIndicator(Modifier.size(18.dp))
                            else Text("Download current area")
                        }
                        OutlinedButton(
                            onClick = {
                                // Google Maps as free alternative (no billing/API key).
                                val uri = Uri.parse(
                                    DiscreetLogic.googleMapsUrl(fix!!.lat, fix!!.lng))
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                }.onFailure {
                                    context.startActivity(Intent(Intent.ACTION_VIEW,
                                        Uri.parse("geo:${fix!!.lat},${fix!!.lng}")))
                                }
                            },
                            modifier = Modifier.weight(1f).height(50.dp)
                        ) { Text("Open in Google Maps", maxLines = 1) }
                    }
                }
            }
        }
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val pagePadding = when {
        screenWidthDp < 360 -> 12.dp
        screenWidthDp > 600 -> 24.dp
        else -> 16.dp
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = pagePadding, vertical = 12.dp)
    ) {
        // ---- hero safety status ----
        val name = app.localStore.displayName.ifBlank { session.email ?: session.phone ?: "friend" }
        val journeyActive = app.localStore.activeJourney() != null
        val heroAccent = when {
            activeIncident != null -> Danger
            journeyActive -> Amber
            else -> Mint
        }
        Card(
            Modifier.fillMaxWidth().padding(vertical = 6.dp)
                // Discreet SOS gesture on the whole hero card.
                .tripleTap { tripleTapSos() },
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isHighContrast()) Color.White else glassFillStrongColor(),
                contentColor = if (isHighContrast()) Color.Black else inkColor()
            ),
            border = BorderStroke(
                1.dp,
                if (isHighContrast()) Color.Black else heroAccent.copy(alpha = 0.45f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Shield, contentDescription = null,
                        tint = if (isHighContrast()) Color.Black else heroAccent,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Namaste, $name",
                            style = MaterialTheme.typography.titleMedium,
                            color = mutedColor(), maxLines = 1
                        )
                        Text(
                            when {
                                activeIncident != null ->
                                    "Incident active — ${IncidentLevel.fromValue(activeIncident!!.level).label}"
                                journeyActive -> "Safe Journey monitored"
                                else -> "You are protected"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        activeIncident != null ->
                            "Iris is handling this incident. Your circle is being alerted in priority order below."
                        journeyActive ->
                            "Safe Journey is being monitored. SafeNet will check in if you are overdue."
                        else ->
                            "Your circle is one voice away. Guardian Call and Safe Journey are ready."
                    },
                    color = mutedColor()
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusChip("${guardians.size} guardians", Mint)
                    StatusChip(
                        if (journeyActive) "Journey on" else "Journey off",
                        if (journeyActive) Amber else Muted
                    )
                    StatusChip(
                        if (fix != null) "Location on" else "Location off",
                        if (fix != null) Mint else Danger
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Discreet SOS: triple-tap this card or the SafeNet logo.",
                    style = MaterialTheme.typography.bodySmall, color = mutedColor()
                )
                if (status != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(status!!, color = accentColor(), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        SectionCard("Emergency note", accent = Danger) {
            Text(SafetyPolicyLogic.EMERGENCY_DISCLAIMER,
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { dial(context, "112") },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Danger)) {
                Icon(Icons.Filled.Call, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Call 112 — Emergency", fontWeight = FontWeight.Bold)
            }
        }

        IrisAgentCard(
            app = app,
            fix = fix,
            guardianCount = guardians.size,
            activeIncident = activeIncident != null,
            dispatchCount = dispatchRecords.size,
            offlineTileCount = tileStatus.tileCount,
            onOpenSetup = onOpenMore
        )

        if (fallDeadlineMs > nowMs) {
            val fallSecondsLeft = ((fallDeadlineMs - nowMs) / 1_000L).coerceAtLeast(0L)
            SectionCard("Possible fall detected", accent = Danger) {
                Text(
                    "SafeNet felt a fall-like impact and then stillness. " +
                        "Tap 'I am safe' now, or Iris takes over and alerts " +
                        "your circle in $fallSecondsLeft seconds.",
                    color = Danger, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusChip("Iris takeover in ${fallSecondsLeft}s", Danger)
                    StatusChip("Say: main theek hoon", Amber)
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        context.startService(
                            Intent(context, JourneyService::class.java)
                                .setAction(JourneyService.ACTION_FALL_SAFE)
                        )
                        fallDeadlineMs = 0L
                        status = "Glad you are safe. Fall alert cancelled."
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) { Text("I am safe — cancel alert") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        context.startService(
                            Intent(context, JourneyService::class.java)
                                .setAction(JourneyService.ACTION_FALL_HELP)
                        )
                        fallDeadlineMs = 0L
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Need help now") }
            }
        }
        if (autoTrigger.isNotBlank()) {
            Text(autoTrigger, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 4.dp))
        }

        if (takeoverId.isNotBlank()) {
            SectionCard("Iris takeover timeline", accent = Danger) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.SmartToy, contentDescription = null,
                        tint = accentColor(), modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Iris has taken over and is contacting your circle. " +
                            "Say \"main theek hoon\" or stand down below if you are safe.",
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(10.dp))
                TimelineRow(
                    "Takeover started",
                    if (takeoverStartedAtMs > 0L) fmtTime(takeoverStartedAtMs)
                    else "Just now",
                    Danger
                )
                app.localStore.timeline(takeoverId).takeLast(6).forEach { ev ->
                    TimelineRow(ev.message, fmtTime(ev.atMs), Mint)
                }
                val takeoverDispatch = app.localStore.dispatchRecords(takeoverId)
                if (takeoverDispatch.isNotEmpty()) {
                    val acked = takeoverDispatch.count { it.state == "acknowledged" }
                    TimelineRow(
                        "Alert status (separate counts)",
                        com.vaishnav.safenet.domain.ReliabilityLogic
                            .statusSummary(takeoverDispatch.map { it.state }),
                        if (acked > 0) Mint else Amber
                    )
                    val chainAttempts = takeoverDispatch
                        .filter { it.channel == "dial" &&
                            com.vaishnav.safenet.domain.GuardianEscalationLogic
                                .isAttemptState(it.state) }
                        .map { com.vaishnav.safenet.domain.GuardianEscalationLogic
                            .Attempt(it.guardianId, it.updatedAtMs, it.state) }
                    TimelineRow(
                        "Guardian escalation chain",
                        com.vaishnav.safenet.domain.GuardianEscalationLogic.statusLine(
                            guardians.map { it.name }, chainAttempts,
                            acked > 0, false, System.currentTimeMillis(),
                            app.localStore.autoEscalationChainEnabled),
                        if (acked > 0) Mint else Amber
                    )
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        val line = DispatchManager.placeNextGuardianCall(
                            app, takeoverId)
                        autoTrigger = line ?: "Could not open the next " +
                            "guardian call. Use Call 112 if you can."
                    },
                    modifier = Modifier.fillMaxWidth().height(64.dp)
                ) {
                    Text(
                        "Call next guardian",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    if (app.localStore.autoEscalationChainEnabled)
                        "Automatic escalation opt-in is ON (30s timer)."
                    else
                        "Manual default: SafeNet will not auto-dial and " +
                            "interrupt a guardian who answered.",
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor(),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        SectionCard("Live map · your location") {
            if (fix != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, null, tint = accentColor())
                    Spacer(Modifier.size(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("%.5f, %.5f  (±%.0f m)".format(
                            fix!!.lat, fix!!.lng, fix!!.accuracyMeters))
                        val stale = SafetyPolicyLogic.isStaleLocation(fix!!.atMs, nowMs)
                        Text(
                            SafetyPolicyLogic.locationFreshnessLabel(fix!!.atMs, nowMs) +
                                " · updated ${fmtTime(fix!!.atMs)}" +
                                if (stale) " — refreshing…" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (stale) Danger else mutedColor()
                        )
                    }
                    TextButton(onClick = {
                        status = "Refreshing location…"
                        if (hasLocationPermission(context)) {
                            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                                .forEach { provider ->
                                    runCatching {
                                        if (lm.isProviderEnabled(provider)) {
                                            lm.requestLocationUpdates(provider, 0L, 0f,
                                                LocationListener { loc ->
                                                    val nf = LocationFix(loc.latitude, loc.longitude, loc.accuracy, loc.time)
                                                    fix = nf; app.localStore.saveLastFix(nf)
                                                    status = "Location refreshed ✓"
                                                }, android.os.Looper.getMainLooper())
                                        }
                                    }
                                }
                        } else requestPermissions()
                    }) { Text("Refresh") }
                }
                Spacer(Modifier.height(8.dp))
                SafeNetMap(
                    fix = fix!!,
                    trail = app.localStore.trail(),
                    zones = app.localStore.zones(),
                    mapHeight = (screenWidthDp * 0.82f).dp.coerceIn(260.dp, 380.dp)
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { downloadTiles() },
                        enabled = !tileBusy,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        if (tileBusy) CircularProgressIndicator(Modifier.size(18.dp))
                        else Text(
                            if (tileStatus.tileCount > 0) "Offline map saved ✓"
                            else "Save offline map",
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = { showFullMap = true },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Filled.Fullscreen, contentDescription = null,
                            modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Full map", maxLines = 1)
                    }
                }
                if (tileMessage != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(tileMessage!!, color = accentColor(),
                        style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text("Location not available yet. Grant permission so guardians can find you during a journey or incident.")
            }
            if (fix == null) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { requestPermissions() },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("Allow location", maxLines = 1) }
            }
        }

        // ---- Guardian Call / Safe Journey action cards ----
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                Modifier.weight(1f).clickable {
                    // Real Guardian Call: full-screen Iris screen that
                    // speaks, then LISTENS for madad/help/main theek hoon.
                    guardianCallRunning = true
                    status = "Guardian Call started — Iris is listening on the full screen."
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(
                            context,
                            Intent(context, JourneyService::class.java)
                                .setAction(JourneyService.ACTION_START_GUARDIAN_CALL)
                        )
                    } catch (e: Exception) {
                        status = "Could not start Guardian Call: ${e.message}"
                    }
                },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isHighContrast()) Color.White else Teal.copy(alpha = 0.22f),
                    contentColor = if (isHighContrast()) Color.Black else inkColor()
                ),
                border = BorderStroke(1.dp, if (isHighContrast()) Color.Black else Mint.copy(alpha = 0.5f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Icon(Icons.Filled.Mic, contentDescription = null,
                        tint = accentColor(), modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Guardian Call", fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (guardianCallRunning) "Iris is listening — say madad or main theek hoon."
                        else "Iris checks on you and listens. Say madad / help for takeover.",
                        style = MaterialTheme.typography.bodySmall, color = mutedColor()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (guardianCallRunning) "In progress" else "Start now",
                        color = accentColor(), fontWeight = FontWeight.Bold
                    )
                }
            }
            Card(
                Modifier.weight(1f).clickable { onOpenJourney() },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isHighContrast()) Color.White else glassFillColor(),
                    contentColor = if (isHighContrast()) Color.Black else inkColor()
                ),
                border = BorderStroke(1.dp, if (isHighContrast()) Color.Black else glassLineColor()),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Icon(Icons.Filled.Route, contentDescription = null,
                        tint = if (isHighContrast()) Color.Black else Amber,
                        modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Safe Journey", fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (journeyActive) "Journey monitored — tap to check in or arrive."
                        else "Share your route and expected time with your circle.",
                        style = MaterialTheme.typography.bodySmall, color = mutedColor()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (journeyActive) "Open journey" else "Start journey",
                        color = accentColor(), fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ---- your circle strip ----
        SectionCard("Your circle · ${guardians.size} guardian(s)") {
            if (guardians.isEmpty()) {
                Text(
                    "No guardians yet — add family/friends so Iris can call, " +
                        "SMS and WhatsApp them in a takeover.",
                    color = mutedColor()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onOpenCircle,
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("Add guardians", maxLines = 1) }
            } else {
                guardians.take(3).forEach { g ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Shield, null, tint = accentColor(),
                            modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("${g.relation} · priority ${g.priority}",
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedColor(), maxLines = 1)
                        }
                        TextButton(onClick = { dial(context, g.phone) }) { Text("Call") }
                        TextButton(onClick = {
                            sendWhatsApp(context, g.phone, alertText(fix))
                        }) { Text("WhatsApp") }
                    }
                }
                TextButton(onClick = onOpenCircle) { Text("Manage circle →") }
            }
        }

        // ---- Iris control timeline (incident / dispatch) ----
        if (activeIncident != null) {
            val inc = activeIncident!!
            SectionCard("Iris control timeline", accent = Danger) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.SmartToy, contentDescription = null,
                        tint = accentColor(), modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Iris is handling this incident — escalating to your circle in priority order.",
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(10.dp))
                TimelineRow(
                    "Incident started · ${IncidentLevel.fromValue(inc.level).label}",
                    "${fmtTime(inc.startedAtMs)} · trigger: ${inc.triggerType}",
                    Danger
                )
                if (dispatchRecords.isEmpty()) {
                    TimelineRow(
                        "No guardians to alert yet",
                        "Add guardians in the Circle tab so Iris can escalate.",
                        Amber
                    )
                    TextButton(onClick = onOpenCircle) { Text("Open Circle") }
                } else {
                    dispatchRecords
                        .sortedWith(compareBy({ it.priority }, { it.atMs }))
                        .forEach { step ->
                            TimelineRow(
                                "${step.priority}. ${step.guardianName} · ${step.channel.replace('_', ' ')}",
                                DispatchManager.stateLabel(step.state),
                                if (step.state == "acknowledged") Mint else Amber
                            )
                        }
                }
                if (dispatchRecords.isNotEmpty()) {
                    Text(
                        AckTimelineLogic.summary(dispatchRecords),
                        style = MaterialTheme.typography.bodyMedium,
                        color = accentColor(), fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                app.localStore.timeline(inc.id).takeLast(3).forEach { ev ->
                    TimelineRow(ev.message, fmtTime(ev.atMs), Mint)
                }
                Text(
                    "Use the fallback SMS / WhatsApp / call buttons in the active incident card below until the telephony provider is connected.",
                    style = MaterialTheme.typography.bodySmall, color = mutedColor()
                )
            }
        }

        TextButton(
            onClick = onOpenMore,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Setup, permissions & voice test → More") }

        if (guardianCallRunning) SectionCard("Guardian Call") {
            Text("SafeNet calls out to you in Hindi. Say \"madad\" for help, or \"main theek hoon\" if you are safe. Silence also alerts your circle.")
            Spacer(Modifier.height(10.dp))
            if (!guardianCallRunning) {
                Button(
                    onClick = {
                        guardianCallRunning = true
                        speakHindi(context,
                            "Main yahin hoon, behan. Kya tumhe madad chahiye? Madad bolo, ya main theek hoon bolo.")
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.Shield, null); Spacer(Modifier.size(8.dp))
                    Text("Start Guardian Call")
                }
            } else {
                Text("Guardian Call is asking you now…", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        guardianCallRunning = false
                        val level = IncidentLogic.levelForGuardianCall(
                            answeredSafe = false, saidHelp = true, silent = false)
                        if (level != null) createIncident(level, "voice", "Guardian Call: user said madad")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger),
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) { Text("Madad — I need help") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        guardianCallRunning = false
                        status = "Guardian Call: you said main theek hoon. No alert sent."
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("Main theek hoon — I am safe") }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    guardianCallRunning = false
                    val level = IncidentLogic.levelForGuardianCall(
                        answeredSafe = false, saidHelp = false, silent = true)
                    if (level != null) createIncident(level, "voice", "Guardian Call: no response (silence)")
                }) { Text("No response (silence path)") }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Wake phrase: \"${app.localStore.triggerPhrase}\" — turn on consent + monitoring in More → Privacy. Wearable ring/pendant trigger is a future hardware phase.",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (activeIncident != null) {
            val inc = activeIncident!!
            SectionCard("Active incident — ${IncidentLevel.fromValue(inc.level).label}") {
                Text("Started ${fmtTime(inc.startedAtMs)} · trigger: ${inc.triggerType}")
                Spacer(Modifier.height(8.dp))
                Text(
                    "Iris dispatch queue (priority order):",
                    fontWeight = FontWeight.SemiBold
                )
                if (dispatchRecords.isEmpty()) {
                    Text(
                        "No dispatch records — add guardians so Iris can escalate.",
                        color = Danger
                    )
                }
                dispatchRecords.groupBy { it.priority }.toSortedMap().forEach { (_, steps) ->
                    val first = steps.first()
                    Text(
                        "${first.priority}. ${first.guardianName} · ${first.guardianPhone}",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    steps.forEach { step ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${step.channel.replace('_', ' ')} — " +
                                    DispatchManager.stateLabel(step.state),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (step.channel == "dial" &&
                                step.state != "acknowledged" && step.state != "done"
                            ) {
                                TextButton(onClick = { updateDispatch(step, "no_answer") }) {
                                    Text("No answer")
                                }
                                TextButton(onClick = { updateDispatch(step, "acknowledged") }) {
                                    Text("Mark answered (on this phone)")
                                }
                            }
                        }
                    }
                }
                Text(
                    "Guardian chain: Iris calls guardian 1 first. " +
                        if (app.localStore.autoEscalationChainEnabled)
                            "Automatic opt-in ON: no acknowledgement in 30s " +
                                "and Iris calls guardian 2, then 3. "
                        else
                            "Manual default: tap Call next guardian if they " +
                                "do not answer; SafeNet will not auto-dial " +
                                "and interrupt a live call. " +
                        "Acknowledgement or stand-down stops the chain. " +
                        "'No answer' below moves to the next guardian immediately. " +
                        "Cloud auto-call stays provider_pending until a telephony " +
                        "provider is connected.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                Text("Alert your guardians now (WhatsApp = prepared message, one tap to send; WhatsApp does not let SafeNet send directly):")
                guardians.take(5).forEach { g ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name, fontWeight = FontWeight.SemiBold)
                            Text("${g.relation} · ${g.phone}", style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = {
                            dispatchFor(g.id, "sms")?.let { updateDispatch(it, "sms") }
                            sendSms(context, g.phone, alertText(fix))
                        }) { Text("SMS") }
                        TextButton(onClick = {
                            dispatchFor(g.id, "whatsapp")?.let { updateDispatch(it, "whatsapp") }
                            sendWhatsApp(context, g.phone, alertText(fix))
                        }) { Text("WhatsApp") }
                        IconButton(onClick = {
                            dispatchFor(g.id, "dial")?.let { updateDispatch(it, "fallback_dial") }
                            dial(context, g.phone)
                        }) {
                            Icon(Icons.Filled.Call, contentDescription = "Call ${g.name}")
                        }
                    }
                }
                if (guardians.isEmpty()) Text("No guardians added yet. Add them in the Circle tab.", color = Danger)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    if (app.localStore.safePinHash.isNotBlank() ||
                        app.localStore.duressPinHash.isNotBlank()) {
                        showPinDialog = true
                    } else {
                        standDown("User confirmed safe")
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CheckCircle, null); Spacer(Modifier.size(8.dp))
                    Text("I am safe — stand down")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Dispatch steps are saved on this phone and recorded in the " +
                        "backend incident timeline when signed in (queued offline otherwise). " +
                        "Automatic voice/SMS/push needs the telephony + SMS providers (see README).",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

    }
}

private fun alertText(fix: LocationFix?): String {
    val loc = if (fix != null)
        "My location: https://maps.google.com/?q=${fix.lat},${fix.lng}"
    else "Location unavailable right now."
    return "SafeNet alert: I need help. $loc Please call me and come if you can."
}

private fun sendSms(context: Context, phone: String, body: String) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
        .putExtra("sms_body", body)
    context.startActivity(intent)
}

private fun sendWhatsApp(context: Context, phone: String, body: String) {
    val digits = phone.filter { it.isDigit() }
    val uri = Uri.parse("https://wa.me/$digits?text=${Uri.encode(body)}")
    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
}

private var tts: TextToSpeech? = null
private fun speakHindi(context: Context, text: String) {
    if (tts == null) {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.forLanguageTag("hi-IN")
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guardian-call")
            }
        }
    } else {
        tts?.language = Locale.forLanguageTag("hi-IN")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guardian-call")
    }
}



/**
 * Iris — SafeNet's default AI agent (not a separate chatbot). This card
 * shows what Iris is actually monitoring right now on this phone plus
 * the backend dispatch queue, with honest limits: automatic call/SMS
 * to guardians stays provider_pending until a telephony provider is
 * connected. Monitoring runs only with the user's consent switches and
 * a visible foreground-service notification; incident actions are
 * written to the timeline/audit log, and location is shared only with
 * the user's own circle during a journey/incident.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IrisAgentCard(
    app: SafeNetApp,
    fix: LocationFix?,
    guardianCount: Int,
    activeIncident: Boolean,
    dispatchCount: Int,
    offlineTileCount: Int = 0,
    onOpenSetup: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(3_000); tick++ }
    }
    val store = app.localStore
    val guardianModeOn = remember(tick) {
        store.guardianModeEnabled && (store.voiceTriggerConsent ||
            store.fallDetectionConsent || store.silentRescueEnabled ||
            store.gestureShakeEnabled)
    }
    val voiceStatus = remember(tick) {
        runCatching {
            context.getSharedPreferences("safenet_voice_status", Context.MODE_PRIVATE)
                .getString("status", "") ?: ""
        }.getOrDefault("")
    }
    val journey = remember(tick) { store.activeJourney() }
    val now = System.currentTimeMillis()
    val monitoringExpected = guardianModeOn || journey != null ||
        store.takeoverIncidentId.isNotBlank()
    val heartbeatAt = remember(tick) { store.monitoringHeartbeatAtMs }
    val armedHealthLine = com.vaishnav.safenet.domain.ReliabilityLogic
        .armedHealthLine(monitoringExpected, heartbeatAt,
            store.monitoringArmedAtMs, now)
    val needsRearm = com.vaishnav.safenet.domain.ReliabilityLogic
        .needsRearm(monitoringExpected, heartbeatAt, now)
    val queueCount = remember(tick) { store.queue().size }
    val locationAgeMin = fix?.let { ((now - it.atMs) / 60_000L).coerceAtLeast(0L) }
    val safetyScore = remember(tick, guardianCount, fix?.atMs, offlineTileCount) {
        fun granted(perm: String) = runCatching {
            ContextCompat.checkSelfPermission(context, perm) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        SafetyScoreLogic.compute(
            SafetyScoreInput(
                guardianCount = guardianCount,
                locationPermission = granted(Manifest.permission.ACCESS_FINE_LOCATION),
                micPermission = granted(Manifest.permission.RECORD_AUDIO),
                notificationPermission = Build.VERSION.SDK_INT < 33 ||
                    granted(Manifest.permission.POST_NOTIFICATIONS),
                guardianModeOn = guardianModeOn,
                locationAgeMinutes = locationAgeMin,
                offlineTileCount = offlineTileCount,
                saveVerified = runCatching {
                    val before = store.themeMode
                    store.themeMode = before
                    store.themeMode == before
                }.getOrDefault(false)
            )
        )
    }
    val suspicious = when {
        activeIncident -> "Incident active — Iris is escalating"
        journey != null && journey.startedAtMs +
            journey.expectedMinutes * 60_000L < now ->
            "Journey overdue — check-in needed"
        fix != null && (locationAgeMin ?: 0L) > 15L ->
            "Location is stale (${locationAgeMin} min old)"
        store.lastAutoTrigger.isNotBlank() -> store.lastAutoTrigger
        else -> "No suspicious signals"
    }
    SectionCard("Iris · your safety agent", accent = Mint) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.SmartToy, contentDescription = null,
                tint = accentColor(), modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        activeIncident -> "Iris is handling your incident"
                        guardianModeOn -> "Iris is watching over you"
                        else -> "Iris is ready — turn on Guardian Mode"
                    },
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "Default AI agent for SafeNet: voice, fall, journey, " +
                        "location and guardian escalation in one place.",
                    style = MaterialTheme.typography.bodySmall, color = mutedColor()
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            safetyScore.oneLine,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = accentColor()
        )
        Text(
            "Next: ${safetyScore.nextStep}",
            style = MaterialTheme.typography.bodySmall, color = mutedColor()
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusChip(
                when {
                    needsRearm -> "Monitoring may be dead — re-arm"
                    guardianModeOn -> "Guardian Mode on"
                    else -> "Guardian Mode off"
                },
                if (needsRearm) Danger else if (guardianModeOn) Mint else Amber
            )
            StatusChip(
                when {
                    voiceStatus.contains("listening", ignoreCase = true) ->
                        "Voice listening"
                    store.voiceTriggerConsent -> "Voice armed"
                    else -> "Voice off"
                },
                if (store.voiceTriggerConsent) Mint else Muted
            )
            StatusChip(
                if (store.fallDetectionConsent) "Fall detection on" else "Fall detection off",
                if (store.fallDetectionConsent) Mint else Muted
            )
            StatusChip(
                when {
                    fix == null -> "Location off"
                    (locationAgeMin ?: 0L) <= 2L -> "Location live"
                    else -> "Location ${locationAgeMin} min old"
                },
                if (fix != null && (locationAgeMin ?: 99L) <= 15L) Mint else Amber
            )
            StatusChip("$guardianCount guardians", if (guardianCount > 0) Mint else Danger)
            if (dispatchCount > 0) StatusChip("Dispatch: $dispatchCount steps", Amber)
            if (queueCount > 0) StatusChip("Sync queue: $queueCount", Amber)
        }
        Spacer(Modifier.height(8.dp))
        val (armedHeadline, armedDetail) = remember(tick) {
            com.vaishnav.safenet.domain.ArmedStatusLogic.line(
                monitoringExpected = monitoringExpected,
                heartbeatFresh = !needsRearm,
                fallOn = store.fallDetectionConsent,
                shakeOn = store.gestureShakeEnabled,
                silentRescueOn = store.silentRescueEnabled,
                voiceOn = store.voiceTriggerConsent,
                journeyActive = journey != null,
                takeoverActive = activeIncident)
        }
        Text(
            "$armedHeadline — $armedDetail",
            style = MaterialTheme.typography.bodyMedium,
            color = if (armedHeadline == "Armed") Mint else Danger,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            armedHealthLine,
            style = MaterialTheme.typography.bodyMedium,
            color = if (needsRearm) Danger else mutedColor(),
            fontWeight = FontWeight.SemiBold
        )
        if (needsRearm) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { JourneyService.startMonitoring(context) },
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) { Text("Tap to re-arm monitoring") }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            suspicious,
            style = MaterialTheme.typography.bodyMedium,
            color = if (suspicious.startsWith("No suspicious")) mutedColor() else Amber,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Iris is SafeNet's own on-device agent — no third-party AI " +
                "service receives your voice, location or incident data. " +
                "Monitoring runs on this phone; sync goes only to your own " +
                "SafeNet backend. Protected by design: monitoring only with your consent and a " +
                "visible notification, every incident action is audit-logged, " +
                "and location goes only to your circle during a journey or " +
                "incident — never sold, never ads. In a takeover Iris calls " +
                "guardian 1 directly (with your direct-call consent), sends " +
                "SMS and prepares WhatsApp alerts; cloud auto-call to all " +
                "guardians is provider-pending until a telephony provider " +
                "is connected.",
            style = MaterialTheme.typography.bodySmall, color = mutedColor()
        )
        // 3.0.0 Iris Monitor risk band + Watch Me (control with her).
        if (store.irisRiskLine.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(store.irisRiskLine, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    store.irisRiskLine.contains("RED") ||
                        store.irisRiskLine.contains("ORANGE") -> Danger
                    store.irisRiskLine.contains("YELLOW") -> Amber
                    else -> Mint
                })
        }
        Spacer(Modifier.height(8.dp))
        val watchUntil = store.watchMeUntilMs
        if (com.vaishnav.safenet.domain.WatchMeLogic.active(watchUntil, now)) {
            Text("Watch Me ON — Iris checks in within " +
                "${com.vaishnav.safenet.domain.WatchMeLogic.minutesLeft(watchUntil, now)} min. " +
                "No check-in = guardians alerted in parallel.",
                style = MaterialTheme.typography.bodyMedium, color = Amber,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Button(onClick = { store.watchMeUntilMs = 0L },
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("I am safe — end Watch Me") }
        } else {
            OutlinedButton(onClick = {
                store.watchMeUntilMs = now + 15 * 60_000L
                JourneyService.startMonitoring(context)
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Watch Me for 15 min — I feel uneasy") }
        }
        if (!guardianModeOn) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenSetup,
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text("Turn on Guardian Mode in setup", maxLines = 1) }
        }
    }
}

// ------------------------------------------------- permissions / setup
/**
 * Permissions & hands-free setup checklist (Home + More). Every row shows
 * live status (polled, so returning from system Settings refreshes it)
 * and a button that either requests the runtime permission or opens the
 * exact system Settings page. Default-assistant is an honest optional
 * row: this build ships no assistant service, so SafeNet cannot be
 * chosen there yet and the row says so instead of pretending.
 */
@Composable
private fun PermissionsSetupSection(
    app: SafeNetApp,
    onOpenPrivacy: (() -> Unit)?,
    onOpenCircle: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            tick++
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        tick++
        message = if (granted) "Permission granted."
        else "Permission not granted. You can still allow it in " +
            "Android Settings → Apps → SafeNet → Permissions."
    }
    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { tick++ }

    fun openSettings(intent: Intent, fallback: String) {
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            message = fallback
        }
    }

    val guardianCount = remember(tick) { app.localStore.guardians().size }
    val guardianConsentOn = remember(tick) {
        app.localStore.voiceTriggerConsent || app.localStore.fallDetectionConsent
    }
    // Consent alone is not protection: monitoring must actually be armed.
    val guardianModeOn = remember(tick) {
        guardianConsentOn && app.localStore.guardianModeEnabled
    }
    val micOk = remember(tick) {
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
    val locationOk = remember(tick) { hasLocationPermission(context) }
    val notifPermOk = remember(tick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }
    val notificationsOk = remember(tick) {
        notifPermOk && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val batteryOk = remember(tick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    val fullScreenOk = remember(tick) {
        if (Build.VERSION.SDK_INT >= 34) {
            context.getSystemService(NotificationManager::class.java)
                ?.canUseFullScreenIntent() == true
        } else true // granted by the manifest permission before Android 14
    }
    val accessibilityOn = remember(tick) {
        Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )?.contains(context.packageName) == true
    }
    val assistantOk = remember(tick) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                context.getSystemService(RoleManager::class.java)
                    ?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
            } catch (e: Exception) {
                false
            }
        } else false
    }
    val essential = listOf(
        guardianCount > 0, guardianModeOn, micOk, locationOk,
        notificationsOk, batteryOk, fullScreenOk
    )

    SectionCard("Permissions & hands-free setup", accent = Amber) {
        Text(
            "${essential.count { it }} of ${essential.size} essential steps done. " +
                "These keep wake-phrase, fall detection and Guardian Call working " +
                "with the screen locked. Monitoring always shows a visible " +
                "notification and can be stopped anytime.",
            style = MaterialTheme.typography.bodySmall, color = mutedColor()
        )
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(message!!, color = accentColor(), fontWeight = FontWeight.SemiBold)
        }
        ChecklistRow(
            done = guardianCount > 0,
            title = "Guardians in your circle",
            subtitle = if (guardianCount > 0)
                "$guardianCount guardian(s) — Iris alerts them in priority order."
            else "Add at least one guardian so Iris has someone to alert.",
            actionLabel = if (guardianCount > 0) null else "Add"
        ) {
            if (onOpenCircle != null) onOpenCircle()
            else message = "Add guardians in the Circle tab."
        }
        ChecklistRow(
            done = guardianModeOn,
            title = "Guardian Mode",
            subtitle = when {
                guardianModeOn ->
                    "Monitoring is armed — see the visible SafeNet notification."
                guardianConsentOn ->
                    "Voice trigger / fall consent is on. Start monitoring to arm it."
                else ->
                    "Turn on voice trigger and/or fall consent in More → Privacy."
            },
            actionLabel = if (guardianModeOn) null else if (guardianConsentOn) "Start" else "Set up"
        ) {
            when {
                guardianConsentOn && locationOk -> {
                    JourneyService.startMonitoring(context)
                    message = "Guardian Mode monitoring started — see the notification."
                }
                guardianConsentOn -> {
                    message = "Grant location first (monitoring is a visible location service)."
                    permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                onOpenPrivacy != null -> onOpenPrivacy()
                else -> message =
                    "Turn on voice trigger and/or fall consent in Privacy & voice trigger below."
            }
        }
        ChecklistRow(
            done = micOk,
            title = "Microphone",
            subtitle = if (micOk)
                "Granted — SafeNet can hear madad / help / bachao."
            else "Needed to hear your wake phrase and Guardian Call answers.",
            actionLabel = if (micOk) null else "Enable"
        ) { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        ChecklistRow(
            done = locationOk,
            title = "Location",
            subtitle = if (locationOk)
                "Granted — guardians can find you during a journey or incident."
            else "Needed for Safe Journey, the live map and incident location.",
            actionLabel = if (locationOk) null else "Enable"
        ) { permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
        ChecklistRow(
            done = notificationsOk,
            title = "Notifications",
            subtitle = if (notificationsOk)
                "On. In system settings, set lock-screen visibility to show SafeNet alerts."
            else "Allow SafeNet notifications so monitoring and alerts show on the lock screen.",
            actionLabel = if (notificationsOk) "Open" else "Enable"
        ) {
            if (!notifPermOk && Build.VERSION.SDK_INT >= 33) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openSettings(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    "Open Android Settings → Apps → SafeNet → Notifications."
                )
            }
        }
        ChecklistRow(
            done = batteryOk,
            title = "Battery unrestricted",
            subtitle = if (batteryOk)
                "Android will not put SafeNet to sleep."
            else "Set SafeNet battery use to Unrestricted so monitoring is not killed. " +
                "Some phones also need Autostart allowed for SafeNet.",
            actionLabel = if (batteryOk) null else "Open"
        ) {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (e: Exception) {
                openSettings(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    "Open Android Settings → Apps → SafeNet → Battery → Unrestricted."
                )
            }
        }
        ChecklistRow(
            done = fullScreenOk,
            title = "Full-screen alerts",
            subtitle = when {
                Build.VERSION.SDK_INT < 34 ->
                    "Allowed on this Android version — fall countdown and " +
                        "Guardian Call can appear over the lock screen."
                fullScreenOk ->
                    "Allowed — fall countdown and Guardian Call can appear " +
                        "over the lock screen."
                else ->
                    "Allow full-screen notifications so the fall countdown " +
                        "and Guardian Call appear over the lock screen " +
                        "(Android 14+ asks for this separately)."
            },
            actionLabel = if (fullScreenOk) null else "Open"
        ) {
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } catch (e: Exception) {
                    openSettings(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        "Open Android Settings → Apps → SafeNet → " +
                            "Full-screen notifications → Allow."
                    )
                }
            }
        }
        val directCallOn = remember(tick) { app.localStore.directCallConsent }
        val directCallPerm = remember(tick) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.CALL_PHONE
            ) == PackageManager.PERMISSION_GRANTED
        }
        ChecklistRow(
            done = directCallOn && directCallPerm,
            title = "Iris direct call guardian chain (1 -> 2 -> 3)",
            subtitle = when {
                directCallOn && directCallPerm ->
                    "On — in a takeover Iris calls guardian 1 itself, hands-free."
                directCallOn ->
                    "Consent on. Allow the phone-call permission so Iris can place the call."
                else ->
                    "Off — Iris only opens the dialer pre-filled. Turn on for " +
                        "hands-free calling in a takeover."
            },
            actionLabel = if (directCallOn && directCallPerm) "Turn off" else "Turn on"
        ) {
            if (directCallOn && directCallPerm) {
                app.localStore.directCallConsent = false
                message = "Saved ✓ Direct-call consent off."
            } else {
                app.localStore.directCallConsent = true
                if (!directCallPerm) {
                    permissionLauncher.launch(Manifest.permission.CALL_PHONE)
                }
                message = "Saved ✓ Direct-call consent on."
            }
            tick++
        }
        val directSmsOn = remember(tick) { app.localStore.smsFallbackConsent }
        val directSmsPerm = remember(tick) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.SEND_SMS
            ) == PackageManager.PERMISSION_GRANTED
        }
        ChecklistRow(
            done = directSmsOn && directSmsPerm,
            title = "Iris direct SMS to guardians",
            subtitle = when {
                directSmsOn && directSmsPerm ->
                    "On — takeover SMS with location sends automatically."
                directSmsOn -> "Consent on. Allow SMS permission to send automatically."
                else -> "Off — SMS is queued for one-tap send in a takeover."
            },
            actionLabel = if (directSmsOn && directSmsPerm) "Turn off" else "Turn on"
        ) {
            if (directSmsOn && directSmsPerm) {
                app.localStore.smsFallbackConsent = false
                message = "Saved ✓ Direct-SMS consent off."
            } else {
                app.localStore.smsFallbackConsent = true
                if (!directSmsPerm) {
                    permissionLauncher.launch(Manifest.permission.SEND_SMS)
                }
                message = "Saved ✓ Direct-SMS consent on."
            }
            tick++
        }
        ChecklistRow(
            done = accessibilityOn,
            title = "Accessibility triple-tap (optional)",
            subtitle = if (accessibilityOn)
                "On — triple-tap the floating SafeNet handle over any app " +
                    "for an SOS. It never reads your screen."
            else "Enable SafeNet in Accessibility settings for a floating " +
                "handle: triple-tap it over any app for an SOS. It never " +
                "reads screen content or taps for you.",
            actionLabel = "Open"
        ) {
            openSettings(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                "Open Android Settings → Accessibility."
            )
        }
        ChecklistRow(
            done = assistantOk,
            title = "Default assistant (optional)",
            subtitle = if (assistantOk)
                "SafeNet is your default assistant."
            else "Future option: SafeNet cannot be the default assistant yet " +
                "(no assistant service in this build), so the system picker " +
                "will not list SafeNet until that ships. Wake-phrase " +
                "listening above works without it, while monitoring is on.",
            actionLabel = "Open"
        ) {
            var launched = false
            if (Build.VERSION.SDK_INT >= 29) {
                try {
                    val roleManager =
                        context.getSystemService(RoleManager::class.java)
                    if (roleManager != null &&
                        roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)
                    ) {
                        roleLauncher.launch(
                            roleManager.createRequestRoleIntent(
                                RoleManager.ROLE_ASSISTANT
                            )
                        )
                        launched = true
                    }
                } catch (e: Exception) {
                    launched = false
                }
            }
            if (!launched) {
                openSettings(
                    Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                    "Open Android Settings → Apps → Default apps → Digital assistant app."
                )
            }
        }
    }
}

// ------------------------------------------------------------- voice test
/** Small edit distance for fuzzy madad / help / bachao matching. */
private fun voiceEditDistance(a: String, b: String): Int {
    val dp = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) dp[i][0] = i
    for (j in 0..b.length) dp[0][j] = j
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
        }
    }
    return dp[a.length][b.length]
}

/**
 * Fuzzy help-word match for the voice test: exact Devanagari, exact
 * romanised variants, or a near-miss spelling from the recogniser
 * (madat, bachaao, helf…). Returns the matched target word, if any.
 */
private fun fuzzyHelpWord(heard: String): String? {
    val normalized = WakePhrase.normalize(heard)
    listOf("मदद", "बचाओ", "हेल्प").firstOrNull { normalized.contains(it) }
        ?.let { return it }
    val targets = listOf("madad", "bachao", "help", "madat", "bachaao", "bachaoo")
    val tokens = normalized.split(" ").filter { it.isNotBlank() }
    for (token in tokens) {
        for (target in targets) {
            if (token == target) return target
            val allowed = if (target.length >= 6) 2 else 1
            if (token.length >= 4 &&
                kotlin.math.abs(token.length - target.length) <= allowed &&
                voiceEditDistance(token, target) <= allowed
            ) return target
        }
    }
    return null
}

/** Friendly reason + fix for a SpeechRecognizer error code. */
private fun speechErrorReason(error: Int, language: String): String {
    val langName = if (language.startsWith("hi")) "Hindi" else "English"
    return when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "Microphone permission is missing. Tap Enable microphone above."
        SpeechRecognizer.ERROR_NO_MATCH ->
            "Nothing matched. Speak closer to the phone, say madad / help / " +
                "bachao clearly, or switch the Hindi/English toggle."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "No speech heard in time. Tap Test voice and speak right away."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Network problem. $langName recognition on this phone may need " +
                "internet — check connection, or download the $langName " +
                "offline voice pack in Google voice typing settings."
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
            "$langName recognition is not available on this phone yet. " +
                "Download the $langName voice pack in Google voice typing " +
                "settings, or switch the toggle and try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            "The recogniser is busy (Guardian Mode may be listening). " +
                "Wait a few seconds and test again."
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS ->
            "Too many voice requests. Wait a minute and test again."
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            "The speech service stopped responding. Check internet and test again."
        SpeechRecognizer.ERROR_CLIENT ->
            "Listening was cancelled or interrupted. Tap Test voice again."
        SpeechRecognizer.ERROR_AUDIO ->
            "Microphone audio error. Check no other app is using the mic, then retry."
        else -> "Voice recognition failed (error $error). Tap Test voice to retry."
    }
}


/**
 * Practical-demo Test Center: every row is a safe check on this phone.
 * The fall test is a countdown simulation only — it never creates an
 * incident or alerts guardians. Dispatch row is honest: automatic
 * call/SMS stays provider_pending until the telephony provider exists.
 */
@Composable
private fun TestCenterSection(app: SafeNetApp, themeMode: String) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var fallTestLeft by remember { mutableIntStateOf(0) }
    var fallTestDone by remember { mutableStateOf(false) }
    LaunchedEffect(fallTestLeft) {
        if (fallTestLeft > 0) {
            delay(1_000)
            fallTestLeft -= 1
            if (fallTestLeft == 0) fallTestDone = true
        }
    }
    val store = app.localStore
    fun granted(perm: String) = runCatching {
        ContextCompat.checkSelfPermission(context, perm) ==
            PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
    val micOk = remember(tick) { granted(Manifest.permission.RECORD_AUDIO) }
    val voiceStatus = remember(tick) {
        runCatching {
            context.getSharedPreferences("safenet_voice_status", Context.MODE_PRIVATE)
                .getString("status", "") ?: ""
        }.getOrDefault("")
    }
    val fix = remember(tick) { store.lastFix() ?: lastKnownFix(context) }
    val saveOk = remember(tick) {
        runCatching {
            val before = store.triggerPhrase
            store.triggerPhrase = before
            store.triggerPhrase == before
        }.getOrDefault(false)
    }
    val guardians = remember(tick) { store.guardians() }
    val latestIncident = remember(tick) { store.incidents().firstOrNull() }
    val dispatch = remember(tick) {
        latestIncident?.let { store.dispatchRecords(it.id) } ?: emptyList()
    }
    SectionCard("Test Center · practical demo checks") {
        Text(
            SafetyPolicyLogic.PRACTICE_BANNER,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold, color = accentColor()
        )
        Text(
            "Safe checks for showing SafeNet practically. Tests here never " +
                "send a real alert.",
            style = MaterialTheme.typography.bodySmall, color = mutedColor()
        )
        ChecklistRow(
            done = micOk,
            title = "Voice test",
            subtitle = when {
                voiceStatus.contains("listening", ignoreCase = true) ->
                    "Pass · Guardian Mode voice is listening"
                micOk -> "Check · mic allowed, run Voice test below"
                else -> "Check · allow microphone first"
            },
            actionLabel = null
        )
        ChecklistRow(
            done = fallTestDone,
            title = "Fall test (simulation)",
            subtitle = when {
                fallTestLeft > 0 ->
                    "Simulating fall countdown: ${fallTestLeft}s — in a real " +
                        "fall, no 'I am safe' means Iris takeover"
                fallTestDone ->
                    "Pass · simulation finished, no alert was sent"
                store.fallDetectionConsent ->
                    "Check · fall detection consent is on, run simulation"
                else -> "Check · turn on fall detection consent above"
            },
            actionLabel = if (fallTestLeft > 0) null else "Run",
            onAction = { fallTestDone = false; fallTestLeft = 5 }
        )
        ChecklistRow(
            done = fix != null,
            title = "Map / GPS test",
            subtitle = if (fix != null)
                "Pass · GPS fix %.5f, %.5f".format(fix.lat, fix.lng)
            else "Check · allow location and open Home map once",
            actionLabel = null
        )
        ChecklistRow(
            done = saveOk,
            title = "Save test",
            subtitle = if (saveOk)
                "Pass · settings save and read back on this phone"
            else "Check · saving failed, restart app and retry",
            actionLabel = null
        )
        ChecklistRow(
            done = true,
            title = "Theme test",
            subtitle = "Pass · theme is $themeMode (change in Appearance below)",
            actionLabel = null
        )
        ChecklistRow(
            done = guardians.isNotEmpty(),
            title = "Dispatch queue test",
            subtitle = when {
                guardians.isEmpty() -> "Check · add a guardian in Circle first"
                dispatch.isNotEmpty() ->
                    "Pass · ${dispatch.size} dispatch steps recorded · " +
                        AckTimelineLogic.summary(dispatch)
                else ->
                    "Check · ${guardians.size} guardians ready; auto call/SMS " +
                        "is provider-pending, one-tap fallbacks are live"
            },
            actionLabel = null
        )
        OutlinedButton(
            onClick = { tick++ },
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text("Re-run checks", maxLines = 1) }
    }
}

/**
 * In-app voice test: enable mic, pick Hindi/English (persisted in the
 * safenet_ui preferences), listen once with SpeechRecognizer, and show
 * listening status, last heard text, error reason and the fuzzy
 * madad/help/bachao result. A test never sends an alert by itself;
 * [onAlertForReal] is offered only after a help word is detected.
 */
@Composable
private fun VoiceTestSection(app: SafeNetApp, onAlertForReal: (() -> Unit)?) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("safenet_ui", Context.MODE_PRIVATE)
    }
    var language by remember {
        mutableStateOf(runCatching { prefs.getString("voice_test_language", "hi-IN") }.getOrNull() ?: "hi-IN")
    }
    var listening by remember { mutableStateOf(false) }
    var lastHeard by remember {
        mutableStateOf(runCatching { prefs.getString("voice_last_heard", "") }.getOrNull() ?: "")
    }
    var alternatives by remember { mutableStateOf<List<String>>(emptyList()) }
    var errorReason by remember { mutableStateOf<String?>(null) }
    var resultText by remember {
        mutableStateOf(runCatching { prefs.getString("voice_last_result", "") }.getOrNull() ?: "")
    }
    var helpDetected by remember { mutableStateOf(false) }
    var micTick by remember { mutableIntStateOf(0) }
    val recognitionAvailable = remember {
        SpeechRecognizer.isRecognitionAvailable(context)
    }
    val micOk = remember(micTick) {
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
    // Background Guardian Mode listening status, written by the service
    // layer into its own preferences file; read directly here.
    val backgroundVoice = remember(micTick) {
        val voicePrefs = context.getSharedPreferences(
            "safenet_voice_status", Context.MODE_PRIVATE
        )
        Triple(
            runCatching { voicePrefs.getString("status", "") }.getOrNull() ?: "",
            runCatching { voicePrefs.getString("last_heard", "") }.getOrNull() ?: "",
            runCatching { voicePrefs.getString("last_error", "") }.getOrNull() ?: ""
        )
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            micTick++
        }
    }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micTick++
        errorReason = if (granted) null
        else "Microphone permission not granted. Allow it in " +
            "Android Settings → Apps → SafeNet → Permissions → Microphone."
    }
    val recognizerHolder = remember { object { var recognizer: SpeechRecognizer? = null } }
    DisposableEffect(Unit) {
        onDispose {
            try {
                recognizerHolder.recognizer?.destroy()
            } catch (e: Exception) { /* already gone */ }
            recognizerHolder.recognizer = null
        }
    }

    fun setLanguage(tag: String) {
        language = tag
        errorReason = null
        prefs.edit().putString("voice_test_language", tag).apply()
    }

    fun evaluate(heardList: List<String>) {
        alternatives = heardList
        val heard = heardList.firstOrNull().orEmpty()
        val fuzzy = heardList.firstNotNullOfOrNull { fuzzyHelpWord(it) }
        val wake = heardList.any { WakePhrase.matches(it, app.localStore.triggerPhrase) }
        val answer = heardList.map { VoiceAnswerLogic.classify(it) }
            .firstOrNull { it != VoiceAnswer.UNKNOWN } ?: VoiceAnswer.UNKNOWN
        helpDetected = wake || fuzzy != null || answer == VoiceAnswer.HELP
        val result = when {
            wake -> "Wake phrase '${app.localStore.triggerPhrase}' detected — " +
                "in Guardian Mode this starts Iris takeover. " +
                "(Test only: no alert sent.)"
            fuzzy != null || answer == VoiceAnswer.HELP ->
                "Help word detected" +
                    (fuzzy?.let { " (matched '$it')" } ?: "") +
                    " — Guardian Call would alert your circle. " +
                    "(Test only: no alert sent.)"
            answer == VoiceAnswer.SAFE ->
                "Safe answer detected — Guardian Call would stand down, no alert."
            answer == VoiceAnswer.STAND_DOWN ->
                "Stand-down phrase detected — an active alert would be cancelled."
            answer == VoiceAnswer.STATUS ->
                "Status question detected — Iris would speak the incident status."
            else -> "Heard, but no madad / help / bachao or safe phrase matched. " +
                "Speak closer, or switch the Hindi/English toggle and retry."
        }
        lastHeard = heard
        resultText = result
        prefs.edit()
            .putString("voice_last_heard", heard)
            .putString("voice_last_result", result)
            .apply()
    }

    fun startTest(lang: String = language, attemptsLeft: Int = 4) {
        if (!micOk) {
            errorReason = "Microphone permission is missing — enable it first."
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!recognitionAvailable) {
            errorReason = "This phone has no speech recognition service. " +
                "Enable/install the Google app voice typing, then test again. " +
                "Guardian Call buttons and Call 112 still work."
            return
        }
        errorReason = null
        helpDetected = false
        alternatives = emptyList()
        try {
            if (recognizerHolder.recognizer == null) {
                recognizerHolder.recognizer =
                    RecognizerFactory.create(context)
            }
            val recognizer = recognizerHolder.recognizer!!
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) {
                    listening = true
                    errorReason = null
                }
                override fun onBeginningOfSpeech() { listening = true }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    // Auto-retry in the other language: "madad" is missed by
                    // en-IN-only and "help" by hi-IN-only sessions. Up to 4
                    // alternating sessions before giving up (1.5.0 stopped
                    // after one "Nothing matched").
                    val retryable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (retryable && attemptsLeft > 1) {
                        val next = if (lang.startsWith("hi")) "en-IN" else "hi-IN"
                        errorReason = "Nothing matched in " +
                            (if (lang.startsWith("hi")) "Hindi" else "English") +
                            " — trying " +
                            (if (next.startsWith("hi")) "Hindi" else "English") +
                            "… say madad / help / bachao again."
                        Handler(Looper.getMainLooper()).postDelayed(
                            { startTest(next, attemptsLeft - 1) }, 700
                        )
                    } else {
                        listening = false
                        errorReason = speechErrorReason(error, lang)
                    }
                }
                override fun onResults(results: android.os.Bundle?) {
                    listening = false
                    val heard = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    if (heard.isEmpty()) {
                        errorReason = speechErrorReason(
                            SpeechRecognizer.ERROR_NO_MATCH, lang
                        )
                    } else {
                        evaluate(heard)
                    }
                }
                override fun onPartialResults(partialResults: android.os.Bundle?) {
                    val heard = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    if (heard.isNotEmpty()) {
                        lastHeard = heard.first()
                        // Fire early on a partial help word.
                        if (heard.any { fuzzyHelpWord(it) != null } ||
                            heard.any { WakePhrase.matches(it, app.localStore.triggerPhrase) }
                        ) evaluate(heard)
                    }
                }
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                putExtra(
                    "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                    arrayOf("hi-IN", "en-IN")
                )
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    2500L
                )
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 10)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say madad, help or bachao")
            }
            listening = true
            recognizer.startListening(intent)
        } catch (e: Exception) {
            listening = false
            errorReason = "Could not start listening: " +
                (e.message ?: e.javaClass.simpleName) +
                ". Check microphone permission and test again."
        }
    }

    SectionCard("Voice test · madad / help / bachao") {
        Text(
            "Check that SafeNet hears you before you need it. Say " +
                "'${app.localStore.triggerPhrase}', madad, help or bachao. " +
                "This is a test only — no alert is sent.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(
                when {
                    listening -> "Listening…"
                    micOk -> "Microphone ready"
                    else -> "Microphone off"
                },
                when {
                    listening -> Amber
                    micOk -> Mint
                    else -> Danger
                }
            )
            StatusChip(
                if (language.startsWith("hi")) "Hindi · हिंदी" else "English",
                Mint
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (language.startsWith("hi")) {
                Button(onClick = {}, modifier = Modifier.weight(1f)) {
                    Text("Hindi · हिंदी")
                }
            } else {
                OutlinedButton(
                    onClick = { setLanguage("hi-IN") },
                    modifier = Modifier.weight(1f)
                ) { Text("Hindi · हिंदी") }
            }
            if (language.startsWith("en")) {
                Button(onClick = {}, modifier = Modifier.weight(1f)) {
                    Text("English")
                }
            } else {
                OutlinedButton(
                    onClick = { setLanguage("en-IN") },
                    modifier = Modifier.weight(1f)
                ) { Text("English") }
            }
        }
        if (!recognitionAvailable) {
            Spacer(Modifier.height(8.dp))
            Text(
                "No speech recognition service found on this phone. Enable " +
                    "Google voice typing, then test again.",
                color = Danger, fontWeight = FontWeight.SemiBold
            )
        }
        if (!micOk) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Enable microphone")
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                if (listening) {
                    try {
                        recognizerHolder.recognizer?.cancel()
                    } catch (e: Exception) { /* not listening */ }
                    listening = false
                    resultText = "Listening stopped. Tap Test voice to try again."
                } else {
                    startTest()
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (listening) Danger else Teal
            ),
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Filled.Mic, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                if (listening) "Listening… tap to stop" else "Test voice",
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (listening) {
                CircularProgressIndicator(Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                "Listening status: " + when {
                    listening -> "listening now — say madad / help / bachao"
                    micOk -> "ready"
                    else -> "microphone permission needed"
                },
                fontWeight = FontWeight.SemiBold
            )
        }
        if (lastHeard.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Last heard: '$lastHeard'")
            if (alternatives.size > 1) {
                Text(
                    "Also heard: " + alternatives.drop(1).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = mutedColor()
                )
            }
        }
        if (resultText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                resultText,
                color = if (helpDetected) accentColor() else mutedColor(),
                fontWeight = FontWeight.SemiBold
            )
        }
        if (errorReason != null) {
            Spacer(Modifier.height(6.dp))
            Text("Voice error: ${errorReason!!}", color = Danger,
                fontWeight = FontWeight.SemiBold)
        }
        if (helpDetected && onAlertForReal != null) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    helpDetected = false
                    onAlertForReal()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Danger),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text("This is real — alert my circle now", fontWeight = FontWeight.Bold) }
        }
        if (backgroundVoice.first.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Background Guardian Mode voice: ${backgroundVoice.first}",
                fontWeight = FontWeight.SemiBold
            )
            if (backgroundVoice.second.isNotBlank()) {
                Text(
                    "Last heard by monitoring: '${backgroundVoice.second}'",
                    style = MaterialTheme.typography.bodySmall, color = mutedColor()
                )
            }
            if (backgroundVoice.third.isNotBlank()) {
                Text(
                    "Monitoring voice note: ${backgroundVoice.third}",
                    style = MaterialTheme.typography.bodySmall, color = mutedColor()
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Recognition uses this phone's speech service and may need " +
                "internet or a downloaded Hindi voice pack. If the test " +
                "fails, Guardian Call buttons, triple-tap SOS and Call 112 " +
                "still work.",
            style = MaterialTheme.typography.bodySmall, color = mutedColor()
        )
    }
}

// ---------------------------------------------------------------- guardians
@Composable
private fun GuardiansScreen(app: SafeNetApp, session: Session) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardians = remember { mutableStateListOf<Guardian>().apply { addAll(app.localStore.guardians()) } }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var relation by remember { mutableStateOf("") }
    var guardianConsent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenTitle(
            "Your circle",
            "Guardians are alerted in priority order. They see your location " +
                "only during an active journey or incident, after they accept."
        )
        if (notice != null) Text(notice!!, color = accentColor(), modifier = Modifier.padding(top = 8.dp))
        if (error != null) Text(error!!, color = Danger, modifier = Modifier.padding(top = 8.dp))

        SectionCard("Add guardian") {
            OutlinedTextField(name, { name = it }, label = { Text("Name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(phone, { phone = it }, label = { Text("Mobile number") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(relation, { relation = it },
                label = { Text("Relation (Mother, Friend…)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(guardianConsent, { guardianConsent = it })
                Text(SafetyPolicyLogic.GUARDIAN_CONSENT_TEXT,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (name.isBlank()) { error = "Enter guardian name."; return@Button }
                    if (!IncidentLogic.isValidIndianMobile(phone)) {
                        error = "Enter a valid 10-digit Indian mobile number."; return@Button
                    }
                    if (!SafetyPolicyLogic.canAddGuardian(
                            name, true, guardianConsent)) {
                        error = "Please confirm this guardian agreed to be added."
                        return@Button
                    }
                    error = null
                    val g = Guardian(
                        UUID.randomUUID().toString(), name.trim(),
                        IncidentLogic.normalizeIndianMobile(phone),
                        relation.ifBlank { "Guardian" }, guardians.size + 1, "invited")
                    app.localStore.saveGuardian(g)
                    guardians.clear(); guardians.addAll(app.localStore.guardians())
                    name = ""; phone = ""; relation = ""; guardianConsent = false
                    notice = if (app.localStore.guardians().any { it.id == g.id })
                        "Saved ✓ ${g.name} added to your circle on this phone."
                    else "Could not save guardian — please try again."
                    scope.launch {
                        val body = JSONObject()
                            .put("id", g.id).put("user_id", session.userId)
                            .put("guardian_name", g.name).put("guardian_phone", g.phone)
                            .put("relation", g.relation).put("priority", g.priority)
                            .put("status", "invited")
                        val r = app.supabase.insertRow("guardian_links", body)
                        if (r is ApiResult.Err) app.localStore.enqueue("guardian_link", body)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Filled.Add, null); Spacer(Modifier.size(8.dp)); Text("Add to circle")
            }
        }

        if (guardians.isEmpty()) {
            SectionCard("No guardians yet") {
                Text("Add at least 2–3 trusted people: family first, then a nearby friend.")
            }
        }
        guardians.forEach { g ->
            SectionCard("${g.priority}. ${g.name}") {
                Text("${g.relation} · ${g.phone}")
                Text("Status: ${g.status}" +
                    if (g.status == "invited") " — they accept by signing up with this number" else "")
                Row {
                    TextButton(onClick = { dial(context, g.phone) }) { Text("Call") }
                    TextButton(onClick = {
                        sendWhatsApp(context, g.phone,
                            "Hi ${g.name}, I added you to my SafeNet guardian circle. Please install SafeNet and sign up with this number to accept.")
                    }) { Text("Invite on WhatsApp") }
                    TextButton(onClick = {
                        app.localStore.removeGuardian(g.id)
                        guardians.clear(); guardians.addAll(app.localStore.guardians())
                        notice = "Saved ✓ ${g.name} removed from your circle."
                    }) {
                        Icon(Icons.Filled.Delete, null, tint = Danger)
                        Text("Remove", color = Danger)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- journey
@Composable
private fun JourneyScreen(app: SafeNetApp, session: Session) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var journey by remember { mutableStateOf(app.localStore.activeJourney()) }
    var destination by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("30") }
    var notice by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(journey?.id) {
        while (journey != null) {
            nowMs = System.currentTimeMillis()
            delay(30_000)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenTitle(
            "Safe Journey",
            "Tell SafeNet where you are going and by when. A visible " +
                "notification shows monitoring is on; you can stop it anytime."
        )
        if (notice != null) Text(notice!!, color = accentColor(), modifier = Modifier.padding(top = 8.dp))

        if (journey == null) {
            SectionCard("Start a journey") {
                OutlinedTextField(destination, { destination = it },
                    label = { Text("Destination (Home, College…)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(minutes, { minutes = it.filter { c -> c.isDigit() } },
                    label = { Text("Expected minutes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        val mins = minutes.toIntOrNull()
                        if (destination.isBlank() || mins == null || mins !in 1..1440) {
                            notice = "Enter destination and minutes (1–1440)."; return@Button
                        }
                        if (!hasLocationPermission(context)) {
                            notice = "Grant location permission on Home tab first."; return@Button
                        }
                        val j = Journey(UUID.randomUUID().toString(), destination.trim(), mins,
                            System.currentTimeMillis())
                        app.localStore.saveJourney(j)
                        app.localStore.journeyLastCheckInMs = 0L
                        app.localStore.journeyCheckInAlertedId = ""
                        journey = j
                        JourneyService.start(context, j.id, null,
                            "Journey to ${j.destination} · expected ${j.expectedMinutes} min")
                        notice = if (app.localStore.activeJourney()?.id == j.id)
                            "Saved ✓ Safe Journey started. Monitoring notification is visible."
                        else "Journey could not be saved — please try again."
                        scope.launch {
                            val body = JSONObject()
                                .put("id", j.id).put("user_id", session.userId)
                                .put("destination_label", j.destination)
                                .put("expected_minutes", j.expectedMinutes)
                                .put("status", "active")
                                .put("expected_arrival_at",
                                    java.time.Instant.ofEpochMilli(j.expectedArrivalMs).toString())
                            val r = app.supabase.insertRow("journeys", body)
                            if (r is ApiResult.Err) app.localStore.enqueue("journey", body)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    Icon(Icons.Filled.Route, null); Spacer(Modifier.size(8.dp))
                    Text("Start Safe Journey")
                }
            }
        } else {
            val j = journey!!
            val overdue = j.minutesOverdue(nowMs)
            val level = IncidentLogic.levelForOverdueJourney(overdue)
            SectionCard("Journey to ${j.destination}") {
                Text("Started ${fmtTime(j.startedAtMs)} · expected by ${fmtTime(j.expectedArrivalMs)}")
                if (overdue > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, tint = Danger)
                        Spacer(Modifier.size(8.dp))
                        Text("$overdue min overdue" +
                            (level?.let { " — escalation level ${it.label}" } ?: " — grace period"),
                            color = Danger, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Iris backend cron marks overdue journeys and escalates if you do not check in.")
                } else {
                    Text("${-overdue} min remaining. Stay safe.")
                }
                Text(
                    "Check-in: if expected time + 5 min passes with no check-in, " +
                        "Iris alerts your guardians automatically — even if you " +
                        "cannot touch the phone.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        app.localStore.journeyLastCheckInMs =
                            System.currentTimeMillis()
                        notice = "Checked in ✓ Guardians will not be alerted " +
                            "for this arrival time."
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("Check in — I am okay, running late") }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        app.localStore.saveJourney(null)
                        journey = null
                        JourneyService.stop(context)
                        notice = "Arrived safely. Journey closed, monitoring stopped."
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, null); Spacer(Modifier.size(8.dp))
                    Text("I reached safely")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        app.localStore.saveJourney(null)
                        journey = null
                        JourneyService.stop(context)
                        notice = "Journey cancelled. Monitoring stopped."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cancel journey") }
            }
        }

        val journeyFix = app.localStore.lastFix() ?: lastKnownFix(context)
        if (journeyFix != null) {
            SectionCard("Live map · your location") {
                SafeNetMap(
                    fix = journeyFix,
                    trail = app.localStore.trail(),
                    zones = app.localStore.zones(),
                    mapHeight = 300.dp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "You, your trail and safety zones. Download the area on " +
                        "Home once and this map keeps working offline.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        SectionCard("How escalation works") {
            Text("• 5 min overdue → L1 check-in\n• 15 min → L2 silent SOS to guardians\n• 30 min → L3 emergency\n• Unacknowledged incidents keep escalating to L4\n• You can always stand down with \"I am safe\".")
        }
    }
}

// ---------------------------------------------------------------- more

// ------------------------------------------------------- custom gestures
/**
 * Custom gesture settings (2.0.0): triple-tap handle, shake SOS,
 * volume-down double/long press, floating handle size/side/height,
 * practice mode (no alert), and HyperOS setup steps. OS restrictions
 * are stated honestly: SafeNet cannot enable accessibility/autostart
 * itself, and some OEMs block key events with screen fully off.
 */
@Composable
private fun GestureSettingsSection(app: SafeNetApp, onNotice: (String) -> Unit) {
    val context = LocalContext.current
    var triple by remember { mutableStateOf(app.localStore.gestureTripleTapEnabled) }
    var shake by remember { mutableStateOf(app.localStore.gestureShakeEnabled) }
    var volume by remember { mutableStateOf(app.localStore.gestureVolumeEnabled) }
    var handleSize by remember { mutableStateOf(app.localStore.handleSize) }
    var handleSide by remember { mutableStateOf(app.localStore.handleSide) }
    var handleHeight by remember { mutableStateOf(app.localStore.handleHeight) }
    var practiceLeft by remember { mutableIntStateOf(0) }
    var lastTest by remember { mutableStateOf(app.localStore.lastGestureTest) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            practiceLeft = ((app.localStore.gesturePracticeUntilMs -
                System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
            lastTest = app.localStore.lastGestureTest
        }
    }
    fun open(intent: Intent, fallback: String) {
        try { context.startActivity(intent) }
        catch (e: Exception) { onNotice(fallback) }
    }
    SectionCard("Custom gestures · your SOS shortcuts") {
        Text(
            "Configure how you call Iris without looking at the screen. " +
                "Practice mode first - it sends no alert.",
            style = MaterialTheme.typography.bodyMedium, color = mutedColor()
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Triple-tap floating handle", fontWeight = FontWeight.SemiBold)
                Text("Three quick taps on the SafeNet handle = immediate help. " +
                    "Needs SafeNet accessibility service ON.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Switch(triple, {
                triple = it; app.localStore.gestureTripleTapEnabled = it
                onNotice("Saved ✓ Triple-tap handle " + if (it) "ON." else "OFF (tap opens panel).")
            })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Shake SOS", fontWeight = FontWeight.SemiBold)
                Text("Shake phone hard 4 times while Guardian Mode monitoring " +
                    "is running. Iris checks on you first, so a false shake " +
                    "does not alert guardians.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Switch(shake, {
                shake = it; app.localStore.gestureShakeEnabled = it
                onNotice("Saved ✓ Shake SOS " + if (it)
                    "ON. Start Guardian Mode monitoring to arm it." else "OFF.")
            })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Volume-down button SOS", fontWeight = FontWeight.SemiBold)
                Text("Double press OR long press Volume Down = Guardian Call " +
                    "check. Single press still lowers volume normally. Needs " +
                    "SafeNet accessibility service ON. Honest limit: some " +
                    "HyperOS builds do not send button presses to apps while " +
                    "the screen is fully off - test it on your phone.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Switch(volume, {
                volume = it; app.localStore.gestureVolumeEnabled = it
                onNotice("Saved ✓ Volume-button SOS " + if (it)
                    "ON. Enable SafeNet in Accessibility settings too." else "OFF.")
            })
        }
        Spacer(Modifier.height(14.dp))
        Text("Floating handle", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("small" to "Small", "medium" to "Medium", "large" to "Large")
                .forEach { (v, label) ->
                    if (handleSize == v) Button(onClick = {},
                        modifier = Modifier.weight(1f).height(48.dp)) { Text(label, maxLines = 1) }
                    else OutlinedButton(onClick = {
                        handleSize = v; app.localStore.handleSize = v
                        onNotice("Saved ✓ Handle size $label (applies in a few seconds).")
                    }, modifier = Modifier.weight(1f).height(48.dp)) { Text(label, maxLines = 1) }
                }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("left" to "Left side", "right" to "Right side").forEach { (v, label) ->
                if (handleSide == v) Button(onClick = {},
                    modifier = Modifier.weight(1f).height(48.dp)) { Text(label, maxLines = 1) }
                else OutlinedButton(onClick = {
                    handleSide = v; app.localStore.handleSide = v
                    onNotice("Saved ✓ Handle on $label.")
                }, modifier = Modifier.weight(1f).height(48.dp)) { Text(label, maxLines = 1) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("low" to "Low", "middle" to "Middle", "high" to "High")
                .forEach { (v, label) ->
                    if (handleHeight == v) Button(onClick = {},
                        modifier = Modifier.weight(1f).height(48.dp)) { Text(label, maxLines = 1) }
                    else OutlinedButton(onClick = {
                        handleHeight = v; app.localStore.handleHeight = v
                        onNotice("Saved ✓ Handle height $label.")
                    }, modifier = Modifier.weight(1f).height(48.dp)) { Text(label, maxLines = 1) }
                }
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                app.localStore.gesturePracticeUntilMs =
                    System.currentTimeMillis() + 60_000
                app.localStore.lastGestureTest = ""
                onNotice("Practice ON for 60 seconds: triple-tap handle, " +
                    "shake, or volume-down double press. No alert will be sent.")
            },
            modifier = Modifier.fillMaxWidth().height(54.dp)
        ) {
            Text(if (practiceLeft > 0) "Practice running · ${practiceLeft}s left"
                else "▶ Practice gestures (60s, no alert)")
        }
        if (lastTest.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(lastTest, color = accentColor(), fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        Text("HyperOS / Xiaomi setup (do once)", fontWeight = FontWeight.SemiBold)
        Text(
            "1. Autostart: Settings → Apps → SafeNet → Autostart ON.\n" +
                "2. Battery: Settings → Apps → SafeNet → Battery saver → No restrictions.\n" +
                "3. Accessibility: Settings → Accessibility → SafeNet ON " +
                "(Play Protect may warn - this is your choice; SafeNet reads " +
                "no screen except WhatsApp Send with your consent).\n" +
                "4. Full-screen: Settings → Apps → SafeNet → Full-screen " +
                "notifications → Allow, and lock-screen notifications ON.\n" +
                "5. Recent apps: lock SafeNet in recents so HyperOS does not kill it.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                // MIUI/HyperOS autostart screen; fallback to app settings.
                try {
                    context.startActivity(Intent().setComponent(
                        android.content.ComponentName(
                            "com.miui.securitycenter",
                            "com.miui.permcenter.autostart.AutoStartManagementActivity"
                        )))
                } catch (e: Exception) {
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")),
                        "Open Settings → Apps → SafeNet → Autostart ON.")
                }
            }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text("Autostart", maxLines = 1)
            }
            OutlinedButton(onClick = {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                    "Open Settings → Accessibility → SafeNet.")
            }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text("Accessibility", maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")),
                    "Open Settings → Apps → SafeNet → Battery → No restrictions.")
            }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text("Battery", maxLines = 1)
            }
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= 34) {
                    open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:${context.packageName}")),
                        "Open Settings → Apps → SafeNet → Full-screen notifications.")
                } else onNotice("Full-screen alerts already allowed on this Android version.")
            }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text("Full-screen", maxLines = 1)
            }
        }
    }
}


// ---------------------------------------------------------------- watch center
/**
 * 3.3.0 Safety Status (was Watch Center) — readiness checklist,
 * disconnect + battery warnings, honest alert states, who-can-see
 * and one-tap Stop sharing, on top of 3.2.0 live HR/BP/SpO2,
 * motion, notification test, QR connect, honest Tier 0-3.
 */
@Composable
private fun WatchCenterScreen(app: SafeNetApp) {
    val context = LocalContext.current
    val logic = com.vaishnav.safenet.domain.WatchCenterLogic
    val watchStatus = remember { mutableStateOf(
        "Scan watches, or scan the watch QR code to connect.") }
    val watchDevices = remember {
        mutableStateOf<List<com.vaishnav.safenet.service.WatchDevice>>(
            emptyList()) }
    val liveServices = remember { mutableStateOf(
        app.localStore.watchLiveServicesCsv.split(",")
            .map { it.trim() }.filter { it.isNotEmpty() }.toSet()) }
    val connected = remember { mutableStateOf(false) }
    val bpmState = remember {
        mutableIntStateOf(app.localStore.watchHeartRateBpm) }
    val bpmAt = remember {
        mutableLongStateOf(app.localStore.watchHeartRateAtMs) }
    val bpmHistory = remember { mutableStateOf(
        com.vaishnav.safenet.domain.UniversalWatchLogic
            .decodeHistory(app.localStore.watchBpmHistoryCsv)) }
    val bpState = remember { mutableStateOf(
        app.localStore.watchBpSystolic to app.localStore.watchBpDiastolic) }
    val bpAt = remember { mutableLongStateOf(app.localStore.watchBpAtMs) }
    val spo2State = remember {
        mutableIntStateOf(app.localStore.watchSpo2Percent) }
    val spo2At = remember {
        mutableLongStateOf(app.localStore.watchSpo2AtMs) }
    val qrState = remember { mutableStateOf(
        logic.parseQrWatch(app.localStore.watchQrRaw)) }
    val motionSamples = remember { mutableStateOf<List<Float>>(emptyList()) }
    // 3.3.0 Safety Status state
    val safety = com.vaishnav.safenet.domain.SafetyStatusLogic
    val watchBattery = remember {
        mutableIntStateOf(app.localStore.watchBatteryPercent) }
    val disconnectAlertOn = remember {
        mutableStateOf(app.localStore.watchDisconnectAlertEnabled) }
    val sharingStopped = remember {
        mutableStateOf(app.localStore.statusSharingStopped) }
    val safetyNotice = remember { mutableStateOf("") }
    fun notifySafety(id: Int, title: String, text: String) {
        val nm = context.getSystemService(
            Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(android.app.NotificationChannel(
            "safety_status", "SafeNet safety status",
            NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Watch disconnect and battery warnings"
            enableVibration(true)
            // Secret on lock screen: neutral wording only.
            lockscreenVisibility =
                android.app.Notification.VISIBILITY_SECRET
        })
        nm.notify(id, android.app.Notification.Builder(
            context, "safety_status")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title).setContentText(text)
            .setStyle(android.app.Notification.BigTextStyle()
                .bigText(text))
            .setVisibility(android.app.Notification.VISIBILITY_SECRET)
            .setAutoCancel(true).build())
    }

    val ble = remember {
        com.vaishnav.safenet.service.UniversalWatchBle(context,
            onStatus = { msg ->
                watchStatus.value = msg
                connected.value = msg.startsWith("Connected") ||
                    msg.startsWith("Live vitals") ||
                    msg.startsWith("Vitals found")
            },
            onDevices = { watchDevices.value = it },
            onBpm = { bpm ->
                bpmState.intValue = bpm
                bpmAt.longValue = System.currentTimeMillis()
                val hist = (bpmHistory.value + bpm).takeLast(60)
                bpmHistory.value = hist
                app.localStore.watchHeartRateBpm = bpm
                app.localStore.watchHeartRateAtMs = bpmAt.longValue
                app.localStore.watchHeartRateSource = "Bluetooth live"
                app.localStore.watchBpmHistoryCsv =
                    com.vaishnav.safenet.domain.UniversalWatchLogic
                        .encodeHistory(hist)
            },
            onBp = { bp ->
                bpState.value = bp.systolic to bp.diastolic
                bpAt.longValue = System.currentTimeMillis()
                app.localStore.watchBpSystolic = bp.systolic
                app.localStore.watchBpDiastolic = bp.diastolic
                app.localStore.watchBpAtMs = bpAt.longValue
                bp.pulseBpm?.let { bpmState.intValue = it }
            },
            onSpo2 = { ox ->
                spo2State.intValue = ox.spo2Percent
                spo2At.longValue = System.currentTimeMillis()
                app.localStore.watchSpo2Percent = ox.spo2Percent
                app.localStore.watchSpo2AtMs = spo2At.longValue
                ox.pulseBpm?.let { bpmState.intValue = it }
            },
            onLiveServices = { services ->
                liveServices.value = services
                app.localStore.watchLiveServicesCsv =
                    services.joinToString(",")
            },
            onConnectionChanged = { isUp, userInitiated ->
                connected.value = isUp
                val nowMs = System.currentTimeMillis()
                if (isUp) {
                    app.localStore.watchLastConnectedAtMs = nowMs
                } else {
                    app.localStore.watchLastDisconnectedAtMs = nowMs
                    if (safety.shouldAlertDisconnect(
                            wasConnected = true,
                            userInitiated = userInitiated,
                            alertsEnabled = disconnectAlertOn.value,
                            nowMs = nowMs,
                            lastAlertAtMs =
                                app.localStore.watchDisconnectAlertAtMs)) {
                        app.localStore.watchDisconnectAlertAtMs = nowMs
                        val msg = safety.disconnectAlertText(
                            app.localStore.watchDeviceName)
                        safetyNotice.value = msg
                        notifySafety(3301,
                            safety.SECRET_NOTIFICATION_TITLE,
                            safety.SECRET_NOTIFICATION_TEXT)
                    }
                }
            },
            onWatchBattery = { pct ->
                val prev = watchBattery.intValue
                watchBattery.intValue = pct
                app.localStore.watchBatteryPercent = pct
                app.localStore.watchBatteryAtMs =
                    System.currentTimeMillis()
                if (safety.shouldWarnBattery(pct,
                        safety.batteryLevel(prev))) {
                    val msg = safety.batteryWarningText("Watch", pct)
                    safetyNotice.value = msg
                    notifySafety(3302,
                        safety.SECRET_NOTIFICATION_TITLE,
                        safety.SECRET_NOTIFICATION_TEXT)
                }
            })
    }
    DisposableEffect(Unit) { onDispose { ble.disconnect() } }

    // Phone motion (always available; watch motion only if exposed).
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE)
            as? android.hardware.SensorManager
        val accel = sm?.getDefaultSensor(
            android.hardware.Sensor.TYPE_ACCELEROMETER)
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(
                e: android.hardware.SensorEvent?) {
                val v = e?.values ?: return
                val mag = kotlin.math.sqrt(
                    v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                motionSamples.value =
                    (motionSamples.value + mag).takeLast(40)
            }
            override fun onAccuracyChanged(
                s: android.hardware.Sensor?, a: Int) {}
        }
        if (accel != null) sm.registerListener(listener, accel,
            android.hardware.SensorManager.SENSOR_DELAY_UI)
        onDispose { sm?.unregisterListener(listener) }
    }

    val blePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) ble.startScan()
        else watchStatus.value =
            "Nearby-devices/Bluetooth permission denied — allow it " +
            "to scan your watch, or use QR / Health Connect tiers."
    }
    fun scanWithPermission() {
        val perms = if (Build.VERSION.SDK_INT >= 31) arrayOf(
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT")
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(context, it) !=
                PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) ble.startScan()
        else blePermLauncher.launch(missing.toTypedArray())
    }

    // QR scan connect: watch pairing QR -> MAC direct BLE connect,
    // or watch-app link (NoiseFit etc.) to pair + enable mirroring.
    val qrLauncher = rememberLauncherForActivityResult(
        com.journeyapps.barcodescanner.ScanContract()) { result ->
        val contents = result?.contents
        if (contents.isNullOrBlank()) {
            watchStatus.value = "QR scan cancelled."
        } else {
            val parsed = logic.parseQrWatch(contents)
            qrState.value = parsed
            app.localStore.watchQrRaw = contents
            watchStatus.value = "QR read ✓ " +
                (parsed?.actionLabel ?: "Scan watches to connect.")
            parsed?.macAddress?.let { mac ->
                app.localStore.watchDeviceName =
                    parsed.deviceName ?: "QR watch"
                ble.connect(mac, parsed.deviceName ?: "QR watch")
            }
        }
    }

    val pairedNames = runCatching {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE)
            as android.bluetooth.BluetoothManager
        try { bm.adapter?.bondedDevices?.mapNotNull { it.name }
            ?: emptyList() } catch (e: SecurityException) { emptyList() }
    }.getOrDefault(emptyList())
    val now = System.currentTimeMillis()
    val tier = logic.tier(connected.value, liveServices.value,
        healthConnectSynced = app.localStore.watchHeartRateSource
            .contains("Health", ignoreCase = true),
        paired = pairedNames.isNotEmpty())

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Safety Status", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold)
        Text("Readiness first, honest states always. Any watch/band — " +
            "SafeNet uses whatever yours exposes. Phone alone is " +
            "still a complete safety system.",
            style = MaterialTheme.typography.bodyMedium,
            color = mutedColor())
        Spacer(Modifier.height(10.dp))


        // 3.3.0 readiness + battery + honest states + stop sharing
        val phoneBattery = remember {
            val bm = context.getSystemService(
                Context.BATTERY_SERVICE) as? android.os.BatteryManager
            bm?.getIntProperty(
                android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 } ?: -1
        }
        val guardiansNow = app.localStore.guardians()
        val activeIncident = app.localStore.incidents().firstOrNull {
            it.status != "stood_down" && it.status != "closed" }
        val readiness = safety.readiness(
            guardianCount = guardiansNow.size,
            monitoringArmed = app.localStore.guardianModeEnabled,
            phoneBatteryPercent = phoneBattery,
            watchConnected = connected.value,
            watchBatteryPercent = watchBattery.intValue,
            notificationsAllowed = NotificationManagerCompat
                .from(context).areNotificationsEnabled(),
            sharingStopped = sharingStopped.value)
        SectionCard("Readiness · ${readiness.readyCount}/" +
            "${readiness.checks.size}") {
            Text(readiness.headline, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            readiness.checks.forEach { check ->
                Text((if (check.ok) "✓ " else "• ") +
                    "${check.label}: ${check.detail}",
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (phoneBattery in 0..20 || watchBattery.intValue in 0..20) {
                Spacer(Modifier.height(6.dp))
                Text("⚠ " + listOfNotNull(
                    if (phoneBattery in 0..20)
                        safety.batteryWarningText("Phone", phoneBattery)
                    else null,
                    if (watchBattery.intValue in 0..20)
                        safety.batteryWarningText("Watch",
                            watchBattery.intValue) else null
                ).joinToString(" "),
                    fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment =
                androidx.compose.ui.Alignment.CenterVertically) {
                Text("Watch disconnect alert",
                    modifier = Modifier.weight(1f))
                Switch(disconnectAlertOn.value, { on ->
                    disconnectAlertOn.value = on
                    app.localStore.watchDisconnectAlertEnabled = on
                    safetyNotice.value = "Disconnect alert " +
                        if (on) "ON — warning only, never an " +
                            "emergency alert by itself."
                        else "OFF."
                })
            }
            if (safetyNotice.value.isNotBlank())
                Text(safetyNotice.value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold)
        }

        SectionCard("Alert status · honest states") {
            if (activeIncident == null) {
                Text("No active alert. Guardians see only: " +
                    "\"No active alert.\"",
                    style = MaterialTheme.typography.bodyMedium)
            } else {
                val records = app.localStore
                    .dispatchRecords(activeIncident.id)
                if (records.isEmpty())
                    Text("Alert active — Not sent yet (no dispatch " +
                        "records). Call 112 if in immediate danger.",
                        style = MaterialTheme.typography.bodyMedium)
                records.forEach { r ->
                    Text("${r.guardianName} · ${r.channel}: " +
                        safety.honestLabel(r.state,
                            System.currentTimeMillis() - r.atMs),
                        style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(safety.GUARDIAN_GUIDANCE,
                    style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(safety.whoCanSeeLine(
                guardiansNow.map { it.name },
                alertActive = activeIncident != null,
                sharingStopped = sharingStopped.value),
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            if (!sharingStopped.value) {
                Button(onClick = {
                    sharingStopped.value = true
                    app.localStore.statusSharingStopped = true
                    safetyNotice.value = safety.stopSharingLine(true)
                }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Stop sharing now") }
            } else {
                OutlinedButton(onClick = {
                    sharingStopped.value = false
                    app.localStore.statusSharingStopped = false
                    safetyNotice.value =
                        "Sharing resumed — guardians still see " +
                        "status only during an active alert."
                }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Resume sharing") }
            }
            Text(safety.stopSharingLine(sharingStopped.value),
                style = MaterialTheme.typography.bodySmall)
        }

        SectionCard("Connection · honest tier") {
            Text(logic.tierLabel(tier, liveServices.value),
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(watchStatus.value,
                style = MaterialTheme.typography.bodyMedium)
            Text("Paired: " + if (pairedNames.isEmpty())
                "no paired watch found — pair in Bluetooth / watch app first."
                else pairedNames.joinToString(", "),
                style = MaterialTheme.typography.bodySmall)
            if (app.localStore.watchDeviceName.isNotBlank())
                Text("Last watch: ${app.localStore.watchDeviceName}",
                    style = MaterialTheme.typography.bodySmall)
        }

        SectionCard("Live vitals · heartbeat, BP, SpO2") {
            Text(logic.vitalsLine(bpmState.intValue,
                bpState.value.first, bpState.value.second,
                spo2State.intValue),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            Text("Heart rate ${logic.ageLabel(bpmAt.longValue, now)} · " +
                "BP ${logic.ageLabel(bpAt.longValue, now)} · " +
                "SpO2 ${logic.ageLabel(spo2At.longValue, now)}",
                style = MaterialTheme.typography.bodySmall)
            val points = com.vaishnav.safenet.domain.UniversalWatchLogic
                .graphPoints(bpmHistory.value)
            if (points.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                    val stepX = size.width /
                        (points.size - 1).coerceAtLeast(1)
                    for (i in 1 until points.size) {
                        drawLine(color = Teal,
                            start = androidx.compose.ui.geometry.Offset(
                                (i - 1) * stepX,
                                size.height * (1f - points[i - 1])),
                            end = androidx.compose.ui.geometry.Offset(
                                i * stepX,
                                size.height * (1f - points[i])),
                            strokeWidth = 4f)
                    }
                }
                Text("Heart-rate graph · last ${points.size} readings. " +
                    "Iris combines heartbeat + motion — vitals alone " +
                    "never prove danger and never cancel an SOS.",
                    style = MaterialTheme.typography.bodySmall)
            } else {
                Text("No live graph yet. Open the heart-rate screen " +
                    "on your watch, keep it worn snugly, then Scan → " +
                    "Connect. If it stays empty, your watch is closed " +
                    "(Tier 2/3) — that is the watch's limit, shown " +
                    "honestly, not hidden.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(logic.motionLabel(motionSamples.value),
                fontWeight = FontWeight.SemiBold)
            val intensity = logic.motionIntensity(motionSamples.value)
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                drawRect(color = Teal.copy(alpha = 0.25f),
                    size = size)
                drawRect(color = Teal,
                    size = androidx.compose.ui.geometry.Size(
                        size.width * intensity, size.height))
            }
            Text("Phone motion sensor (watch motion only if your " +
                "watch exposes it). Iris uses motion + heartbeat " +
                "together for struggle/fall checks.",
                style = MaterialTheme.typography.bodySmall)
        }

        SectionCard("Connect watch") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scanWithPermission() },
                    modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Scan watches", maxLines = 1) }
                Button(onClick = {
                    qrLauncher.launch(
                        com.journeyapps.barcodescanner.ScanOptions()
                            .setDesiredBarcodeFormats(
                                com.journeyapps.barcodescanner
                                    .ScanOptions.QR_CODE)
                            .setPrompt("Scan watch pairing QR")
                            .setBeepEnabled(false)
                            .setOrientationLocked(false))
                }, modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Scan QR code", maxLines = 1) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                ble.stopScan("Scan stopped."); ble.disconnect()
                connected.value = false
                watchStatus.value = "Watch disconnected."
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Disconnect") }
            watchDevices.value.forEach { dev ->
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    app.localStore.watchDeviceName = dev.name
                    ble.connect(dev.address, dev.name)
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("Connect ${dev.name} (${dev.rssi} dBm)",
                        maxLines = 1)
                }
            }
            qrState.value?.let { qr ->
                Spacer(Modifier.height(8.dp))
                Text("QR: ${qr.actionLabel}",
                    style = MaterialTheme.typography.bodyMedium)
                qr.url?.let { url ->
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            .onFailure {
                                watchStatus.value =
                                    "Could not open watch link: $url" }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Open watch app link" +
                            (qr.watchAppHint?.let { " ($it)" } ?: ""),
                            maxLines = 1) }
                }
                Text("After pairing in the watch app, enable " +
                    "notifications for SafeNet there, come back and " +
                    "tap Scan watches.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        SectionCard("Notification mirror test") {
            Text("Sends a HIGH-priority alert like a real SafeNet " +
                "alert. If it does not reach the watch, open your " +
                "watch app (NoiseFit etc.) → Notifications → turn ON " +
                "SafeNet, and keep the watch connected. Call alerts " +
                "mirror only if call notifications are ON there too.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                val nm = context.getSystemService(
                    Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = android.app.NotificationChannel(
                    "watch_alert", "SafeNet watch alerts",
                    NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "High-priority SafeNet alerts " +
                        "mirrored to your watch"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 400, 200, 400)
                    lockscreenVisibility =
                        android.app.Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
                val openIntent = android.app.PendingIntent.getActivity(
                    context, 3201,
                    Intent(context, MainActivity::class.java),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_IMMUTABLE)
                nm.notify(3201,
                    android.app.Notification.Builder(context, "watch_alert")
                        .setSmallIcon(android.R.drawable.ic_dialog_alert)
                        .setContentTitle("SafeNet alert test")
                        .setContentText(
                            "If your watch shows/vibrates this, " +
                            "mirroring works ✓")
                        .setStyle(android.app.Notification.BigTextStyle()
                            .bigText("SafeNet high-priority alert test. " +
                                "Real SOS alerts use this channel so " +
                                "they reach your watch like calls do."))
                        .setCategory(
                            android.app.Notification.CATEGORY_ALARM)
                        .setVisibility(
                            android.app.Notification.VISIBILITY_PUBLIC)
                        .setVibrate(longArrayOf(0, 400, 200, 400))
                        .setContentIntent(openIntent)
                        .setAutoCancel(true)
                        .build())
                watchStatus.value = "High-priority test sent — check " +
                    "your watch now. No show = enable SafeNet in " +
                    "watch-app notifications."
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Send high-priority test to watch") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                val intents = listOf(
                    Intent("android.health.connect.action.HEALTH_CONNECT_SETTINGS"),
                    Intent("android.settings.HEALTH_CONNECT_SETTINGS"),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse(
                            "package:com.google.android.apps.healthdata")))
                val opened = intents.any { intent ->
                    runCatching { context.startActivity(intent); true }
                        .getOrDefault(false) }
                watchStatus.value = if (opened)
                    "Health Connect opened — allow SafeNet + check " +
                    "your watch app syncs heart rate there. Tier 2 " +
                    "is delayed, not live."
                else "Health Connect not available on this phone — " +
                    "live BLE / notification tiers still work."
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Health Connect fallback (Tier 2, delayed)") }
        }
        Spacer(Modifier.height(24.dp))
    }
}


@Composable
private fun MoreScreen(
    app: SafeNetApp,
    session: Session,
    onSignOut: () -> Unit,
    onAccessibilityChange: (Boolean, Boolean) -> Unit,
    themeMode: String = "system",
    onThemeModeChange: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var largeText by remember { mutableStateOf(app.localStore.largeText) }
    var highContrast by remember { mutableStateOf(app.localStore.highContrast) }
    var voiceConsent by remember { mutableStateOf(app.localStore.voiceTriggerConsent) }
    var alwaysListening by remember { mutableStateOf(app.localStore.alwaysListeningEnabled) }
    var autoEscalation by remember {
        mutableStateOf(app.localStore.autoEscalationChainEnabled) }
    var fallConsent by remember { mutableStateOf(app.localStore.fallDetectionConsent) }
    var silentRescue by remember { mutableStateOf(app.localStore.silentRescueEnabled) }
    var safePin by remember { mutableStateOf("") }
    var duressPin by remember { mutableStateOf("") }
    var triggerPhrase by remember { mutableStateOf(app.localStore.triggerPhrase) }
    var displayName by remember { mutableStateOf(app.localStore.displayName) }
    var notice by remember { mutableStateOf<String?>(null) }
    val zones = remember { mutableStateListOf<SafetyZone>().apply { addAll(app.localStore.zones()) } }
    var zoneName by remember { mutableStateOf("") }
    val notes = remember { mutableStateListOf<EvidenceNote>().apply { addAll(app.localStore.evidenceNotes()) } }
    var noteText by remember { mutableStateOf("") }
    val queueCount = remember { app.localStore.queue().size }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenTitle(
            "More",
            "Profile, permissions, safety zones, privacy and Iris control."
        )
        if (notice != null) Text(notice!!, color = accentColor(), modifier = Modifier.padding(top = 8.dp))

        SectionCard("Profile") {
            Text("Signed in as ${session.email ?: session.phone ?: session.userId}")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(displayName, { displayName = it }, label = { Text("Your name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                app.localStore.displayName = displayName.trim()
                notice = if (app.localStore.displayName == displayName.trim())
                    "Saved ✓ Profile name saved on this phone."
                else "Could not save profile — please try again."
                scope.launch {
                    val r = app.supabase.upsertProfile(displayName, session.phone)
                    notice = if (r is ApiResult.Ok) "Profile saved to backend."
                        else "Saved on phone. Backend sync pending (offline?)."
                }
            }) { Text("Save profile") }
        }

        PermissionsSetupSection(app, onOpenPrivacy = null)

        SectionCard("Safety zones") {
            Text("Home, college, hostel — SafeNet knows your safe places.")
            zones.forEach { z ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(z.name, fontWeight = FontWeight.SemiBold)
                        Text("%.5f, %.5f · ${z.radiusMeters} m".format(z.lat, z.lng),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(onClick = {
                        app.localStore.removeZone(z.id); zones.remove(z)
                    }) { Icon(Icons.Filled.Delete, contentDescription = "Delete zone") }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(zoneName, { zoneName = it }, label = { Text("Zone name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                val fix = lastKnownFix(context) ?: app.localStore.lastFix()
                if (zoneName.isBlank()) { notice = "Enter a zone name."; return@OutlinedButton }
                if (fix == null) { notice = "Location not available. Grant permission on Home tab."; return@OutlinedButton }
                val z = SafetyZone(UUID.randomUUID().toString(), zoneName.trim(), fix.lat, fix.lng, 200)
                app.localStore.saveZone(z)
                zones.clear(); zones.addAll(app.localStore.zones()); zoneName = ""
                notice = if (app.localStore.zones().any { it.id == z.id })
                    "Saved ✓ Zone \"${z.name}\" saved at your current location."
                else "Could not save zone — please try again."
                scope.launch {
                    val body = JSONObject().put("id", z.id).put("user_id", session.userId)
                        .put("name", z.name).put("latitude", z.lat).put("longitude", z.lng)
                        .put("radius_meters", z.radiusMeters)
                    val r = app.supabase.insertRow("safety_zones", body)
                    if (r is ApiResult.Err) app.localStore.enqueue("safety_zone", body)
                }
            }) { Text("Save current location as zone") }
        }

        SectionCard("Verified safe points") {
            Text("Police stations, hospitals and safe public places near you (OpenStreetMap). Institution-verified safe points come with campus pilots.")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                val fix = lastKnownFix(context) ?: app.localStore.lastFix()
                val uri = if (fix != null)
                    Uri.parse("geo:${fix.lat},${fix.lng}?q=police+station")
                else Uri.parse("geo:0,0?q=police+station")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }) { Text("Find police station near me") }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                val fix = lastKnownFix(context) ?: app.localStore.lastFix()
                val uri = if (fix != null)
                    Uri.parse("geo:${fix.lat},${fix.lng}?q=hospital")
                else Uri.parse("geo:0,0?q=hospital")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }) { Text("Find hospital near me") }
        }

        SectionCard("Evidence vault (on this phone)") {
            Text("Notes are stored only on this phone for now. Encrypted cloud evidence comes with the storage phase — do not rely on this as legal evidence storage yet.")
            notes.take(5).forEach { n ->
                Text("• ${n.text} (${fmtTime(n.atMs)})", modifier = Modifier.padding(vertical = 2.dp))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(noteText, { noteText = it }, label = { Text("Add a note") },
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                if (noteText.isBlank()) return@OutlinedButton
                app.localStore.addEvidenceNote(noteText.trim())
                notes.clear(); notes.addAll(app.localStore.evidenceNotes())
                noteText = ""; notice = "Saved ✓ Note saved on this phone."
            }) { Text("Save note") }
        }

        SectionCard("Privacy & voice trigger") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Mic, null, tint = accentColor())
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Voice trigger consent", fontWeight = FontWeight.SemiBold)
                    Text(SafetyPolicyLogic.VOICE_CONSENT_TEXT,
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(voiceConsent, {
                    voiceConsent = it; app.localStore.voiceTriggerConsent = it
                    notice = "Saved ✓ Voice trigger consent " +
                        if (it) "on." else "off."
                })
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Always wake listening", fontWeight = FontWeight.SemiBold)
                    Text("Off (recommended): wake phrase listens only during Safe Journey, so no mic green dot otherwise. On: listens whenever monitoring runs - green dot shows and battery use rises.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(alwaysListening, {
                    alwaysListening = it; app.localStore.alwaysListeningEnabled = it
                    notice = "Saved \u2713 Always wake listening " + if (it) "on - restart monitoring to apply." else "off - Journey only."
                })
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatic guardian call chain (ON by default)",
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        com.vaishnav.safenet.domain.GuardianEscalationLogic
                            .AUTO_CHAIN_WARNING,
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(autoEscalation, {
                    autoEscalation = it
                    app.localStore.autoEscalationChainEnabled = it
                    notice = "Saved ✓ Automatic escalation " +
                        if (it) "ON (30s timer, warning understood)."
                        else "OFF — manual Call next guardian default."
                })
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(triggerPhrase, { triggerPhrase = it },
                label = { Text("Trigger phrase") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                app.localStore.triggerPhrase = triggerPhrase.trim()
                notice = if (app.localStore.triggerPhrase == triggerPhrase.trim())
                    "Saved ✓ Trigger phrase saved. Restart monitoring below to apply it."
                else "Could not save trigger phrase — please try again."
            }) { Text("Save trigger phrase") }
            Text(
                "Wake-phrase honesty: listening uses this phone's speech " +
                    "recognition while the visible monitoring notification is on. " +
                    "2.0.1 never changes your phone volume or silences " +
                    "notifications. It prefers on-device recognition " +
                    "(no beep, offline) when your phone offers it, with " +
                    "longer, calmer listening sessions otherwise. " +
                    "It may still need internet on some phones, and HyperOS/other " +
                    "makers can stop background mic access when the screen locks " +
                    "unless Autostart + Unrestricted battery are allowed below. " +
                    "Only your wake phrase activates it; other speech is ignored. " +
                    "Call 112 and Guardian Call always remain available.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = accentColor())
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Fall detection consent", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Uses the accelerometer while monitoring is visibly on. " +
                            "A fall-like impact + stillness starts a 30-second " +
                            "'I am safe' countdown before alerting your circle. " +
                            "It is a heuristic, not a medical device.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Switch(fallConsent, {
                    fallConsent = it; app.localStore.fallDetectionConsent = it
                    notice = "Saved ✓ Fall detection consent " +
                        if (it) "on." else "off."
                })
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Silent Rescue (cannot speak)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Hard impact (>3g) + 20s stillness + no cancel alerts " +
                            "guardians automatically. Struggle-like movement " +
                            "starts a Guardian check; silence escalates. " +
                            "Runs only while monitoring is visibly on.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(silentRescue, {
                    silentRescue = it; app.localStore.silentRescueEnabled = it
                    notice = "Saved ✓ Silent Rescue " + if (it) "on." else "off."
                })
            }
            Spacer(Modifier.height(10.dp))
            Text("Stand-down PIN + duress PIN", fontWeight = FontWeight.SemiBold)
            Text(
                "Safe PIN really cancels an alert. Duress PIN looks like it " +
                    "cancels — screen says stood down — but the alert secretly " +
                    "stays active and guardians keep being contacted. Use it if " +
                    "someone forces you to cancel. PINs are stored hashed only.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(safePin, { safePin = it.filter { c -> c.isDigit() }.take(8) },
                label = { Text("Safe PIN (4-8 digits)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(duressPin, { duressPin = it.filter { c -> c.isDigit() }.take(8) },
                label = { Text("Duress PIN (different)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                val logic = com.vaishnav.safenet.domain.DuressPinLogic
                notice = when {
                    !logic.isValidPin(safePin) || !logic.isValidPin(duressPin) ->
                        "Both PINs must be 4-8 digits."
                    safePin == duressPin -> "Duress PIN must be different from safe PIN."
                    else -> {
                        app.localStore.safePinHash = logic.hash(safePin)
                        app.localStore.duressPinHash = logic.hash(duressPin)
                        safePin = ""; duressPin = ""
                        "Saved ✓ PINs set. Memorise both — duress PIN is your secret cancel."
                    }
                }
            }) { Text("Save PINs") }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (!fallConsent && !voiceConsent && !silentRescue) {
                        notice = "Turn on fall detection, voice trigger and/or Silent Rescue first."
                        return@Button
                    }
                    if (!hasLocationPermission(context)) {
                        notice = "Grant location permission on the Home tab first " +
                            "(monitoring runs as a visible location service)."
                        return@Button
                    }
                    JourneyService.startMonitoring(context)
                    notice = "Monitoring started — check the notification. " +
                        "It shows exactly what is on, with a Stop action."
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Start fall / wake-phrase monitoring") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    JourneyService.stop(context)
                    notice = "Monitoring stopped."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Stop monitoring") }
            Text(
                com.vaishnav.safenet.domain.TriggerLogic.statusLine(
                    app.localStore.takeoverIncidentId.isNotBlank(), false),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp))
            if (app.localStore.lastAutoTrigger.isNotBlank()) {
                Text(
                    app.localStore.lastAutoTrigger,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, tint = accentColor())
                Spacer(Modifier.size(8.dp))
                Text("Guardians see location only during active journey/incident. Every backend access is audit-logged. Location is never sold or used for ads.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }

        GestureSettingsSection(app) { notice = it }

        // ---- Discreet mode + tutorial + offline map pack (1.7.0) ----
        var discreet by remember { mutableStateOf(app.localStore.discreetMode) }
        var reassuranceVoice by remember {
            mutableStateOf(app.localStore.reassuranceVoiceEnabled) }
        SectionCard("Discreet / silent mode") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Discreet mode (recommended ON)", fontWeight = FontWeight.SemiBold)
                    Text("Iris will not speak loudly during Guardian Call/incident. " +
                        "Text + vibration only, so a nearby attacker does not hear commands.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(discreet, {
                    discreet = it; app.localStore.discreetMode = it
                    notice = "Saved ✓ Discreet mode " + if (it) "ON (silent)." else "OFF."
                })
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Reassurance voice", fontWeight = FontWeight.SemiBold)
                    Text("⚠ Warning: Iris speaks aloud: \"${DiscreetLogic.REASSURANCE_TEXT}\" " +
                        "Only turn on if hearing a voice is safe. Works only when " +
                        "discreet mode is OFF.", style = MaterialTheme.typography.bodyMedium)
                }
                Switch(reassuranceVoice, {
                    reassuranceVoice = it; app.localStore.reassuranceVoiceEnabled = it
                    notice = "Saved ✓ Reassurance voice " + if (it) "ON." else "OFF."
                })
            }
        }
        var replayTutorial by remember { mutableStateOf(false) }
        if (replayTutorial) InteractiveTutorialDialog(app) { replayTutorial = false }
        SectionCard("Interactive tutorial") {
            Text("Guided practice like a game: Home, map, silent Guardian " +
                "Call, triple tap, your voice, circle, journey, discreet " +
                "mode, reassurance and offline map. Practice sends no alert.")
            Spacer(Modifier.height(8.dp))
            Button(onClick = { replayTutorial = true },
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("▶ Start interactive tutorial") }
        }
        VoiceEnrollmentSection(app) { notice = it }
        WhatsAppAutoSection(app) { notice = it }
        SectionCard("Child Mode · parent control") {
            var childMode by remember {
                mutableStateOf(app.localStore.childModeEnabled) }
            Text(com.vaishnav.safenet.domain.ChildModeLogic.EXPLAINER,
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Child Mode", fontWeight = FontWeight.SemiBold)
                    Text(if (childMode)
                        "ON — visible monitoring, parents first, Iris alerts earlier."
                        else "OFF — Women Mode: control stays with her.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(childMode, { on ->
                    childMode = on
                    app.localStore.childModeEnabled = on
                    if (on) {
                        // Parent-control defaults: chain + rescue forced on.
                        app.localStore.autoEscalationChainEnabled = true
                        autoEscalation = true
                        app.localStore.silentRescueEnabled = true
                        silentRescue = true
                        app.localStore.fallDetectionConsent = true
                        fallConsent = true
                    }
                    notice = "Saved ✓ Child Mode " +
                        if (on) "ON (parent control)." else "OFF (Women Mode)."
                })
            }
        }
        SectionCard("Safety Status") {
            Text("Readiness, watch connection, live heartbeat/BP/SpO2, " +
                "motion, QR connect, disconnect/battery warnings and " +
                "honest alert states live in the Safety tab below.",
                style = MaterialTheme.typography.bodyMedium)
        }
        SectionCard("Offline map pack · Drive / Google Maps") {
            Text("No map billing: SafeNet map is free (OSM/CARTO). Save the " +
                "downloaded area as a zip pack to Drive, import it on another " +
                "phone, or open location in Google Maps.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            val importLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) scope.launch {
                    notice = runCatching {
                        val st = context.contentResolver.openInputStream(uri)?.use {
                            TileCache(context).importPack(it) }
                        "Imported ✓ Offline map now ${st?.tileCount ?: 0} tiles."
                    }.getOrElse { "Import failed: ${it.message}" }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch {
                        val file = TileCache(context).exportPack()
                        if (file == null) {
                            notice = "Download offline map on Home first, then export."
                        } else runCatching {
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                context, "com.vaishnav.safenet.fileprovider", file)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/zip"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(
                                send, "Save SafeNet offline map pack (Drive)"))
                        }.onFailure { notice = "Export failed: ${it.message}" }
                    }
                }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Export pack to Drive", maxLines = 1) }
                OutlinedButton(onClick = {
                    importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Import pack", maxLines = 1) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                val fix = lastKnownFix(context) ?: app.localStore.lastFix()
                if (fix == null) notice = "Location not available yet."
                else runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse(DiscreetLogic.googleMapsDirectionsUrl(fix.lat, fix.lng))))
                }.onFailure { notice = "Google Maps could not be opened." }
            }, modifier = Modifier.fillMaxWidth()) { Text("Open my location in Google Maps") }
        }

        TestCenterSection(app, themeMode)

        SectionCard("Evidence / incident export") {
            Text(
                "Share or copy a text summary of the latest incident, " +
                    "last location and guardian dispatch steps — useful " +
                    "for mentor demo or reporting. Nothing is sent " +
                    "automatically; you choose where it goes.",
                style = MaterialTheme.typography.bodySmall, color = mutedColor()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val latest = app.localStore.incidents().firstOrNull()
                        val text = EvidenceExportLogic.summary(
                            latest,
                            app.localStore.lastFix(),
                            latest?.let { app.localStore.dispatchRecords(it.id) }
                                ?: emptyList(),
                            app.localStore.displayName
                        )
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "SafeNet incident summary")
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(send, "Share SafeNet summary")
                            )
                        }.onFailure { notice = "No app found to share with." }
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) { Text("Share summary", maxLines = 1) }
                OutlinedButton(
                    onClick = {
                        val latest = app.localStore.incidents().firstOrNull()
                        val text = EvidenceExportLogic.summary(
                            latest,
                            app.localStore.lastFix(),
                            latest?.let { app.localStore.dispatchRecords(it.id) }
                                ?: emptyList(),
                            app.localStore.displayName
                        )
                        val clipboard = context.getSystemService(
                            Context.CLIPBOARD_SERVICE
                        ) as? android.content.ClipboardManager
                        clipboard?.setPrimaryClip(
                            android.content.ClipData.newPlainText(
                                "SafeNet incident summary", text
                            )
                        )
                        notice = "Copied ✓ Incident summary copied."
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) { Text("Copy summary", maxLines = 1) }
            }
        }

        VoiceTestSection(app, onAlertForReal = null)

        SectionCard("Iris control panel") {
            Text("Iris heads the SafeNet control center: incident queue, overdue journeys, escalation timers, guardian acknowledgements, suspicious access watch and audit logs.")
            Spacer(Modifier.height(6.dp))
            Text("Status: backend database + overdue-journey cron are live. Iris monitor Edge Function, push alerts and employee access controls are the next backend phase — this screen will show live control-center status then.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Text("Offline queue on this phone: $queueCount action(s) waiting to sync.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                scope.launch {
                    val queued = app.localStore.queue()
                    var done = 0
                    val remaining = mutableListOf<com.vaishnav.safenet.data.QueuedAction>()
                    for (q in queued) {
                        val table = when (q.kind) {
                            "incident" -> "incidents"
                            "journey" -> "journeys"
                            "guardian_link" -> "guardian_links"
                            "safety_zone" -> "safety_zones"
                            "location_point" -> "location_points"
                            "dispatch_event" -> "incident_events"
                            else -> null
                        }
                        if (table == null) { remaining += q; continue }
                        val r = app.supabase.insertRow(table, JSONObject(q.payloadJson))
                        if (r is ApiResult.Ok) done++ else remaining += q.copy(attempts = q.attempts + 1)
                    }
                    app.localStore.writeQueue(remaining)
                    notice = "Sync finished: $done sent, ${remaining.size} still queued."
                }
            }) { Text("Sync offline queue now") }
        }

        SectionCard("Appearance") {
            Text(
                "Choose how SafeNet looks. Saved on this phone and applied " +
                    "to the whole app, including map cards.",
                style = MaterialTheme.typography.bodyMedium, color = mutedColor()
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("light" to "Light", "dark" to "Dark", "system" to "System")
                    .forEach { (mode, label) ->
                        if (themeMode == mode) {
                            Button(
                                onClick = { onThemeModeChange(mode) },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text(label, maxLines = 1, fontSize = 14.sp) }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    onThemeModeChange(mode)
                                    notice = "Appearance saved: $label theme."
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text(label, maxLines = 1, fontSize = 14.sp) }
                        }
                    }
            }
        }

        SectionCard("Accessibility") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Large text", Modifier.weight(1f))
                Switch(largeText, { largeText = it; onAccessibilityChange(it, highContrast) })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("High contrast", Modifier.weight(1f))
                Switch(highContrast, { highContrast = it; onAccessibilityChange(largeText, it) })
            }
        }

        SectionCard("App update") {
            Text("SafeNet ${AppVersion.VERSION_NAME} (build ${AppVersion.VERSION_CODE})")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                notice = "Checking for updates…"
                scope.launch {
                    val info = UpdateChecker.check()
                    notice = when {
                        info == null ->
                            "Could not check for updates (offline?). You are on ${AppVersion.VERSION_NAME}."
                        info.isNewerThanCurrent ->
                            "Update ${info.versionName} is available: ${info.changelog}"
                        else -> "You are on the latest version (${AppVersion.VERSION_NAME})."
                    }
                    if (info != null && info.isNewerThanCurrent) {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl))
                        )
                    }
                }
            }) { Text("Check for updates") }
        }

        SectionCard("Privacy summary") {
            SafetyPolicyLogic.PRIVACY_SUMMARY.forEach { line ->
                Text("• $line", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 3.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(SafetyPolicyLogic.EMERGENCY_DISCLAIMER,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold)
        }

        var confirmDeleteAll by remember { mutableStateOf(false) }
        if (confirmDeleteAll) {
            AlertDialog(
                onDismissRequest = { confirmDeleteAll = false },
                title = { Text("Delete all SafeNet data?") },
                text = { Text("This permanently erases guardians, journeys, " +
                    "incidents, location, voice profile, notes and settings " +
                    "from this phone, stops monitoring and signs you out. " +
                    "This cannot be undone.") },
                confirmButton = {
                    Button(onClick = {
                        confirmDeleteAll = false
                        JourneyService.stop(context)
                        val wiped = app.localStore.deleteAllData()
                        app.sessionStore.clear()
                        notice = if (wiped) "All SafeNet data deleted from this phone."
                            else "Delete failed — please try again."
                        onSignOut()
                    }, colors = ButtonDefaults.buttonColors(
                        containerColor = Danger)) { Text("Delete all data") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteAll = false }) {
                        Text("Cancel") }
                }
            )
        }
        SectionCard("Delete all data", accent = Danger) {
            Text("Erase everything SafeNet stored on this phone and sign out.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { confirmDeleteAll = true },
                modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = Danger)
                Spacer(Modifier.width(8.dp))
                Text("Delete all data", color = Danger, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Sign out")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "SafeNet v${AppVersion.VERSION_NAME} · Your voice. Your safety. Help on the way.\n" + SafetyPolicyLogic.EMERGENCY_DISCLAIMER,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(24.dp))
    }
}

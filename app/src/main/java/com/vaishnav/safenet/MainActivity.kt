package com.vaishnav.safenet

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.AppVersion
import com.vaishnav.safenet.domain.IncidentLogic
import com.vaishnav.safenet.domain.UpdateInfo
import com.vaishnav.safenet.service.JourneyService
import com.vaishnav.safenet.ui.Danger
import com.vaishnav.safenet.ui.SafeNetMap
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
        handleIntent(intent)
        val app = application as SafeNetApp
        setContent {
            var largeText by remember { mutableStateOf(app.localStore.largeText) }
            var highContrast by remember { mutableStateOf(app.localStore.highContrast) }
            SafeNetTheme(largeText = largeText, highContrast = highContrast) {
                SafeNetRoot(
                    app = app,
                    deepLinkSession = deepLinkSession,
                    deepLinkError = deepLinkError,
                    onAccessibilityChange = { lt, hc ->
                        largeText = lt; highContrast = hc
                        app.localStore.largeText = lt; app.localStore.highContrast = hc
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

private enum class Tab { HOME, GUARDIANS, JOURNEY, MORE }

@Composable
private fun SafeNetRoot(
    app: SafeNetApp,
    deepLinkSession: Session?,
    deepLinkError: String?,
    onAccessibilityChange: (Boolean, Boolean) -> Unit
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
            onAccessibilityChange = onAccessibilityChange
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
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(190.dp).scale(ring).alpha(0.35f * alpha)
                .border(2.dp, Teal, CircleShape)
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
        if (message != null) Text(message, color = Teal, textAlign = TextAlign.Center)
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
    onAccessibilityChange: (Boolean, Boolean) -> Unit
) {
    var tab by remember { mutableStateOf(Tab.HOME) }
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
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SafeNet", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { dial(app, "112") }) {
                        Icon(Icons.Filled.Call, contentDescription = "Call 112", tint = Danger)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == Tab.HOME, { tab = Tab.HOME },
                    icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Home") })
                NavigationBarItem(tab == Tab.GUARDIANS, { tab = Tab.GUARDIANS },
                    icon = { Icon(Icons.Filled.Groups, null) }, label = { Text("Guardians") })
                NavigationBarItem(tab == Tab.JOURNEY, { tab = Tab.JOURNEY },
                    icon = { Icon(Icons.Filled.Route, null) }, label = { Text("Journey") })
                NavigationBarItem(tab == Tab.MORE, { tab = Tab.MORE },
                    icon = { Icon(Icons.Filled.Menu, null) }, label = { Text("More") })
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                Tab.HOME -> HomeScreen(app, session)
                Tab.GUARDIANS -> GuardiansScreen(app, session)
                Tab.JOURNEY -> JourneyScreen(app, session)
                Tab.MORE -> MoreScreen(app, session, onSignOut, onAccessibilityChange)
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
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
    } catch (e: SecurityException) { null }
    return loc?.let { LocationFix(it.latitude, it.longitude, it.accuracy, it.time) }
}

// ---------------------------------------------------------------- home
@Composable
private fun HomeScreen(app: SafeNetApp, session: Session) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fix by remember { mutableStateOf(app.localStore.lastFix() ?: lastKnownFix(context)) }
    var status by remember { mutableStateOf<String?>(null) }
    val guardians = remember { mutableStateListOf<Guardian>().apply { addAll(app.localStore.guardians()) } }
    val incidents = remember { mutableStateListOf<Incident>().apply { addAll(app.localStore.incidents()) } }
    var activeIncident by remember {
        mutableStateOf(incidents.firstOrNull { it.status != "stood_down" && it.status != "closed" })
    }
    var guardianCallRunning by remember { mutableStateOf(false) }
    val dispatchRecords = remember { mutableStateListOf<DispatchRecord>() }
    var fallDeadlineMs by remember { mutableStateOf(app.localStore.pendingFallDeadlineMs) }
    var autoTrigger by remember { mutableStateOf(app.localStore.lastAutoTrigger) }
    var tileMessage by remember { mutableStateOf<String?>(null) }
    var tileBusy by remember { mutableStateOf(false) }
    val tileCache = remember { TileCache(context) }
    var tileStatus by remember { mutableStateOf(tileCache.status()) }

    // Pick up fall-countdown / wake-phrase incidents created by the service.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            fallDeadlineMs = app.localStore.pendingFallDeadlineMs
            autoTrigger = app.localStore.lastAutoTrigger
            app.localStore.lastFix()?.let { if (it.atMs > (fix?.atMs ?: 0L)) fix = it }
            val latest = app.localStore.incidents()
            if (latest.size != incidents.size || latest.firstOrNull()?.id != incidents.firstOrNull()?.id) {
                incidents.clear(); incidents.addAll(latest)
                activeIncident = latest.firstOrNull {
                    it.status != "stood_down" && it.status != "closed"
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
        // Local first (offline-safe): incident + timeline + Iris dispatch plan.
        val (incident, dispatch) = IncidentCreator.createLocal(app, level, trigger, note)
        incidents.add(0, incident)
        activeIncident = incident
        dispatchRecords.clear(); dispatchRecords.addAll(dispatch)
        JourneyService.start(context, app.localStore.activeJourney()?.id, incident.id,
            "Incident ${level.label} active")
        scope.launch { IncidentCreator.sync(app, incident, dispatch, note) }
        status = "Incident started: ${level.label}. Iris dispatch queued below."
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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        val name = app.localStore.displayName.ifBlank { session.email ?: session.phone ?: "friend" }
        Text("Namaste, $name", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            if (activeIncident != null) "Incident active — ${IncidentLevel.fromValue(activeIncident!!.level).label}"
            else if (app.localStore.activeJourney() != null) "Safe Journey is being monitored."
            else "You are protected. Your circle is one voice away."
        )
        if (status != null) {
            Spacer(Modifier.height(8.dp))
            Text(status!!, color = Teal)
        }

        if (fallDeadlineMs > System.currentTimeMillis()) {
            SectionCard("Possible fall detected") {
                Text(
                    "SafeNet felt a fall-like impact and then stillness. " +
                        "Tap 'I am safe' now, or an L3 incident alerts your circle " +
                        "when the 30-second countdown ends.",
                    color = Danger, fontWeight = FontWeight.SemiBold
                )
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

        SectionCard("Your location") {
            if (fix != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, null, tint = Teal)
                    Spacer(Modifier.size(8.dp))
                    Text("%.5f, %.5f  (±%.0f m)\nUpdated %s".format(
                        fix!!.lat, fix!!.lng, fix!!.accuracyMeters, fmtTime(fix!!.atMs)))
                }
                Spacer(Modifier.height(8.dp))
                SafeNetMap(
                    fix = fix!!,
                    trail = app.localStore.trail(),
                    zones = app.localStore.zones()
                )
                Text(
                    "OpenStreetMap: you, your trail and safety zones. " +
                        "Download this area once and the map keeps working offline.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Offline tiles: ${tileStatus.tileCount} cached " +
                        "(${"%.1f".format(tileStatus.megabytes)} MB, limit 25 MB)",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (tileMessage != null) Text(tileMessage!!, color = Teal)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            tileBusy = true; tileMessage = "Downloading map area around you…"
                            scope.launch {
                                val r = tileCache.downloadCurrentArea(fix!!.lat, fix!!.lng)
                                tileStatus = r.status
                                tileMessage = r.message
                                tileBusy = false
                            }
                        },
                        enabled = !tileBusy
                    ) {
                        if (tileBusy) CircularProgressIndicator(Modifier.size(18.dp))
                        else Text("Download current area")
                    }
                    OutlinedButton(
                        onClick = {
                            tileStatus = tileCache.clear()
                            tileMessage = "Offline map tiles cleared."
                        },
                        enabled = !tileBusy && tileStatus.tileCount > 0
                    ) { Text("Clear") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    val uri = Uri.parse("geo:${fix!!.lat},${fix!!.lng}?q=${fix!!.lat},${fix!!.lng}(My location)")
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                }) { Text("Open in Maps") }
            } else {
                Text("Location not available yet. Grant permission so guardians can find you during a journey or incident.")
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { requestPermissions() }) { Text("Grant location, mic & notification permission") }
        }

        SectionCard("Guardian Call") {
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
                                    Text("Answered")
                                }
                            }
                        }
                    }
                }
                Text(
                    "Iris auto-call is queued but the telephony provider is not " +
                        "connected yet — no automatic call has been placed. Use the " +
                        "fallback buttons below; 'No answer' moves Iris to the next guardian.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                Text("Alert your guardians now (opens SMS/WhatsApp with your location):")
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
                if (guardians.isEmpty()) Text("No guardians added yet. Add them in the Guardians tab.", color = Danger)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { standDown("User confirmed safe") },
                    modifier = Modifier.fillMaxWidth()) {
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

        SectionCard("Recent incidents") {
            if (incidents.isEmpty()) Text("No incidents yet. Stay safe.")
            incidents.take(5).forEach { inc ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text("${IncidentLevel.fromValue(inc.level).label} · ${inc.status}",
                        fontWeight = FontWeight.SemiBold)
                    Text("${fmtTime(inc.startedAtMs)} · ${inc.triggerType}" +
                        (inc.standDownReason?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium)
                    app.localStore.timeline(inc.id).takeLast(3).forEach { ev ->
                        Text("• ${ev.message} (${fmtTime(ev.atMs)})",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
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

// ---------------------------------------------------------------- guardians
@Composable
private fun GuardiansScreen(app: SafeNetApp, session: Session) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardians = remember { mutableStateListOf<Guardian>().apply { addAll(app.localStore.guardians()) } }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var relation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Your guardian circle", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Guardians are alerted in priority order. They see your location only during an active journey or incident, after they accept.")
        if (notice != null) Text(notice!!, color = Teal, modifier = Modifier.padding(top = 8.dp))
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
            Button(
                onClick = {
                    if (name.isBlank()) { error = "Enter guardian name."; return@Button }
                    if (!IncidentLogic.isValidIndianMobile(phone)) {
                        error = "Enter a valid 10-digit Indian mobile number."; return@Button
                    }
                    error = null
                    val g = Guardian(
                        UUID.randomUUID().toString(), name.trim(),
                        IncidentLogic.normalizeIndianMobile(phone),
                        relation.ifBlank { "Guardian" }, guardians.size + 1, "invited")
                    app.localStore.saveGuardian(g)
                    guardians.add(g)
                    name = ""; phone = ""; relation = ""
                    notice = "${g.name} added locally. Invite syncs to backend when online."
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
                        guardians.remove(g)
                        notice = "${g.name} removed from your circle on this phone."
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
        Text("Safe Journey", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Tell SafeNet where you are going and by when. A visible notification shows monitoring is on; you can stop it anytime.")
        if (notice != null) Text(notice!!, color = Teal, modifier = Modifier.padding(top = 8.dp))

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
                        journey = j
                        JourneyService.start(context, j.id, null,
                            "Journey to ${j.destination} · expected ${j.expectedMinutes} min")
                        notice = "Safe Journey started. Monitoring notification is visible."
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

        SectionCard("How escalation works") {
            Text("• 5 min overdue → L1 check-in\n• 15 min → L2 silent SOS to guardians\n• 30 min → L3 emergency\n• Unacknowledged incidents keep escalating to L4\n• You can always stand down with \"I am safe\".")
        }
    }
}

// ---------------------------------------------------------------- more
@Composable
private fun MoreScreen(
    app: SafeNetApp,
    session: Session,
    onSignOut: () -> Unit,
    onAccessibilityChange: (Boolean, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var largeText by remember { mutableStateOf(app.localStore.largeText) }
    var highContrast by remember { mutableStateOf(app.localStore.highContrast) }
    var voiceConsent by remember { mutableStateOf(app.localStore.voiceTriggerConsent) }
    var fallConsent by remember { mutableStateOf(app.localStore.fallDetectionConsent) }
    var triggerPhrase by remember { mutableStateOf(app.localStore.triggerPhrase) }
    var displayName by remember { mutableStateOf(app.localStore.displayName) }
    var notice by remember { mutableStateOf<String?>(null) }
    val zones = remember { mutableStateListOf<SafetyZone>().apply { addAll(app.localStore.zones()) } }
    var zoneName by remember { mutableStateOf("") }
    val notes = remember { mutableStateListOf<EvidenceNote>().apply { addAll(app.localStore.evidenceNotes()) } }
    var noteText by remember { mutableStateOf("") }
    val queueCount = remember { app.localStore.queue().size }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("More", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (notice != null) Text(notice!!, color = Teal, modifier = Modifier.padding(top = 8.dp))

        SectionCard("Profile") {
            Text("Signed in as ${session.email ?: session.phone ?: session.userId}")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(displayName, { displayName = it }, label = { Text("Your name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                app.localStore.displayName = displayName
                scope.launch {
                    val r = app.supabase.upsertProfile(displayName, session.phone)
                    notice = if (r is ApiResult.Ok) "Profile saved to backend."
                        else "Saved on phone. Backend sync pending (offline?)."
                }
            }) { Text("Save profile") }
        }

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
                app.localStore.saveZone(z); zones.add(z); zoneName = ""
                notice = "Zone \"${z.name}\" saved at your current location."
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
                noteText = ""; notice = "Note saved on this phone."
            }) { Text("Save note") }
        }

        SectionCard("Privacy & voice trigger") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Mic, null, tint = Teal)
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Voice trigger consent", fontWeight = FontWeight.SemiBold)
                    Text("Allow SafeNet to listen for your trigger phrase. Listening only runs while monitoring is visibly on.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(voiceConsent, {
                    voiceConsent = it; app.localStore.voiceTriggerConsent = it
                })
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(triggerPhrase, { triggerPhrase = it },
                label = { Text("Trigger phrase") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                app.localStore.triggerPhrase = triggerPhrase.trim()
                notice = "Trigger phrase saved. Restart monitoring below to apply it."
            }) { Text("Save trigger phrase") }
            Text(
                "Wake-phrase honesty: listening uses this phone's speech " +
                    "recognition while the visible monitoring notification is on. " +
                    "It may need internet, may beep, and Android or the phone maker " +
                    "can stop background mic access when the screen locks — it is a " +
                    "helpful extra, not a guaranteed always-on hotword. Call 112 and " +
                    "Guardian Call always remain available.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Teal)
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
                })
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (!fallConsent && !voiceConsent) {
                        notice = "Turn on fall detection and/or voice trigger first."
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
            if (app.localStore.lastAutoTrigger.isNotBlank()) {
                Text(
                    app.localStore.lastAutoTrigger,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, tint = Teal)
                Spacer(Modifier.size(8.dp))
                Text("Guardians see location only during active journey/incident. Every backend access is audit-logged. Location is never sold or used for ads.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }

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

        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Sign out")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "SafeNet v1.0.0 · Your voice. Your safety. Help on the way.\nSafeNet supports you and your circle; it does not replace 112 or police help.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(24.dp))
    }
}

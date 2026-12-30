package com.vaishnav.safenet.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.DiscreetLogic
import com.vaishnav.safenet.domain.SafetyPolicyLogic
import com.vaishnav.safenet.domain.TutorialLogic
import com.vaishnav.safenet.domain.VoiceOwnerLogic
import com.vaishnav.safenet.service.SafeNetAccessibilityService
import com.vaishnav.safenet.service.VoiceEnrollment
import kotlinx.coroutines.launch

/** Game-like guided tutorial: spotlight card + practice each part.
 * Practice never sends a real alert/call/message. */
@Composable
fun InteractiveTutorialDialog(app: SafeNetApp, onDone: () -> Unit) {
    val steps = TutorialLogic.steps
    var index by remember { mutableIntStateOf(0) }
    var practiced by remember { mutableStateOf(setOf<String>()) }
    var taps by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf("") }
    val step = steps[index]
    Dialog(onDismissRequest = onDone,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween,
                Alignment.CenterVertically) {
                Text("SafeNet tutorial", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                TextButton(onClick = onDone) { Text("Skip") }
            }
            Text(TutorialLogic.progressLabel(index),
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(SafetyPolicyLogic.PRACTICE_BANNER, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.forEachIndexed { i, _ ->
                    Box(Modifier.size(if (i == index) 12.dp else 8.dp)
                        .clip(CircleShape).background(
                            if (i <= index) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline))
                }
            }
            Spacer(Modifier.height(20.dp))
            // Spotlight practice card
            Card(Modifier.fillMaxWidth()
                .border(3.dp, MaterialTheme.colorScheme.primary,
                    RoundedCornerShape(24.dp)),
                shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(step.title, fontWeight = FontWeight.Bold, fontSize = 24.sp,
                        textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(step.instruction, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    when (step.id) {
                        "triple_tap" -> Box(
                            Modifier.size(120.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable {
                                    taps++
                                    if (taps >= 3) {
                                        practiced = practiced + step.id
                                        feedback = "✓ Triple tap done — silent SOS practice, no alert sent."
                                    } else feedback = "Tap ${taps}/3…"
                                },
                            contentAlignment = Alignment.Center) {
                            Text("TAP\n$taps/3", color = Color.White,
                                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        }
                        "reassurance" -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("📞 Guardian calling…", fontSize = 18.sp)
                            Text(DiscreetLogic.REASSURANCE_TEXT,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center)
                            Text("Silent text in discreet mode.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        "discreet" -> Text(
                            if (app.localStore.discreetMode)
                                "✓ Discreet mode is ON (silent)"
                            else "Discreet mode is OFF — turn ON in More",
                            fontWeight = FontWeight.SemiBold)
                        "guardians" -> Text(
                            "${app.localStore.guardians().size} guardian(s) in your circle",
                            fontWeight = FontWeight.SemiBold)
                        "voice" -> Text(
                            if (app.localStore.voiceProfileContour.isNotBlank())
                                "✓ Your voice is enrolled (owner-only check on)"
                            else "Not enrolled yet — enroll in More after tutorial",
                            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        else -> Text("👆 Practice below — no real alert",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(16.dp))
                    if (step.id != "triple_tap") Button(onClick = {
                        practiced = practiced + step.id
                        feedback = "✓ Practiced: ${step.title}. No alert sent."
                    }, Modifier.fillMaxWidth().height(52.dp)) { Text(step.actionLabel) }
                    if (feedback.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(feedback, color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = {
                    if (index > 0) { index--; feedback = ""; taps = 0 }
                }, Modifier.weight(1f).height(52.dp), enabled = index > 0) { Text("Back") }
                Button(onClick = {
                    if (index < steps.lastIndex) { index++; feedback = ""; taps = 0 }
                    else onDone()
                }, Modifier.weight(1f).height(52.dp)) {
                    Text(if (index < steps.lastIndex) "Next" else "Done ✓")
                }
            }
            Text("Practiced ${practiced.size}/${steps.size} parts",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Owner-voice enrollment: record trigger phrase 3 times. */
@Composable
fun VoiceEnrollmentSection(app: SafeNetApp, onNotice: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var samples by remember { mutableStateOf<List<VoiceEnrollment.Sample>>(emptyList()) }
    var recording by remember { mutableStateOf(false) }
    var enrolled by remember {
        mutableStateOf(app.localStore.voiceProfileContour.isNotBlank()) }
    var ownerOnly by remember { mutableStateOf(app.localStore.voiceOwnerOnlyEnabled) }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) onNotice("Microphone permission needed for voice enrollment.")
    }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Your voice only · enrollment", fontWeight = FontWeight.Bold,
                fontSize = 17.sp)
            Text("Say \"${app.localStore.triggerPhrase}\" 3 times. Iris then " +
                "ignores other voices around you. " + VoiceOwnerLogic.HONEST_LABEL,
                style = MaterialTheme.typography.bodyMedium)
            if (app.localStore.lastSpeakerCheck.isNotBlank())
                Text("Last check: ${app.localStore.lastSpeakerCheck}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(if (enrolled) "✓ Voice enrolled on this phone"
                 else "Recorded ${samples.size}/${VoiceOwnerLogic.ENROLLMENT_SAMPLES}",
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (ContextCompat.checkSelfPermission(context,
                        Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED) {
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    return@Button
                }
                recording = true
                scope.launch {
                    val sample = VoiceEnrollment.recordSample(context)
                    recording = false
                    if (sample == null) {
                        onNotice("Recording failed — check microphone and retry.")
                    } else {
                        val next = samples + sample
                        if (next.size >= VoiceOwnerLogic.ENROLLMENT_SAMPLES) {
                            app.localStore.voiceProfileFeatures = VoiceOwnerLogic.encode(
                                VoiceOwnerLogic.averageProfiles(next.map { it.features }))
                            app.localStore.voiceProfileContour = VoiceOwnerLogic.encode(
                                VoiceOwnerLogic.averageProfiles(next.map { it.contour }))
                            app.localStore.voiceOwnerOnlyEnabled = true
                            ownerOnly = true; enrolled = true; samples = emptyList()
                            onNotice("Saved ✓ Your voice enrolled. Owner-only check ON.")
                        } else {
                            samples = next
                            onNotice("Sample ${next.size}/3 recorded. Say it again.")
                        }
                    }
                }
            }, Modifier.fillMaxWidth().height(52.dp), enabled = !recording) {
                Text(if (recording) "Listening… say your phrase"
                     else if (enrolled) "Re-enroll my voice (3 times)"
                     else "Record my voice (${samples.size + 1}/3)")
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Owner-voice confidence", fontWeight = FontWeight.SemiBold)
                    Text("Voice match is confidence only - it never blocks SOS. Tap/PIN always work.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(ownerOnly, {
                    ownerOnly = it; app.localStore.voiceOwnerOnlyEnabled = it
                    onNotice("Saved ✓ Owner-voice confidence " + if (it) "ON." else "OFF.")
                })
            }
            if (enrolled) OutlinedButton(onClick = {
                app.localStore.voiceProfileFeatures = ""
                app.localStore.voiceProfileContour = ""
                enrolled = false; samples = emptyList()
                onNotice("Voice profile deleted from this phone.")
            }, Modifier.fillMaxWidth()) { Text("Delete my voice profile") }
        }
    }
}

/** WhatsApp auto-send consent toggle. */
@Composable
fun WhatsAppAutoSection(app: SafeNetApp, onNotice: (String) -> Unit) {
    val context = LocalContext.current
    var consent by remember { mutableStateOf(app.localStore.whatsappAutoSendConsent) }
    var preparedChain by remember {
        mutableStateOf(app.localStore.whatsappPreparedChainEnabled) }
    val accessibilityOn = SafeNetAccessibilityService.isEnabled(context)
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("WhatsApp alert (prepared message primary)", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Why not direct? WhatsApp gives SafeNet no official API to send a message directly to a registered user, so a prepared (pre-filled) message + one tap on Send in WhatsApp is the reliable cure. Primary path: Iris prepares that message for each guardian in the chain. Optional: with auto-send ON + accessibility enabled, Iris opens " +
                "guardian 1 WhatsApp chat with alert+location and taps Send " +
                "itself during takeover — like the SIM call. It only taps " +
                "WhatsApp's Send button for your SafeNet alert; if WhatsApp " +
                "UI changes, it stops and leaves the message ready to send " +
                "manually. " + SafetyPolicyLogic.WHATSAPP_WARNING,
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-send WhatsApp alert", fontWeight = FontWeight.SemiBold)
                    Text(if (accessibilityOn) "Accessibility: ON ✓"
                         else "Accessibility: OFF — enable SafeNet in Settings",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(consent, {
                    consent = it; app.localStore.whatsappAutoSendConsent = it
                    onNotice("Saved ✓ WhatsApp auto-send " + if (it) "ON." else "OFF.")
                })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Prepared WhatsApp for every guardian", fontWeight = FontWeight.SemiBold)
                    Text("On: guardian 1, 2, 3... each gets a prepared message in the escalation chain. Off: guardian 1 only.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(preparedChain, {
                    preparedChain = it
                    app.localStore.whatsappPreparedChainEnabled = it
                    onNotice("Saved \u2713 WhatsApp prepared chain " +
                        if (it) "ON - every guardian." else "OFF - guardian 1 only.")
                })
            }
            if (!accessibilityOn) OutlinedButton(onClick = {
                runCatching { context.startActivity(
                    SafeNetAccessibilityService.settingsIntent()) }
            }, Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        }
    }
}

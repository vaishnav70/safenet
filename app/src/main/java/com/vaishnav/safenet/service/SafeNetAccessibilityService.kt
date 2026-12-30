package com.vaishnav.safenet.service

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.vaishnav.safenet.domain.HandleConfigLogic
import com.vaishnav.safenet.domain.VolumeGestureDetector
import com.vaishnav.safenet.domain.VolumeGestureLogic
import com.vaishnav.safenet.domain.WhatsAppAutoLogic
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.SafeNetApp

/**
 * OPTIONAL SafeNet accessibility service: a hands-free emergency shortcut.
 *
 * What it does (only after the user enables it in Android Settings >
 * Accessibility > SafeNet, which is the consent step):
 * - Shows a small floating "SafeNet" handle (TYPE_ACCESSIBILITY_OVERLAY)
 *   over other apps. One tap opens the emergency panel; three quick taps
 *   on the handle start an Iris takeover immediately (the "three-tap"
 *   SOS). The Android accessibility button (where the device offers one)
 *   also opens the panel.
 * - The panel offers: Call 112 (dialer), Need help now (Iris takeover),
 *   Guardian Call (Iris asks "are you safe?"), I am safe / stand down,
 *   and Close.
 *
 * WhatsApp auto-send (1.9.0): only with in-app consent + a fresh pending
 * SafeNet alert + WhatsApp foreground, it finds WhatsApp's Send button
 * and clicks it once; UI mismatch = stop (manual prefilled fallback).
 * No other screen content is read, stored or transmitted.
 * - It cannot reliably detect taps anywhere on the screen: Android does
 *   not give third-party apps global tap events, so "three-tap" works on
 *   SafeNet's own floating handle (and the accessibility button), not on
 *   arbitrary screen areas. This is stated in the service description
 *   shown by Android Settings.
 */
class SafeNetAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var handleView: TextView? = null
    private var panelView: LinearLayout? = null
    private val tapTimesMs = mutableListOf<Long>()
    private val volumeDetector = VolumeGestureDetector()
    private var handleConfigStamp = ""
    private val handleConfigWatcher = object : Runnable {
        override fun run() {
            // Pick up handle size/side/height changes from More settings.
            val stamp = handleStamp()
            if (stamp != handleConfigStamp && handleView != null) {
                handleView?.let { runCatching { windowManager?.removeView(it) } }
                handleView = null
                showHandle()
            }
            handler.postDelayed(this, 5_000)
        }
    }

    private fun store() = (application as? SafeNetApp)?.localStore
    private fun handleStamp(): String {
        val st = store() ?: return ""
        return "${st.handleSize}|${st.handleSide}|${st.handleHeight}"
    }

    // Accessibility button (API 26+; minSdk is 26): there is no
    // AccessibilityService.onAccessibilityButtonClicked() override — clicks
    // arrive via AccessibilityButtonController callback, enabled by
    // flagRequestAccessibilityButton in the service config XML.
    private val accessibilityButtonCallback =
        object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) {
                togglePanel()
            }
        }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        accessibilityButtonController
            .registerAccessibilityButtonCallback(accessibilityButtonCallback, handler)
        showHandle()
        handler.postDelayed(handleConfigWatcher, 5_000)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // WhatsApp auto-send (1.9.0): ONLY when the user consented in-app
        // AND a fresh SafeNet alert is pending AND the foreground app is
        // WhatsApp. We look for WhatsApp's own Send button and tap it
        // once. Any UI mismatch = stop, leave prefilled manual send.
        // No other screen is read, stored or transmitted.
        val pkg = event?.packageName?.toString()
        if (!WhatsAppAutoLogic.isWhatsAppPackage(pkg)) return
        val store = (application as? SafeNetApp)?.localStore ?: return
        if (!WhatsAppAutoLogic.canAutoSend(
                store.whatsappAutoSendConsent, true,
                store.whatsappAutoSendPendingAtMs, System.currentTimeMillis()))
            return
        val root = try { rootInActiveWindow } catch (e: Exception) { null } ?: return
        if (!WhatsAppAutoLogic.isWhatsAppPackage(root.packageName?.toString())) return
        val send = findSendButton(root, 0) ?: return
        val clicked = try {
            send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (e: Exception) { false }
        if (clicked) {
            val iid = store.whatsappAutoSendIncidentId
            store.whatsappAutoSendPendingAtMs = 0L
            store.whatsappAutoSendIncidentId = ""
            if (iid.isNotBlank()) {
                store.dispatchRecords(iid)
                    .firstOrNull { it.channel == "whatsapp" }
                    ?.let { store.updateDispatchState(it.id, "whatsapp_sent") }
                store.addTimeline(iid,
                    "WhatsApp alert sent automatically (your consent + " +
                        "accessibility Send tap).")
            }
            store.lastAutoTrigger = "WhatsApp alert sent to guardian."
        }
    }

    private fun findSendButton(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 12) return null
        val label = node.contentDescription?.toString() ?: node.text?.toString()
        val id = node.viewIdResourceName ?: ""
        if (node.isClickable && node.isEnabled &&
            (WhatsAppAutoLogic.isSendLabel(label) || id.endsWith(":id/send") ||
                id.endsWith("/send"))) return node
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (e: Exception) { null } ?: continue
            findSendButton(child, depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * Volume-down SOS (2.0.0, opt-in in More): double press or long press
     * starts Guardian Call check. Requires canRequestFilterKeyEvents in
     * the service config + user enabling this service. Honest limit:
     * some OEMs (incl. HyperOS builds) do not deliver key events to
     * accessibility services while the screen is fully off/locked, and
     * Play Protect may warn about accessibility use - the floating
     * handle and wake phrase remain the reliable paths.
     * A single normal press is never consumed (volume works normally).
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val st = store() ?: return false
        if (!st.gestureVolumeEnabled) return false
        val result = when (event.action) {
            KeyEvent.ACTION_DOWN ->
                if (event.repeatCount == 0) volumeDetector.onKeyDown(event.eventTime)
                else VolumeGestureLogic.Result.NONE
            KeyEvent.ACTION_UP -> volumeDetector.onKeyUp(event.eventTime)
            else -> VolumeGestureLogic.Result.NONE
        }
        if (result == VolumeGestureLogic.Result.NONE) return false
        if (st.gesturePracticeActive) {
            st.lastGestureTest =
                "Volume-button gesture detected ✓ (practice - no alert sent)"
            st.lastAutoTrigger = st.lastGestureTest
        } else {
            st.lastAutoTrigger = "Volume-button SOS: Iris is checking on you."
            startGuardianCall()
        }
        return true // consume only the completing press
    }

    override fun onInterrupt() {
        // Nothing to interrupt; no feedback is produced.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        accessibilityButtonController
            .unregisterAccessibilityButtonCallback(accessibilityButtonCallback)
        removeOverlays()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        accessibilityButtonController
            .unregisterAccessibilityButtonCallback(accessibilityButtonCallback)
        removeOverlays()
        super.onDestroy()
    }

    // ------------------------------------------------------------- overlays
    private fun overlayParams(
        width: Int,
        height: Int,
        gravity: Int,
        x: Int = 0,
        y: Int = 0
    ): WindowManager.LayoutParams = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        this.gravity = gravity
        this.x = x
        this.y = y
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showHandle() {
        if (handleView != null) return
        val st = store()
        handleConfigStamp = handleStamp()
        val handle = TextView(this).apply {
            text = "SafeNet"
            textSize = HandleConfigLogic.textSizeSp(st?.handleSize)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            val pad = when (HandleConfigLogic.normalizeSize(st?.handleSize)) {
                "small" -> dp(8); "large" -> dp(16); else -> dp(12)
            }
            setPadding(pad, dp(10), pad, dp(10))
            minHeight = dp(48) // WCAG-ish touch target
            setBackgroundColor(Color.parseColor("#0E7C7B"))
            contentDescription =
                "SafeNet emergency handle. Tap for the emergency panel. " +
                    "Tap three times quickly for immediate help."
            setOnClickListener { onHandleTap() }
        }
        try {
            windowManager?.addView(
                handle,
                overlayParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or
                        if (HandleConfigLogic.normalizeSide(st?.handleSide) == "left")
                            Gravity.START else Gravity.END,
                    x = dp(8),
                    y = dp(HandleConfigLogic.bottomOffsetDp(st?.handleHeight))
                )
            )
            handleView = handle
        } catch (e: Exception) {
            // Overlay refused (rare for accessibility overlays); the
            // accessibility button can still open the panel.
            handleView = null
        }
    }

    private fun onHandleTap() {
        val st = store()
        if (st?.gesturePracticeActive == true) {
            st.lastGestureTest =
                "Floating handle tap detected ✓ (practice - no alert sent)"
        }
        if (st?.gestureTripleTapEnabled == false) {
            togglePanel()
            return
        }
        val now = System.currentTimeMillis()
        tapTimesMs.removeAll { now - it > TRIPLE_TAP_WINDOW_MS }
        tapTimesMs.add(now)
        if (tapTimesMs.size >= 3) {
            tapTimesMs.clear()
            hidePanel()
            if (st?.gesturePracticeActive == true) {
                st.lastGestureTest =
                    "Triple-tap detected ✓ (practice - no alert sent)"
                st.lastAutoTrigger = st.lastGestureTest
            } else {
                startTakeoverNow()
            }
            return
        }
        // Wait briefly to see whether this becomes a triple tap before
        // opening the panel on a single tap.
        handler.postDelayed({
            if (tapTimesMs.isNotEmpty() && tapTimesMs.size < 3) {
                tapTimesMs.clear()
                togglePanel()
            }
        }, TRIPLE_TAP_WINDOW_MS)
    }

    private fun togglePanel() {
        if (panelView != null) hidePanel() else showPanel()
    }

    private fun showPanel() {
        if (panelView != null) return
        val store = (application as? SafeNetApp)?.localStore
        val takeover = store?.takeoverIncidentId?.isNotBlank() == true

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(Color.parseColor("#F7FAFA"))
        }
        panel.addView(TextView(this).apply {
            text = if (takeover) "Iris is handling" else "SafeNet emergency"
            textSize = 20f
            setTextColor(Color.parseColor("#12312F"))
            gravity = Gravity.CENTER
        })
        panel.addView(TextView(this).apply {
            text = "Three quick taps on the SafeNet handle = immediate help. " +
                "Volume-down double/long press and shake SOS can be turned " +
                "on in SafeNet More settings. WhatsApp auto-send only " +
                "with your in-app consent."
            textSize = 12f
            setTextColor(Color.parseColor("#4A5D5B"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        })

        fun panelButton(label: String, bg: String, action: () -> Unit): Button =
            Button(this).apply {
                text = label
                textSize = 17f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor(bg))
                minHeight = dp(58)
                setOnClickListener { action() }
            }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }

        panel.addView(panelButton("Call 112", "#B3261E") {
            hidePanel()
            try {
                startActivity(
                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) { /* no dialer */ }
        }, lp)
        panel.addView(panelButton("Need help now · मदद", "#B3261E") {
            hidePanel()
            startTakeoverNow()
        }, LinearLayout.LayoutParams(lp))
        panel.addView(panelButton("Guardian Call — ask me", "#0E7C7B") {
            hidePanel()
            startGuardianCall()
        }, LinearLayout.LayoutParams(lp))
        panel.addView(
            panelButton(
                if (takeover) "I am safe — stand down" else "I am safe",
                "#0A5E5D"
            ) {
                hidePanel()
                sendServiceAction(
                    JourneyService.ACTION_STAND_DOWN,
                    JourneyService.EXTRA_REASON to
                        "User tapped 'I am safe' on the accessibility panel."
                )
            },
            LinearLayout.LayoutParams(lp)
        )
        panel.addView(panelButton("Close", "#4A5D5B") { hidePanel() },
            LinearLayout.LayoutParams(lp))

        try {
            windowManager?.addView(
                panel,
                overlayParams(
                    (resources.displayMetrics.widthPixels * 0.88f).toInt(),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
            panelView = panel
        } catch (e: Exception) {
            panelView = null
        }
    }

    private fun hidePanel() {
        panelView?.let { view ->
            try { windowManager?.removeView(view) } catch (e: Exception) { /* gone */ }
        }
        panelView = null
    }

    private fun removeOverlays() {
        hidePanel()
        handleView?.let { view ->
            try { windowManager?.removeView(view) } catch (e: Exception) { /* gone */ }
        }
        handleView = null
        handler.removeCallbacksAndMessages(null)
    }

    // -------------------------------------------------------------- actions
    /** Three-tap / "Need help now": immediate L3 Iris takeover. */
    private fun startTakeoverNow() {
        val intent = Intent(this, JourneyService::class.java)
            .setAction(JourneyService.ACTION_FALL_HELP)
            .putExtra(JourneyService.EXTRA_TRIGGER, "triple_tap")
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            sendServiceAction(
                JourneyService.ACTION_FALL_HELP,
                JourneyService.EXTRA_TRIGGER to "triple_tap"
            )
        }
    }

    private fun startGuardianCall() {
        val intent = Intent(this, JourneyService::class.java)
            .setAction(JourneyService.ACTION_START_GUARDIAN_CALL)
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            sendServiceAction(JourneyService.ACTION_START_GUARDIAN_CALL)
        }
    }

    private fun sendServiceAction(action: String, vararg extras: Pair<String, String>) {
        try {
            val intent = Intent(this, JourneyService::class.java).setAction(action)
            extras.forEach { (k, v) -> intent.putExtra(k, v) }
            startService(intent)
        } catch (e: Exception) { /* service not running; nothing to stand down */ }
    }

    companion object {
        private const val TRIPLE_TAP_WINDOW_MS = 1_200L

        /** True when the user has enabled SafeNet in Accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, SafeNetAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == expected
            }
        }

        /** Intent for the UI's "enable accessibility shortcut" button. */
        fun settingsIntent(): Intent =
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /**
         * Consent wording the UI must show before sending the user to
         * Accessibility settings. Enabling the service there is the
         * consent; SafeNet cannot enable it itself.
         */
        const val CONSENT_TEXT =
            "Optional emergency shortcut. If you turn SafeNet on in Android " +
                "Accessibility settings, a small SafeNet handle floats over " +
                "other apps: tap it for Call 112 / Guardian Call / stand " +
                "down, or tap it three times quickly for immediate help. " +
                "Only if you also turn ON WhatsApp auto-send in SafeNet " +
                "does it tap WhatsApp's Send button once for your alert; " +
                "it reads no other screen. Android does not let SafeNet detect taps " +
                "anywhere on the screen, so three-tap works on the SafeNet " +
                "handle only. Turn it off anytime in Accessibility settings."

        // Referenced so the capability flags stay documented in code:
        // feedbackGeneric + flagRequestAccessibilityButton are declared in
        // res/xml/safenet_accessibility_service.xml.
        @Suppress("unused")
        private val DOCUMENTED_FLAGS =
            AccessibilityServiceInfo.FEEDBACK_GENERIC or
                AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON
    }
}

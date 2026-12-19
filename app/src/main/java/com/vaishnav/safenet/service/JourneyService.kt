package com.vaishnav.safenet.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.MainActivity
import com.vaishnav.safenet.R
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.data.ApiResult
import com.vaishnav.safenet.data.LocationFix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Visible foreground service for Safe Journey / active incident monitoring.
 * Started only by the user, always shows a notification with a Stop action.
 * Location is recorded locally and, when signed in, synced to Supabase
 * location_points for the active journey/incident only.
 */
class JourneyService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var locationManager: LocationManager
    private var journeyId: String? = null
    private var incidentId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoring()
            return START_NOT_STICKY
        }
        journeyId = intent?.getStringExtra(EXTRA_JOURNEY_ID)
        incidentId = intent?.getStringExtra(EXTRA_INCIDENT_ID)
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "Safe Journey active"
        createChannel()
        val notification = buildNotification(label)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        startLocationUpdates()
        return START_STICKY
    }

    private fun startLocationUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) return
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 15_000L, 10f, this)
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, 20_000L, 20f, this)
        } catch (e: SecurityException) { /* permission revoked mid-run */ }
    }

    override fun onLocationChanged(location: Location) {
        val app = application as SafeNetApp
        val fix = LocationFix(location.latitude, location.longitude,
            location.accuracy, System.currentTimeMillis())
        app.localStore.saveLastFix(fix)
        val jid = journeyId; val iid = incidentId
        if (jid == null && iid == null) return
        scope.launch {
            val session = app.sessionStore.load() ?: return@launch
            val body = JSONObject()
                .put("user_id", session.userId)
                .put("latitude", fix.lat).put("longitude", fix.lng)
                .put("accuracy_meters", fix.accuracyMeters.toDouble())
            if (jid != null && isUuid(jid)) body.put("journey_id", jid)
            if (iid != null && isUuid(iid)) body.put("incident_id", iid)
            if (!body.has("journey_id") && !body.has("incident_id")) return@launch
            val r = app.supabase.insertRow("location_points", body)
            if (r is ApiResult.Err) {
                app.localStore.enqueue("location_point", body)
            }
        }
    }

    private fun isUuid(s: String): Boolean =
        try { java.util.UUID.fromString(s); true } catch (e: Exception) { false }

    private fun stopMonitoring() {
        try { locationManager.removeUpdates(this) } catch (e: Exception) { }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        try { locationManager.removeUpdates(this) } catch (e: Exception) { }
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(
                CHANNEL, "Safe Journey monitoring", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while SafeNet is monitoring a journey or incident you started."
            })
        }
    }

    private fun buildNotification(label: String): Notification {
        val openIntent = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stopIntent = PendingIntent.getService(this, 1,
            Intent(this, JourneyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("SafeNet is watching over you")
            .setContentText(label)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop monitoring", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL = "safenet_journey"
        private const val NOTIF_ID = 4201
        const val ACTION_STOP = "com.vaishnav.safenet.STOP_MONITORING"
        const val EXTRA_JOURNEY_ID = "journey_id"
        const val EXTRA_INCIDENT_ID = "incident_id"
        const val EXTRA_LABEL = "label"

        fun start(context: Context, journeyId: String?, incidentId: String?, label: String) {
            val intent = Intent(context, JourneyService::class.java)
                .putExtra(EXTRA_JOURNEY_ID, journeyId)
                .putExtra(EXTRA_INCIDENT_ID, incidentId)
                .putExtra(EXTRA_LABEL, label)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, JourneyService::class.java).setAction(ACTION_STOP))
        }
    }
}

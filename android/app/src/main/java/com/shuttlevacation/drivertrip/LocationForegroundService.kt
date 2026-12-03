package com.shuttlevacation.drivertrip

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LocationForegroundService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private val executor = Executors.newSingleThreadExecutor()
    private val sending = AtomicBoolean(false)
    private var lastSentAt = 0L
    private var token = ""
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        token = prefs.getString(TOKEN, "").orEmpty()
        createChannel()
        val notification = notification("Preparando ubicación del conductor…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(NOTIFICATION_ID, notification)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        getSharedPreferences(SERVICE_PREFS, MODE_PRIVATE).edit().putBoolean(RUNNING, true).apply()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (token.isBlank()) { stopSelf(); return START_NOT_STICKY }
        beginUpdates()
        return START_STICKY
    }

    private fun beginUpdates() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) { updateNotification("Permiso de ubicación desactivado. Abre Driver Trip para concederlo."); stopSelf(); return }
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER))
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 60_000L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) { }
        try {
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 60_000L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) { }
        val last = try { locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) } catch (_: Exception) { null }
        if (last != null) onLocationChanged(last)
        updateNotification("GPS activo · ubicación compartida con operaciones")
    }

    override fun onLocationChanged(location: Location) {
        if (System.currentTimeMillis() - lastSentAt < 55_000L || !sending.compareAndSet(false, true)) return
        executor.execute {
            try {
                val payload = JSONObject().put("latitude", location.latitude).put("longitude", location.longitude).put("accuracy", location.accuracy)
                val result = DriverApi.request("/api/driver/location", "POST", token, payload)
                if (result.code == 401) {
                    prefs.edit().remove(TOKEN).apply()
                    updateNotification("Sesión vencida. Inicia sesión nuevamente.")
                    stopSelf()
                } else if (result.code in 200..299) {
                    lastSentAt = System.currentTimeMillis()
                    val count = runCatching { result.json().optInt("updated_services", 0) }.getOrDefault(0)
                    updateNotification("GPS activo · " + count + " servicio(s) · " + location.accuracy.toInt() + " m")
                } else {
                    val detail = runCatching { result.json().optString("detail") }.getOrDefault("")
                    updateNotification(if (result.code == 409) "GPS listo · esperando ventana de seguimiento" else "GPS activo · " + detail.ifBlank { "reintentando" })
                }
            } catch (_: Exception) { updateNotification("Sin conexión · se reintentará con la próxima ubicación") }
            finally { sending.set(false) }
        }
    }

    @Deprecated("Deprecated by Android; required for LocationListener compatibility")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) { updateNotification("GPS activo · " + provider + " disponible") }
    override fun onProviderDisabled(provider: String) { updateNotification("Activa la ubicación del dispositivo para continuar") }

    override fun onDestroy() {
        runCatching { locationManager.removeUpdates(this) }
        getSharedPreferences(SERVICE_PREFS, MODE_PRIVATE).edit().putBoolean(RUNNING, false).apply()
        executor.shutdown()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Seguimiento Driver Trip", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Estado del seguimiento GPS del conductor."
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun notification(text: String): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
        .setContentTitle("Shuttle Vacation · Driver Trip")
        .setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE).build()
    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }
    companion object {
        const val PREFS = "driver_trip_private"
        const val TOKEN = "driver_token"
        const val SERVICE_PREFS = "driver_trip_service_state"
        const val RUNNING = "running"
        private const val CHANNEL_ID = "driver_trip_location"
        private const val NOTIFICATION_ID = 4107
    }
}

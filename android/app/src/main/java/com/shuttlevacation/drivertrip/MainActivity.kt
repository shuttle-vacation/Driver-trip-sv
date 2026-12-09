package com.shuttlevacation.drivertrip

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.time.Instant
import java.time.OffsetDateTime
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(LocationForegroundService.PREFS, Context.MODE_PRIVATE) }
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private var token = ""
    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshTask = object : Runnable { override fun run() { if (token.isNotBlank()) loadTrips(); refreshHandler.postDelayed(this, 15000L) } }
    private val yellow = Color.rgb(255, 205, 25)
    private val ink = Color.rgb(37, 37, 37)
    private val cream = Color.rgb(248, 245, 239)
    private val muted = Color.rgb(110, 103, 95)
    private val states = linkedMapOf(
        "confirmed" to "Reservación confirmada", "assigned" to "Unidad asignada",
        "driver_on_way" to "Conductor en camino", "driver_arrived" to "Conductor llegó",
        "passenger_onboard" to "Pasajero abordó", "in_transit" to "En trayecto",
        "completed" to "Servicio completado", "incident" to "Incidencia reportada",
        "cancelled" to "Servicio cancelado"
    )
    private val transitions = mapOf(
        "confirmed" to listOf("assigned", "cancelled"),
        "assigned" to listOf("driver_on_way", "cancelled", "confirmed"),
        "driver_on_way" to listOf("driver_arrived", "incident"),
        "driver_arrived" to listOf("passenger_onboard", "incident"),
        "passenger_onboard" to listOf("in_transit", "incident"),
        "in_transit" to listOf("completed", "incident"),
        "incident" to listOf("driver_on_way", "driver_arrived", "passenger_onboard", "in_transit", "completed")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = cream
        window.navigationBarColor = cream
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        token = prefs.getString(LocationForegroundService.TOKEN, "").orEmpty()
        if (token.isBlank()) showLogin() else loadTrips()
    }

    private fun baseLayout(): LinearLayout {
        val scroll = ScrollView(this).apply { setBackgroundColor(cream); isFillViewport = true; clipToPadding = false }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(34))
        }
        val brandBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(18))
            val logo = ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.shuttle_vacation_logo)
                contentDescription = "Shuttle Vacation"
                scaleType = ImageView.ScaleType.FIT_START
                adjustViewBounds = true
            }
            addView(logo, LinearLayout.LayoutParams(dp(244), dp(48)))
            addView(label("DRIVER TRIP  ·  PORTAL DEL CONDUCTOR", 10, muted, true).apply {
                setPadding(0, dp(5), 0, 0)
            })
        }
        root.addView(brandBar)
        val divider = View(this).apply {
            setBackgroundColor(Color.rgb(0, 201, 167))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(2)).apply { bottomMargin = dp(18) }
        }
        root.addView(divider)
        scroll.addView(root)
        setContentView(scroll)
        return root
    }

    private fun showLogin(error: String? = null) {
        baseLayout()
        root.addView(label("Tu ruta, bajo control.", 28, ink, true).apply { setPadding(0, dp(10), 0, dp(4)) })
        root.addView(label("Accede a tus servicios y mantén tu operación al día.", 14, muted, false).apply { setPadding(0, 0, 0, dp(22)) })
        val username = field("Usuario", false)
        val password = field("Contraseña", true)
        root.addView(username); root.addView(password)
        if (error != null) root.addView(label(error, 13, Color.RED, false))
        root.addView(button("Iniciar sesión") {
            val u = username.text.toString().trim()
            val p = password.text.toString()
            if (u.isBlank() || p.isBlank()) { showLogin("Escribe tu usuario y contraseña."); return@button }
            runAsync {
                try {
                    val data = DriverApi.requireOk(DriverApi.request("/api/driver/login", "POST",
                        payload = JSONObject().put("username", u).put("password", p)))
                    token = data.getString("access_token")
                    prefs.edit().putString(LocationForegroundService.TOKEN, token).apply()
                    runOnUiThread { hideKeyboard(); loadTrips() }
                } catch (e: Exception) {
                    runOnUiThread { showLogin(e.message ?: "No se pudo iniciar sesión.") }
                }
            }
        })
        root.addView(label("Usa las credenciales individuales creadas por Operaciones.", 12, muted, false).apply { setPadding(0, dp(20), 0, 0) })
    }

    private fun loadTrips() {
        runAsync {
            try {
                val result = DriverApi.request("/api/driver/trips", token = token)
                if (result.code == 401) throw SecurityException("Tu sesión venció. Inicia sesión nuevamente.")
                if (result.code !in 200..299) throw IllegalStateException(result.json().optString("detail", "No se pudieron cargar los servicios."))
                val trips = result.array()
                runOnUiThread { showDashboard(trips) }
            } catch (e: Exception) {
                runOnUiThread {
                    if (e is SecurityException) logout() else showConnectionError(e.message ?: "No se pudo cargar la lista.")
                }
            }
        }
    }

    private fun showDashboard(trips: JSONArray) {
        baseLayout()
        root.addView(label("Mis traslados", 30, ink, true).apply { setPadding(0, dp(3), 0, dp(5)) })
        root.addView(label("Consulta tus asignaciones y mantén tu operación al día.", 14, muted, false).apply { setPadding(0, 0, 0, dp(16)) })
        val gpsButton = button(if (isGpsRunning()) "Detener seguimiento GPS" else "Iniciar seguimiento GPS") {
            if (isGpsRunning()) stopGps() else requestGpsPermissions()
        }
        root.addView(gpsButton)
        root.addView(button("Actualizar servicios", false) { loadTrips() })
        root.addView(button("Cerrar sesión", false) { logout() })
        root.addView(label("SERVICIOS ASIGNADOS", 11, Color.rgb(0, 169, 142), true).apply {
            setPadding(0, dp(24), 0, dp(4))
        })
        if (trips.length() == 0) {
            root.addView(card().apply { addView(label("No tienes servicios activos asignados.", 16, ink, true)) })
        }
        for (i in 0 until trips.length()) root.addView(tripCard(trips.getJSONObject(i)))
    }

    private fun tripCard(t: JSONObject): View {
        val card = card()
        val folio = t.optString("folio")
        card.addView(label(folio + "  ·  VUELO " + t.optString("flight_number"), 11, Color.rgb(0, 169, 142), true))
        card.addView(label(t.optString("destination"), 24, ink, true).apply { setPadding(0, dp(8), 0, dp(2)) })
        card.addView(label(t.optString("passenger_name"), 16, ink, true).apply { setPadding(0, 0, 0, dp(6)) })
        val scheduledAt = t.optString("scheduled_at")
        card.addView(label("Recogida: " + t.optString("pickup"), 13, muted, false))
        card.addView(label("Fecha: " + formatCancunDate(scheduledAt), 13, muted, false))
        card.addView(label("Hora: " + formatCancunTime(scheduledAt), 13, muted, false))
        card.addView(label("Pasajeros: " + t.optInt("passengers") + "\nUnidad: " + t.optString("vehicle") +
            " · " + t.optString("plate"), 13, muted, false).apply { setPadding(0, dp(7), 0, dp(8)) })
        val statusText = states[t.optString("status")] ?: t.optString("status")
        card.addView(label(statusText.uppercase(Locale("es", "MX")), 11, Color.rgb(0, 126, 107), true).apply {
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(Color.rgb(231, 248, 244), 18)
        })
        val allowed = transitions[t.optString("status")].orEmpty()
        if (allowed.isNotEmpty()) card.addView(button("Actualizar estado") {
            val choices = allowed.mapNotNull { s -> states[s]?.let { s to it } }
            AlertDialog.Builder(this).setTitle("Actualizar " + folio)
                .setItems(choices.map { it.second }.toTypedArray()) { _, which ->
                    updateStatus(t.optLong("id"), choices[which].first)
                }.setNegativeButton("Cancelar", null).show()
        })
        return card
    }

    private fun parseScheduledInstant(value: String): Instant? {
        val raw = value.trim()
        if (raw.isEmpty()) return null
        return try {
            Instant.parse(raw)
        } catch (_: Exception) {
            try {
                OffsetDateTime.parse(raw).toInstant()
            } catch (_: Exception) {
                try {
                    // API timestamps without an offset are treated as UTC, never device-local time.
                    LocalDateTime.parse(raw.replace(' ', 'T')).toInstant(java.time.ZoneOffset.UTC)
                } catch (_: Exception) { null }
            }
        }
    }

    private fun formatCancunDate(value: String): String {
        val instant = parseScheduledInstant(value) ?: return "No disponible"
        val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale("es", "MX"))
        return formatter.withZone(ZoneId.of("America/Cancun")).format(instant)
    }

    private fun formatCancunTime(value: String): String {
        val instant = parseScheduledInstant(value) ?: return "No disponible"
        val formatter = DateTimeFormatter.ofPattern("hh:mm a", Locale("es", "MX"))
        return formatter.withZone(ZoneId.of("America/Cancun")).format(instant)
            .replace("AM", "a. m.").replace("PM", "p. m.")
    }

    private fun updateStatus(id: Long, status: String) {
        runAsync {
            try {
                DriverApi.requireOk(DriverApi.request("/api/trips/" + id + "/status", "PATCH", token,
                    JSONObject().put("status", status)))
                loadTrips()
            } catch (e: Exception) { runOnUiThread { showConnectionError(e.message ?: "No se pudo actualizar el estado.") } }
        }
    }

    private fun requestGpsPermissions() {
        val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = permissions.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQUEST_GPS) else startGps()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_GPS) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (granted) startGps() else showConnectionError("Necesitas permitir la ubicación para compartir el GPS.")
        }
    }

    private fun startGps() {
        if (token.isBlank()) return
        ContextCompat.startForegroundService(this, Intent(this, LocationForegroundService::class.java))
        showConnectionError("Seguimiento GPS iniciado. Android mostrará una notificación permanente. El fabricante puede aplicar restricciones de batería.")
        loadTrips()
    }

    private fun stopGps() {
        stopService(Intent(this, LocationForegroundService::class.java))
        loadTrips()
    }

    private fun isGpsRunning(): Boolean =
        getSharedPreferences(LocationForegroundService.SERVICE_PREFS, MODE_PRIVATE)
            .getBoolean(LocationForegroundService.RUNNING, false)

    private fun logout() {
        stopService(Intent(this, LocationForegroundService::class.java))
        val old = token
        token = ""
        prefs.edit().remove(LocationForegroundService.TOKEN).apply()
        runAsync {
            runCatching { DriverApi.request("/api/driver/logout", "POST", old) }
            runOnUiThread { showLogin() }
        }
    }

    private fun showConnectionError(message: String) {
        AlertDialog.Builder(this).setTitle("Driver Trip").setMessage(message).setPositiveButton("Entendido", null).show()
    }

    private fun field(hint: String, secret: Boolean): EditText = EditText(this).apply {
        this.hint = hint; textSize = 16f; setSingleLine(true)
        inputType = if (secret) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            else android.text.InputType.TYPE_CLASS_TEXT
        setPadding(dp(14), dp(12), dp(14), dp(12)); background = rounded(Color.WHITE, 12)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
    }

    private fun button(text: String, primary: Boolean = true, action: () -> Unit): Button = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 14f
        setTextColor(if (primary) ink else ink); setTypeface(null, Typeface.BOLD)
        background = rounded(if (primary) yellow else Color.WHITE, 14)
        elevation = dp(2).toFloat()
        setPadding(dp(14), dp(10), dp(14), dp(10))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8); bottomMargin = dp(6)
        }
        setOnClickListener { action() }
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean): TextView = TextView(this).apply {
        this.text = text; textSize = size.toFloat(); setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(18), dp(20), dp(18))
        background = rounded(Color.WHITE, 18)
        elevation = dp(3).toFloat()
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10); bottomMargin = dp(8)
        }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun hideKeyboard() { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0) }
    private fun runAsync(block: () -> Unit) { executor.execute(block) }
    override fun onResume() { super.onResume(); if (token.isNotBlank()) { loadTrips(); refreshHandler.removeCallbacks(refreshTask); refreshHandler.postDelayed(refreshTask, 15000L) } }
    override fun onPause() { refreshHandler.removeCallbacks(refreshTask); super.onPause() }
    override fun onDestroy() { refreshHandler.removeCallbacks(refreshTask); executor.shutdown(); super.onDestroy() }

    companion object { private const val REQUEST_GPS = 41 }
}

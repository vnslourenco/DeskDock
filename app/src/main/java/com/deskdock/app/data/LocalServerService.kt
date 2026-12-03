package com.deskdock.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.deskdock.app.MainActivity
import com.deskdock.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.security.MessageDigest
import java.util.Locale

/** Ponte entre o servidor web (no serviço) e a tela do DeskDock, quando ela está aberta. */
object LocalServerBus {
    @Volatile var proposer: ((JSONObject, (String) -> Unit) -> Boolean)? = null
    @Volatile var onTasks: (() -> Unit)? = null
    @Volatile var onNotes: (() -> Unit)? = null
    @Volatile var onWater: (() -> Unit)? = null
    @Volatile var server: LocalConfigServer? = null
    @Volatile var backup: (() -> String)? = null
    @Volatile var restorer: ((BackupBundle.Bundle, (String) -> Unit) -> Boolean)? = null
}

/** Sessões do navegador persistidas (somente o hash do identificador do cookie), para sobreviver a reinícios. */
class WebSessions(c: Context) {
    private val p = c.getSharedPreferences("deskdock_web_sessions", Context.MODE_PRIVATE)
    data class Stored(val csrf: String, val expires: Long)
    @Synchronized fun load(now: Long = System.currentTimeMillis()): Map<String, Stored> = runCatching {
        val a = JSONArray(p.getString("sessions", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.getLong("e") > now }
            .associate { it.getString("h") to Stored(it.getString("c"), it.getLong("e")) }
    }.getOrDefault(emptyMap())
    @Synchronized fun save(map: Map<String, Stored>) {
        val a = JSONArray()
        map.forEach { (h, s) -> a.put(JSONObject().put("h", h).put("c", s.csrf).put("e", s.expires)) }
        p.edit().putString("sessions", a.toString()).apply()
    }
    @Synchronized fun clear() { p.edit().clear().apply() }
    companion object {
        fun hash(id: String): String = MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 255) }
    }
}

/**
 * Mantém o servidor de configuração (porta 8765) ativo com a tela apagada ou o app em segundo plano.
 * Só roda enquanto houver senha cadastrada; exibe notificação fixa; segura um WifiLock para o Wi-Fi não dormir.
 */
class LocalServerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var boundIp: String? = null
    private var lastWifiSeen = 0L
    private var notice = ""
    private var wifiLock: WifiManager.WifiLock? = null
    private val tick = object : Runnable { override fun run() { ensure(); handler.postDelayed(this, 10_000L) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        foreground("Iniciando…")
        LocalServerBus.backup = { BackupBundle.encode(applicationContext) }
        runCatching {
            @Suppress("DEPRECATION")
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "DeskDock:web")?.apply { setReferenceCounted(false); acquire() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(tick); handler.post(tick)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        LocalServerBus.backup = null
        close()
        runCatching { wifiLock?.release() }; wifiLock = null
        super.onDestroy()
    }

    private fun close() { LocalServerBus.server?.close(); LocalServerBus.server = null; boundIp = null }

    private fun ensure() {
        val password = LocalPassword(applicationContext)
        if (!password.configured() || HealthMonitor.safeMode(applicationContext)) { stopSelf(); return }
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: error("Rede indisponível")
            val net = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct()
                .firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } ?: error("Wi-Fi indisponível")
            val ip = cm.getLinkProperties(net)?.linkAddresses?.map { it.address }
                ?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress } ?: error("Wi-Fi sem IPv4 local")
            lastWifiSeen = SystemClock.elapsedRealtime()
            val current = LocalServerBus.server
            if (current?.isActive() == true && boundIp == ip.hostAddress) { foreground("Ativo em " + current.address); return }
            close()
            val app = applicationContext
            val server = LocalConfigServer(ip, getSharedPreferences("deskdock", MODE_PRIVATE), password,
                TaskStore(app), { post { LocalServerBus.onTasks?.invoke() } },
                NotesStore(app), { post { LocalServerBus.onNotes?.invoke() } },
                EnergyStore.get(app), HydrationStore(app), { post { LocalServerBus.onWater?.invoke() } },
                WebSessions(app)) { json, complete -> LocalServerBus.proposer?.invoke(json, complete) ?: false }
            LocalServerBus.server = server; boundIp = ip.hostAddress
            foreground("Ativo em " + server.address)
        } catch (e: Exception) {
            if (LocalServerBus.server != null && SystemClock.elapsedRealtime() - lastWifiSeen > 20_000L) close()
            if (LocalServerBus.server == null) foreground("Aguardando Wi-Fi")
            if (e !is IllegalStateException) HealthMonitor.record(applicationContext, "Servidor web", e)
        }
    }

    private fun post(block: () -> Unit) { handler.post { runCatching(block) } }

    private fun foreground(text: String) {
        if (text == notice) return
        notice = text
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(NotificationChannel(CHANNEL, "Acesso pelo computador", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 70, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_dd_monitor)
            .setContentTitle("DeskDock · acesso pelo PC").setContentText(text).setOngoing(true).setContentIntent(open).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
    }

    companion object {
        private const val CHANNEL = "deskdock_server"
        private const val ID = 71
        fun start(c: Context) {
            if (!LocalPassword(c).configured() || HealthMonitor.safeMode(c)) return
            runCatching { c.startForegroundService(Intent(c, LocalServerService::class.java)) }
                .onFailure { HealthMonitor.record(c, "Servidor web", it) }
        }
        fun stop(c: Context) { runCatching { c.stopService(Intent(c, LocalServerService::class.java)) } }
        fun diagnostic(): String = LocalServerBus.server?.diagnostic() ?: "Servidor web: inativo"
        fun address(): String? = LocalServerBus.server?.takeIf { it.isActive() }?.address
    }
}

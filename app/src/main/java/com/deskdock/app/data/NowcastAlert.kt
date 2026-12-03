package com.deskdock.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.deskdock.app.model.RainSoon
import com.deskdock.app.util.RadarFreshness
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * 3.17: "vai chover aqui na próxima hora?" sem abrir o radar.
 * Lê os quadros futuros do nowcast LibreWXR (mesma fonte da Previsão +1h) e verifica um círculo de ~2 km
 * em volta do ponto do painel. Previsão experimental, sem SLA; não é alerta oficial. A intensidade é
 * aproximada pela cor do esquema Universal Blue.
 */
class NowcastAlert {
    private fun connection(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000; readTimeout = 8000; useCaches = false
        setRequestProperty("User-Agent", "DeskDock (https://github.com/vnslourenco/DeskDock)")
        setRequestProperty("Cache-Control", "no-cache")
    }
    private fun json(url: String): JSONObject {
        val c = connection(url)
        return try { check(c.responseCode in 200..299) { "HTTP " + c.responseCode }; JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
    }
    private fun tile(url: String): Bitmap {
        val c = connection(url)
        return try {
            check(c.responseCode in 200..299) { "HTTP " + c.responseCode }
            c.inputStream.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) } ?: error("Imagem inválida")
        } finally { c.disconnect() }
    }

    fun check(lat: Double, lon: Double, now: Long = System.currentTimeMillis()): RainSoon {
        val catalog = json("https://api.librewxr.net/public/weather-maps.json?_=" + now / 1000L)
        val host = catalog.getString("host").trimEnd('/')
        check(host == "https://api.librewxr.net") { "Servidor inesperado" }
        val list = catalog.getJSONObject("radar").optJSONArray("nowcast") ?: error("Sem previsão")
        val frames = (0 until list.length()).map { list.getJSONObject(it) }.associateBy { it.getLong("time") }
        val times = RadarFreshness.future(frames.keys.toList(), now / 1000L)
        check(times.isNotEmpty()) { "Sem quadros futuros" }
        val z = 9; val n = 1 shl z; val size = 512
        val xf = (lon + 180) / 360 * n
        val lr = Math.toRadians(lat)
        val yf = (1 - ln(tan(lr) + 1 / cos(lr)) / PI) / 2 * n
        val tx = floor(xf).toInt(); val ty = floor(yf).toInt()
        val px = ((xf - tx) * size).toInt(); val py = ((yf - ty) * size).toInt()
        for (t in times) {
            val path = frames.getValue(t).getString("path")
            check(path.startsWith("/") && !path.startsWith("//") && !path.contains("..") && !path.contains("?") && !path.contains("#")) { "Caminho inválido" }
            val bitmap = tile("$host$path/$size/$z/$tx/$ty/2/1_1.png")
            val level = try { sample(bitmap, px, py, 14) } finally { bitmap.recycle() }
            if (level != null) return RainSoon(now, ((t * 1000L - now) / 60_000L).toInt().coerceAtLeast(0), level, t * 1000L)
        }
        return RainSoon(now, null, null, times.last() * 1000L)
    }

    /** Raio de 14 px no zoom 9 (≈2 km). Exige ≥15% do círculo com eco para não reagir a ruído isolado. */
    private fun sample(b: Bitmap, cx: Int, cy: Int, r: Int): String? {
        var total = 0; var wet = 0; var strong = 0; var moderate = 0
        val hsv = FloatArray(3)
        for (dy in -r..r) for (dx in -r..r) {
            if (dx * dx + dy * dy > r * r) continue
            val x = cx + dx; val y = cy + dy
            if (x !in 0 until b.width || y !in 0 until b.height) continue
            total++
            val c = b.getPixel(x, y)
            if (Color.alpha(c) < 40) continue
            wet++
            Color.colorToHSV(c, hsv)
            if (hsv[0] < 75f || hsv[0] > 285f) strong++ else if (hsv[2] < 0.75f || hsv[1] > 0.6f) moderate++
        }
        if (total == 0 || wet * 100 / total < 15) return null
        return when { strong * 100 / wet >= 20 -> "forte"; moderate * 100 / wet >= 35 -> "moderada"; else -> "fraca" }
    }
}

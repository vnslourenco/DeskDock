package com.deskdock.app.data
import android.content.SharedPreferences

data class DockSettings(
    val weather: Boolean = true, val agenda: Boolean = true, val battery: Boolean = true, val camera: Boolean = true,
    val uv: Boolean = true, val air: Boolean = true, val sun: Boolean = true, val countdown: Boolean = true,
    val cameraSeconds: Int = 30, val hourlySeconds: Int = 60, val dailySeconds: Int = 30, val alternate: Boolean = false,
    val dayBrightness: Int = 65, val nightBrightness: Int = 15, val start: Int = 8, val end: Int = 18,
    val rest: Boolean = false, val shift: Boolean = true, val accent: Int = 0, val night: Boolean = true
) {
    companion object {
        fun read(p: SharedPreferences) = DockSettings(
            p.getBoolean("module_weather", true), p.getBoolean("module_agenda", true), p.getBoolean("module_battery", true), p.getBoolean("module_camera", true),
            p.getBoolean("show_uv", true), p.getBoolean("show_air", true), p.getBoolean("show_sun", true), p.getBoolean("show_countdown", true),
            p.getInt("camera_seconds", 30).coerceIn(10,300), p.getInt("hourly_seconds",60).coerceIn(10,300), p.getInt("daily_seconds",30).coerceIn(10,300),
            p.getBoolean("forecast_alternate", false), p.getInt("day_brightness",65).coerceIn(5,100), p.getInt("night_brightness",15).coerceIn(1,100),
            p.getInt("work_start",8).coerceIn(0,23), p.getInt("work_end",18).coerceIn(0,23),
            p.getBoolean("rest_mode",false), p.getBoolean("pixel_shift",true), p.getInt("accent",0).coerceIn(0,2), p.getBoolean("night_mode",true))
    }
}

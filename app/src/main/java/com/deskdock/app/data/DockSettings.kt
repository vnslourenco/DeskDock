package com.deskdock.app.data
import android.content.SharedPreferences
import com.deskdock.app.util.DockModule
import com.deskdock.app.util.DashboardLayout
import com.deskdock.app.util.WorkSchedule
import com.deskdock.app.util.ProductivityLogic
import java.time.ZonedDateTime

data class DockSettings(
    val weather: Boolean = true, val agenda: Boolean = true, val battery: Boolean = true, val camera: Boolean = true,
    val uv: Boolean = true, val air: Boolean = true, val sun: Boolean = true, val countdown: Boolean = true,
    val cameraSeconds: Int = 30, val hourlySeconds: Int = 60, val dailySeconds: Int = 30, val alternate: Boolean = false,
    val dayBrightness: Int = 65, val nightBrightness: Int = 15, val start: Int = ProductivityLogic.DEFAULT_START, val end: Int = ProductivityLogic.DEFAULT_END,
    val rest: Boolean = false, val shift: Boolean = true, val accent: Int = 0, val night: Boolean = true,
    val adaptive: Boolean = true, val progress: Boolean = true, val tomorrow: Boolean = true, val animations: Boolean = true,
    val theme: Int = 0, val order: List<DockModule> = DashboardLayout.defaultOrder,
    val rightModules: Set<DockModule> = DashboardLayout.defaultRight, val sizes: Map<DockModule, Int> = emptyMap(),
    val fx:Boolean=true, val timer:Boolean=true, val radar:Boolean=true, val rainAlert:Boolean=true,
    val thermalAlert:Boolean=true, val thermalThreshold:Int=42, val holidays:Boolean=true, val spHolidays:Boolean=false,
    val holidaysOff:Boolean=false, val weekendsOff:Boolean=ProductivityLogic.DEFAULT_WEEKENDS_OFF, val boot:Boolean=false, val sleep:Boolean=false, val wake:Boolean=false, val forceLock:Boolean=false,
    val rotate:Boolean=false,val rotateSeconds:Int=30,val world:Boolean=true,val notes:Boolean=true,val workProgress:Boolean=true,val network:Boolean=true,val wifi:Boolean=true,val rss:Boolean=ProductivityLogic.DEFAULT_INFO,val football:Boolean=ProductivityLogic.DEFAULT_INFO,val cameraMini:Boolean=false,val hiddenPages:Set<Int> = emptySet(),val filterNews:Boolean=true,val tasks:Boolean=true,val week:Boolean=true,val weekendMode:Boolean=false,val weekendModules:Set<DockModule> = setOf(DockModule.CLOCK,DockModule.WEATHER,DockModule.FORECAST,DockModule.WORLD,DockModule.RSS,DockModule.FOOTBALL),val saver:Boolean=false,val saverMinutes:Int=5,val swipePages:Boolean=true,val morningBrief:Boolean=true,val briefSeconds:Int=90,val pageSeconds:List<Int> = List(4){30},val hydration:Boolean=true,val waterGoal:Int=2000,val waterReminders:Boolean=false,val waterInterval:Int=60,val adaptiveBrightness:Boolean=false,val brightnessMin:Int=10,val brightnessMax:Int=65,val thermalProtection:Boolean=true,val nowcastAlert:Boolean=true,val eveningBrief:Boolean=true,val footballAlerts:Boolean=true
) {
    fun forDate(now:ZonedDateTime):DockSettings {
        if(!weekendMode || !ProductivityLogic.weekend(now))return this
        fun has(m:DockModule)=m in weekendModules
        return copy(weather=weather && (has(DockModule.WEATHER)||has(DockModule.FORECAST)),agenda=agenda && has(DockModule.AGENDA),fx=fx && has(DockModule.FX),timer=timer && has(DockModule.TIMER),world=world && has(DockModule.WORLD),notes=notes && has(DockModule.NOTES),workProgress=workProgress && has(DockModule.WORK),network=network && has(DockModule.NETWORK),wifi=wifi && has(DockModule.NETWORK),rss=rss && has(DockModule.RSS),football=football && has(DockModule.FOOTBALL),tasks=tasks && has(DockModule.TASKS),week=week && has(DockModule.WEEK),hydration=hydration && has(DockModule.HYDRATION),rest=false)
    }
    fun working(now:ZonedDateTime)=WorkSchedule.working(now,start,end,weekendsOff,holidaysOff,spHolidays)
    companion object {
        /** 3.11: aplica uma única vez o novo layout padrão (ordem e coluna). Tamanhos e demais escolhas são preservados. */
        fun migrateLayout311(p: SharedPreferences) {
            if (p.getBoolean("layout_311", false)) return
            val edit = p.edit().putString("module_order", DashboardLayout.defaultOrder.joinToString(",") { it.name })
            DockModule.entries.forEach { edit.putBoolean("right_" + it.name, it in DashboardLayout.defaultRight) }
            edit.putBoolean("layout_311", true).commit()
        }
        fun read(p: SharedPreferences) = DockSettings(
            p.getBoolean("module_weather", true), p.getBoolean("module_agenda", true), p.getBoolean("module_battery", true), p.getBoolean("module_camera", true),
            p.getBoolean("show_uv", true), p.getBoolean("show_air", true), p.getBoolean("show_sun", true), p.getBoolean("show_countdown", true),
            p.getInt("camera_seconds", 30).coerceIn(10,300), p.getInt("hourly_seconds",60).coerceIn(10,300), p.getInt("daily_seconds",30).coerceIn(10,300),
            p.getBoolean("forecast_alternate", false), p.getInt("day_brightness",65).coerceIn(5,100), p.getInt("night_brightness",15).coerceIn(1,100),
            p.getInt("work_start",ProductivityLogic.DEFAULT_START).coerceIn(0,23), p.getInt("work_end",ProductivityLogic.DEFAULT_END).coerceIn(0,23),
            p.getBoolean("rest_mode",false), p.getBoolean("pixel_shift",true), p.getInt("accent",0).coerceIn(0,5), p.getBoolean("night_mode",true),
            p.getBoolean("adaptive_layout",true), p.getBoolean("meeting_progress",true), p.getBoolean("agenda_tomorrow",true), p.getBoolean("animations",true),
            p.getInt("surface_theme",0).coerceIn(0,2), DashboardLayout.order(p.getString("module_order",null)),
            DockModule.entries.filter { p.getBoolean("right_"+it.name,it in DashboardLayout.defaultRight) }.toSet(),
            DockModule.entries.associateWith { p.getInt("size_"+it.name,100).coerceIn(75,125) },
            p.getBoolean("module_fx",true),p.getBoolean("module_timer",true),p.getBoolean("module_radar",true),p.getBoolean("rain_alert",true),
            p.getBoolean("thermal_alert",true),p.getInt("thermal_threshold",42).coerceIn(35,50),p.getBoolean("show_holidays",true),p.getBoolean("sp_holidays",false),
            p.getBoolean("holidays_off",false),p.getBoolean("weekends_off",ProductivityLogic.DEFAULT_WEEKENDS_OFF),p.getBoolean("start_on_boot",false),p.getBoolean("sleep_screen",false),p.getBoolean("wake_screen",false),p.getBoolean("force_lock",false),
            p.getBoolean("rotate_pages",false),p.getInt("rotate_seconds",30).coerceIn(10,300),p.getBoolean("module_world",true),p.getBoolean("module_notes",true),p.getBoolean("module_work",true),p.getBoolean("module_network",true),p.getBoolean("module_wifi",true),p.getBoolean("module_rss",ProductivityLogic.DEFAULT_INFO),p.getBoolean("module_football",ProductivityLogic.DEFAULT_INFO),p.getBoolean("camera_mini",false), (1..3).filter{!p.getBoolean("panel_"+it,true)}.toSet(),p.getBoolean("filter_news",true),p.getBoolean("module_tasks",true),p.getBoolean("module_week",true),p.getBoolean("weekend_mode",false),DockModule.entries.filter{p.getBoolean("weekend_"+it.name,it in DockSettings().weekendModules)}.toSet(),p.getBoolean("screen_saver",false),p.getInt("saver_minutes",5).coerceIn(1,120),p.getBoolean("swipe_pages",true),p.getBoolean("morning_brief",true),p.getInt("brief_seconds",90).coerceIn(15,300),(0..3).map{i->p.getInt("rotate_page_"+i,p.getInt("rotate_seconds",30)).coerceIn(10,300)},p.getBoolean("module_hydration",true),p.getInt("water_goal",2000).coerceIn(250,6000),p.getBoolean("water_reminders",false),p.getInt("water_interval",60).coerceIn(15,240),p.getBoolean("adaptive_brightness",false),p.getInt("brightness_min",10).coerceIn(1,100),p.getInt("brightness_max",65).coerceIn(1,100),p.getBoolean("thermal_protection",true),p.getBoolean("nowcast_alert",true),p.getBoolean("evening_brief",true),p.getBoolean("football_alerts",true))
    }
}

package com.deskdock.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import com.deskdock.app.util.DockModule
import com.deskdock.app.util.DashboardLayout
import com.deskdock.app.util.DashboardMode
import com.deskdock.app.util.WorkSchedule
import com.deskdock.app.util.ExtraLogic
import com.deskdock.app.util.ProductivityLogic
import com.deskdock.app.data.InfoState
import com.deskdock.app.data.QuickNote
import com.deskdock.app.data.FootballMatch
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import com.deskdock.app.data.DockSettings
import com.deskdock.app.R
import com.deskdock.app.model.*
import com.deskdock.app.util.Agenda
import com.deskdock.app.util.WeatherCode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class DockView(context: Context) : FrameLayout(context) {
    var onRefreshRequested: (() -> Unit)? = null
    var onSettingsRequested: (() -> Unit)? = null
    var onCameraRequested: (() -> Unit)? = null
    var onDiagnosticsRequested: (() -> Unit)? = null
    var onRadarRequested: (() -> Unit)?=null
    var onTimerRequested: (() -> Unit)?=null
    var onHolidaysRequested: (() -> Unit)?=null
    var onNotesRequested:(()->Unit)?=null
    var onWorldRequested:(()->Unit)?=null
    var onNetworkRequested:(()->Unit)?=null
    var onRssRequested:(()->Unit)?=null
    var onFootballRequested:(()->Unit)?=null
    var onPageRequested:(()->Unit)?=null
    var onPageSelected:((Int)->Unit)?=null
    var onBriefRequested:(()->Unit)?=null
    var onWeekRequested:(()->Unit)?=null
    var onTasksRequested:(()->Unit)?=null
    var onSkipRequested:((com.deskdock.app.model.CalendarEvent)->Unit)?=null
    var onWaterAdd:((Int)->Unit)?=null
    var onWaterHistory:(()->Unit)?=null
    var onEnergyRequested:(()->Unit)?=null
    var onLinkRequested:((String)->Unit)?=null
    private var lastLiveKey:String?=null
    private var water=com.deskdock.app.data.HydrationStatus()
    fun updateWater(value:com.deskdock.app.data.HydrationStatus){if(water!=value){water=value;redraw()}}
    private var energy=com.deskdock.app.data.EnergyStatus()
    fun updateEnergy(value:com.deskdock.app.data.EnergyStatus){val previous=energy;energy=value;if(previous.stage!=value.stage || previous.sample?.plugged!=value.sample?.plugged || previous.minutes!=value.minutes)lastState?.let{s->lastSettings?.let{render(s,it,true)}}}
    private var tasks:List<com.deskdock.app.data.DockTask> = emptyList()
    fun updateTasks(value:List<com.deskdock.app.data.DockTask>){if(tasks!=value){tasks=value;redraw()}}
    private var info=InfoState()
    private var notes:List<QuickNote> = emptyList()
    private var zones:List<String> = emptyList()
    private var requestedPage=0
    private var shownPage=0
    fun updateInformation(value:InfoState){if(info!=value){info=value;redraw()}}
    fun updateProductivity(value:List<QuickNote>,cities:List<String>){if(notes!=value || zones!=cities){notes=value;zones=cities;redraw()}}
    fun page()=shownPage
    fun setPage(index:Int){if(requestedPage!=index){requestedPage=index;redraw()}}
    private fun redraw(){lastState?.let{s->lastSettings?.let{render(s,it,false,true)}}}
    private var timerText:TextView?=null
    private var timerValue="Pronto"
    fun updateTimer(value:String) { timerValue=value; if(timerText?.text?.toString()!=value) timerText?.text=value }
    private val locale = Locale("pt", "BR")
    private val zone get() = ZoneId.systemDefault()
    private val shell = column()
    private val header = row()
    private val navigation = row()
    private val body = row()
    val cameraPreviewHost=FrameLayout(context).apply{visibility=GONE;setBackgroundColor(Color.BLACK)}
    private val left = column()
    private val right = column()
    private val leftScroll = scroll(left)
    private val rightScroll = scroll(right)
    private val center = column()
    private val centerScroll = scroll(center)
    private val restScreen = column()
    private var lastState: DashboardState? = null
    private var lastSettings: DockSettings? = null
    private var dailyPage = false
    private var offset = 0
    private var mode: DashboardMode? = null
    private var moduleScale = 1f
    private data class ModuleCache(val view:LinearLayout,val key:List<Any?>)
    private val modules=mutableMapOf<DockModule,ModuleCache>()
    private var restKey:List<Any?>?=null
    private var layoutSignature: PlacementSignature? = null
    private data class PlacementSignature(val order: List<DockModule>, val right: Set<DockModule>, val enabled:Set<DockModule>, val mode: DashboardMode)
    private var foreground = Color.rgb(236,239,244)
    private var muted = Color.rgb(154,166,180)
    private var labelColor = Color.rgb(135,147,162)
    private var panel = Color.rgb(14,19,26)
    private var stroke = Color.rgb(28,36,48)
    private var accent = Color.rgb(141,180,232)
    private val amber = Color.rgb(233,184,114)
    private val coral = Color.rgb(240,147,124)
    private val track = Color.rgb(28,37,50)
    // 3.11: o layout é dimensionado para ~393 dp de altura (Poco F1 em paisagem); só telas menores reduzem o texto.
    private val compact get() = resources.configuration.screenHeightDp < 340
    private val scale get() = if (compact) 0.88f else 1f
    private fun dp(v: Int) = (v * resources.displayMetrics.density + .5f).toInt()
    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun scroll(child: View) = ScrollView(context).apply {
        isFillViewport = false; isVerticalScrollBarEnabled = true; isScrollbarFadingEnabled=false
        addView(child, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private fun color(value: Int, radius: Int = 12, line: Int? = null) = GradientDrawable().apply { setColor(value); cornerRadius = dp(radius).toFloat(); if (line != null) setStroke(dp(1), line) }
    private fun TextView.font(family: String): TextView = apply { typeface = Typeface.create(family, Typeface.NORMAL) }
    private fun label(value: String, size: Float, col: Int = foreground, bold: Boolean = false) = TextView(context).apply {
        text = value; textSize = size * scale * moduleScale; setTextColor(col)
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding = false; breakStrategy = 1
    }
    private fun add(parent: LinearLayout, child: View, top: Int = 0) {
        parent.addView(child, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
    }
    private fun weighted(parent: LinearLayout, child: View, weight: Float, margin: Int = 0) {
        parent.addView(child, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, weight).apply { marginEnd = dp(margin) })
    }
    private fun hydrationPanel(parent:LinearLayout){
        val c=card(parent)
        val pct=if(water.goal>0)(water.today*100/water.goal) else 0
        val top=row();weighted(top,heading("HIDRATAÇÃO"),1f);top.addView(heading(pct.coerceAtMost(999).toString()+"%"));add(c,top)
        val value=row().apply{gravity=Gravity.BOTTOM;setPadding(0,dp(6),0,0)}
        value.addView(label(water.today.toString(),26f,foreground).font("sans-serif-light"))
        value.addView(label(" / "+water.goal+" ml",13f,muted).apply{setPadding(0,0,0,dp(4))})
        add(c,value)
        add(c,bar(pct,if(pct>=100)Color.rgb(125,189,250) else accent,6),8)
        val actions=row();listOf(200,300,500).forEach{ml->weighted(actions,action("+$ml ml"){onWaterAdd?.invoke(ml)},1f,6)};add(c,actions,10)
        add(c,label("Toque no cartão para histórico e outro volume",10.5f,labelColor),8)
        c.setOnClickListener{onWaterHistory?.invoke()}
    }
    private fun heading(value: String) = label(value, 10f, labelColor, true).apply { letterSpacing = .08f }
    private fun card(parent: LinearLayout, tint: Int = panel): LinearLayout = column().apply {
        background = color(tint,12,stroke); setPadding(dp(12),dp(10),dp(12),dp(10)); add(parent,this,if (parent.childCount == 0) 0 else 8)
    }
    private fun action(value: String, click: () -> Unit) = label(value, 14f, foreground, true).apply {
        gravity = Gravity.CENTER; minHeight = dp(40); setPadding(dp(11),dp(4),dp(11),dp(4))
        background = color(panel, 9, stroke); isClickable = true; isFocusable = true; setOnClickListener { click() }
    }
    private fun icon(res: Int, size: Int, tint: Int? = null) = ImageView(context).apply {
        setImageResource(res); if (tint != null) imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private fun iconButton(res: Int, description: String, click: () -> Unit) = FrameLayout(context).apply {
        background = color(panel, 9, stroke); contentDescription = description; isClickable = true; isFocusable = true; setOnClickListener { click() }
        addView(icon(res, 17, Color.rgb(201,210,221)), FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
    }
    private fun bar(percent: Int, fill: Int, height: Int): LinearLayout = row().apply {
        background = color(track, height); val p = percent.coerceIn(0, 100)
        if (p > 0) addView(View(context).apply { background = color(fill, height) }, LinearLayout.LayoutParams(0, dp(height), p.toFloat()))
        if (p < 100) addView(View(context), LinearLayout.LayoutParams(0, dp(height), (100 - p).toFloat()))
    }
    private fun dot(c: Int, size: Int = 7) = View(context).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(6) }
    }
    init {
        setBackgroundColor(Color.rgb(5,7,10))
        shell.setPadding(dp(12),dp(8),dp(12),dp(10))
        addView(shell, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        shell.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        shell.addView(navigation,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(3)})
        shell.addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,0,1f).apply { topMargin = dp(8) })
        body.gravity = Gravity.TOP
        body.addView(leftScroll, LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,1f).apply { marginEnd = dp(10) })
        body.addView(centerScroll, LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,1.22f).apply { marginEnd = dp(10) })
        body.addView(rightScroll, LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,1.06f))
        body.addView(cameraPreviewHost,LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,.75f).apply{marginStart=dp(7)})
        restScreen.gravity = Gravity.CENTER
        restScreen.setBackgroundColor(Color.BLACK)
        addView(restScreen, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        restScreen.visibility = GONE
    }
    fun shiftForBurnInProtection(enabled: Boolean) {
        offset = (offset + 1) % 5
        val dx = if (enabled) dp(offset - 2).toFloat() else 0f
        val dy = if (enabled) dp((offset * 2) % 5 - 2).toFloat() else 0f
        shell.translationX = dx; shell.translationY = dy
        restScreen.translationX = dx; restScreen.translationY = dy
    }
    fun toggleForecast(daily: Boolean) {
        if (dailyPage == daily) return
        dailyPage = daily
        lastState?.let { s -> lastSettings?.let { render(s,it,true) } }
    }
    fun render(s: DashboardState, prefs: DockSettings, force: Boolean = false, contentChanged:Boolean=false) {
        if (!force && !contentChanged && s == lastState && prefs == lastSettings) return
        val time = Instant.ofEpochMilli(s.now).atZone(zone)
        val working = prefs.working(time)
        val night = prefs.night && !working
        foreground = if (night) Color.rgb(175,181,190) else Color.rgb(236,239,244)
        muted = if (night) Color.rgb(125,134,146) else Color.rgb(154,166,180)
        labelColor = if (night) Color.rgb(112,121,133) else Color.rgb(135,147,162)
        panel = if (night) Color.rgb(9,12,16) else when(prefs.theme) { 1 -> Color.rgb(20,20,22); 2 -> Color.rgb(11,14,19); else -> Color.rgb(14,19,26) }
        stroke = if (night) Color.rgb(20,26,34) else when(prefs.theme) { 1 -> Color.rgb(36,36,40); 2 -> Color.rgb(24,30,40); else -> Color.rgb(28,36,48) }
        accent = when (prefs.accent) {
            1 -> Color.rgb(118,176,247); 2 -> Color.rgb(229,179,113); 3 -> Color.rgb(193,169,247)
            4 -> Color.rgb(238,152,157); 5 -> Color.rgb(224,229,235); else -> Color.rgb(141,180,232)
        }
        val validDate = s.agendaDate == time.toLocalDate().toString()
        val current = if(validDate) s else s.copy(events = emptyList(), tomorrowEvents = emptyList())
        val newMode = if(prefs.adaptive && prefs.agenda)
            DashboardLayout.mode(current.events,s.now,prefs.tomorrow,validDate && s.calendar.updated != null && s.calendar.error == null)
            else DashboardMode.NORMAL
        val transition = mode != null && mode != newMode
        mode = newMode
        moduleScale = 1f
        if (night) accent = Color.rgb(Color.red(accent)*2/3,Color.green(accent)*2/3,Color.blue(accent)*2/3)
        val allEnabled = buildSet { add(DockModule.CLOCK); if(prefs.weather) { add(DockModule.WEATHER); add(DockModule.FORECAST) }; if(prefs.agenda) add(DockModule.AGENDA); if(prefs.fx) add(DockModule.FX); if(prefs.timer) add(DockModule.TIMER); if(prefs.world)add(DockModule.WORLD);if(prefs.notes)add(DockModule.NOTES);if(prefs.workProgress)add(DockModule.WORK);if(prefs.network || prefs.wifi)add(DockModule.NETWORK);if(prefs.rss)add(DockModule.RSS);if(prefs.football)add(DockModule.FOOTBALL);if(prefs.tasks)add(DockModule.TASKS);if(prefs.week)add(DockModule.WEEK);if(prefs.hydration)add(DockModule.HYDRATION) }
        val shown=if(prefs.weekendMode && ProductivityLogic.weekend(time))allEnabled.intersect(prefs.weekendModules+DockModule.CLOCK) else allEnabled
        val pages=ProductivityLogic.pages(shown,prefs.hiddenPages)
        val page=if(requestedPage !in pages)0 else requestedPage
        val pageChanged=shownPage!=page
        shownPage=page
        // 3.12: no painel principal em três colunas, o dólar vai para o cabeçalho e libera a coluna do clima.
        val fxInHeader = page == 0 && DockModule.AGENDA in shown && DockModule.FX in shown
        val liveKey = if (prefs.football) info.football?.live?.let { it.id + it.score + it.clock } else null
        val rebuildHeader = force || pageChanged || liveKey != lastLiveKey || lastSettings != prefs || lastState?.battery != s.battery || (fxInHeader && (lastState?.exchange != s.exchange || lastState?.exchangeStatus?.error != s.exchangeStatus.error)) || lastState?.now?.let { prefs.working(Instant.ofEpochMilli(it).atZone(zone)) } != working
        lastState = s; lastSettings = prefs
        if (prefs.rest && !working) {
            shell.visibility = GONE; cameraPreviewHost.visibility=GONE; restScreen.visibility = VISIBLE
            val key=listOf(s.now/60_000,prefs,foreground)
            if(key==restKey && !force)return
            restKey=key;restScreen.removeAllViews()
            val clock = label(time.format(DateTimeFormatter.ofPattern("HH:mm")),76f,foreground).apply { gravity = Gravity.CENTER }
            add(restScreen,clock)
            add(restScreen,label("Modo descanso · toque para configurações",14f,muted).apply { gravity = Gravity.CENTER; setOnClickListener { onSettingsRequested?.invoke() } },10)
            return
        }
        restScreen.visibility = GONE; shell.visibility = VISIBLE
        cameraPreviewHost.visibility=if(page==0 && prefs.camera && prefs.cameraMini)VISIBLE else GONE
        if (rebuildHeader || header.childCount == 0) {
            header.removeAllViews(); navigation.removeAllViews(); navigation.visibility = GONE
            header.minimumHeight = dp(40)
            val brand = row().apply { isClickable = true; contentDescription = "Selecionar painel"; setOnClickListener { onPageRequested?.invoke() } }
            brand.addView(icon(R.drawable.ic_dd_monitor, 18, accent))
            brand.addView(label("DeskDock", 13f, foreground).font("sans-serif-medium").apply { letterSpacing = .04f; setPadding(dp(7),0,dp(12),0) })
            header.addView(brand, LinearLayout.LayoutParams(-2,-2))
            if (pages.size > 1) {
                val tabs = row().apply { background = color(panel, 9, stroke); setPadding(dp(3),dp(3),dp(3),dp(3)) }
                val shortNames = listOf("Principal","Produtividade","Rede","Notícias")
                pages.forEach { i ->
                    tabs.addView(label(shortNames[i], 11.5f, if (i == page) foreground else muted).font(if (i == page) "sans-serif-medium" else "sans-serif").apply {
                        gravity = Gravity.CENTER; setPadding(dp(9),dp(7),dp(9),dp(7)); if (i == page) background = color(Color.rgb(30,42,58), 6)
                        isClickable = true; setOnClickListener { onPageSelected?.invoke(i) }
                    }, LinearLayout.LayoutParams(-2,-2).apply { marginEnd = dp(2) })
                }
                header.addView(tabs, LinearLayout.LayoutParams(-2,-2))
            }
            val hot = energy.stage>=2 || (prefs.thermalAlert && (s.battery.temperatureC ?: -100f)>=prefs.thermalThreshold)
            lastLiveKey = liveKey
            val live = if (prefs.football) info.football?.live else null
            if (live != null && !hot) {
                // 3.14: placar ao vivo do Corinthians em qualquer painel; toque abre Notícias e futebol.
                val pill = row().apply { setPadding(dp(10),0,dp(6),0); contentDescription = "Corinthians ao vivo"; if (3 in pages) { isClickable = true; setOnClickListener { onPageSelected?.invoke(3) } } }
                pill.addView(dot(coral,7))
                fun abbr(name: String, a: String) = a.ifBlank { name.take(3) }.uppercase(locale)
                pill.addView(label(abbr(live.home,live.homeAbbr) + " " + (live.score ?: "×") + " " + abbr(live.away,live.awayAbbr) + (if (live.clock.isNotBlank()) " · " + live.clock else ""), 11.5f, foreground, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                weighted(header, pill, 1f)
            } else weighted(header, label(if (hot) "Bateria quente" else if (working) "" else "Fora do expediente", 11.5f, if (hot) coral else muted, hot).apply { setPadding(dp(10),0,dp(6),0); maxLines = 1 }, 1f)
            if (fxInHeader && live == null) {
                val q = s.exchange
                val stale = q != null && (s.now - q.sourceMillis > 30*60_000L || s.exchangeStatus.error != null)
                val when_ = q?.let { Instant.ofEpochMilli(it.sourceMillis).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm")) }
                val fx = row().apply { contentDescription = "Dólar comercial (compra), AwesomeAPI" + (when_?.let { ", cotação de $it" } ?: ""); setPadding(0,0,dp(12),0) }
                fx.addView(label("US$",11.5f,labelColor,true))
                fx.addView(label(q?.let { String.format(locale,"%.4f",it.bid) } ?: "—",12.5f,if (stale) amber else foreground).font("sans-serif-medium").apply { setPadding(dp(5),0,0,0) })
                if (stale && when_ != null) fx.addView(label(" · " + when_,10.5f,amber))
                header.addView(fx, LinearLayout.LayoutParams(-2,-2))
            }
            if (prefs.battery) {
                val b = s.battery
                val plug = when (energy.sample?.plugged ?: b.charging) { false -> " · bateria"; else -> "" }
                val value = (b.percent?.let { "$it%" } ?: "—") + (b.temperatureC?.let { " · " + String.format(locale,"%.0f°",it) } ?: "") + plug + (if (energy.stage > 0) " · proteção " + energy.stage else "")
                val tone = if (energy.stage >= 2) coral else muted
                val battery = row().apply { isClickable = true; contentDescription = "Energia e bateria"; setPadding(0,0,dp(4),0); setOnClickListener { onEnergyRequested?.invoke() } }
                battery.addView(icon(R.drawable.ic_dd_battery, 16, tone))
                battery.addView(label(value, 11.5f, tone).apply { setPadding(dp(5),0,0,0) })
                header.addView(battery, LinearLayout.LayoutParams(-2,-2))
            }
            fun button(res: Int, description: String, click: () -> Unit) = header.addView(iconButton(res, description, click), LinearLayout.LayoutParams(dp(40), dp(36)).apply { marginStart = dp(5) })
            if (prefs.morningBrief) button(R.drawable.ic_dd_brief, "Resumo do expediente") { onBriefRequested?.invoke() }
            if (prefs.camera) button(R.drawable.ic_dd_camera, "Câmeras") { onCameraRequested?.invoke() }
            if (prefs.radar && !prefs.weather) button(R.drawable.ic_dd_radar, "Radar de chuva") { onRadarRequested?.invoke() }
            button(R.drawable.ic_dd_pulse, "Status e diagnóstico") { onDiagnosticsRequested?.invoke() }
            button(R.drawable.ic_dd_sliders, "Ajustes") { onSettingsRequested?.invoke() }
        }
        val enabled=shown.intersect(ProductivityLogic.groups[page])
        val placement = DashboardLayout.place(prefs.order,prefs.rightModules,enabled)
        val signature = PlacementSignature(prefs.order,prefs.rightModules,enabled,newMode)
        val changed = layoutSignature != signature
        layoutSignature = signature
        // 3.11: no painel principal a agenda ocupa uma coluna central própria.
        val centerList = if (page == 0 && DockModule.AGENDA in enabled) listOf(DockModule.AGENDA) else emptyList()
        val inHeader = if (fxInHeader) setOf(DockModule.FX) else emptySet()
        val leftList = placement.left - centerList.toSet() - inHeader
        val rightList = placement.right - centerList.toSet() - inHeader
        val oldLeft = if(changed) 0 else leftScroll.scrollY
        val oldCenter = if(changed) 0 else centerScroll.scrollY
        val oldRight = if(changed) 0 else rightScroll.scrollY
        leftScroll.visibility = if(leftList.isEmpty()) GONE else VISIBLE
        centerScroll.visibility = if(centerList.isEmpty()) GONE else VISIBLE
        rightScroll.visibility = if(rightList.isEmpty()) GONE else VISIBLE
        val focused = page==0 && (newMode == DashboardMode.MEETING || newMode == DashboardMode.UPCOMING)
        val three = centerList.isNotEmpty()
        val leftWeight = if (three && focused) .8f else 1f
        val centerWeight = if (focused) 1.55f else 1.22f
        val rightWeight = if (three) .9f else 1.06f
        if (changed || force) {
            leftScroll.layoutParams = LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,leftWeight).apply { marginEnd = if (three || rightList.isNotEmpty()) dp(10) else 0 }
            centerScroll.layoutParams = LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,centerWeight).apply { marginEnd = if (rightList.isNotEmpty()) dp(10) else 0 }
            rightScroll.layoutParams = LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,rightWeight)
        }
        fun buildModule(parent: LinearLayout,module: DockModule) {
            moduleScale = (prefs.sizes[module] ?: 100) / 100f
            when(module) {
                DockModule.CLOCK -> {
                    add(parent,label(time.format(DateTimeFormatter.ofPattern("HH:mm")),if(focused) 60f else if(page!=0) 56f else 78f,foreground).font("sans-serif-light").apply { letterSpacing = -.02f })
                    add(parent,label(time.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM",locale)).replaceFirstChar { it.uppercase(locale) },if(focused) 13.5f else 15f,foreground).font("sans-serif-medium"),6)
                    if(prefs.holidays) {
                        val holiday=WorkSchedule.holiday(time.toLocalDate(),prefs.spHolidays)
                        val next=(WorkSchedule.holidays(time.year,prefs.spHolidays)+WorkSchedule.holidays(time.year+1,prefs.spHolidays)).firstOrNull{!it.date.isBefore(time.toLocalDate())}
                        val message=holiday?.let{"Feriado · "+it.name} ?: next?.let{"Próximo feriado · "+it.date.format(DateTimeFormatter.ofPattern("dd/MM"))+" · "+it.name} ?: "Feriados"
                        add(parent,label(message,11.5f,if(holiday!=null) accent else muted).apply{setOnClickListener{onHolidaysRequested?.invoke()}},4)
                    }
                    if(page==0 && prefs.world && !focused) {
                        val others=zones.filter{it!=zone.id}.take(2)
                        if(others.isNotEmpty()) {
                            val line=row().apply{gravity=Gravity.TOP;setOnClickListener{onWorldRequested?.invoke()}}
                            others.forEach{id->runCatching{
                                val t=Instant.ofEpochMilli(s.now).atZone(ZoneId.of(id));val cell=column()
                                cell.addView(label(ProductivityLogic.city(id).uppercase(locale),10f,labelColor,true).apply{letterSpacing=.08f})
                                cell.addView(label(t.format(DateTimeFormatter.ofPattern("HH:mm")),17f,foreground).font("sans-serif-medium").apply{setPadding(0,dp(3),0,0)})
                                line.addView(cell,LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(20)})
                            }}
                            add(parent,line,12)
                        }
                    }
                }
                DockModule.WEATHER -> weather(parent,current,prefs)
                DockModule.FORECAST -> forecast(parent,current.weather,prefs)
                DockModule.AGENDA -> agenda(parent,current,prefs,validDate,focused)
                DockModule.FX -> exchange(parent,current)
                DockModule.TIMER -> timer(parent)
                DockModule.WORLD -> world(parent,s.now)
                DockModule.NOTES -> notePanel(parent,s.now)
                DockModule.WORK -> work(parent,prefs,time)
                DockModule.NETWORK -> network(parent,prefs,s.now)
                DockModule.RSS -> rss(parent,s.now)
                DockModule.FOOTBALL -> football(parent,s.now)
                DockModule.TASKS -> taskPanel(parent)
                DockModule.WEEK -> weekPanel(parent,current)
                DockModule.HYDRATION -> hydrationPanel(parent)
            }
            moduleScale = 1f
        }
        fun key(module:DockModule):List<Any?> {
            val common=listOf(prefs,foreground,muted,panel,accent)
            val data:List<Any?> = when(module){
                DockModule.CLOCK -> listOf(s.now/60_000,focused,zones,page)
                DockModule.WEATHER -> listOf(current.rainSoon,current.rainSoon?.let{s.now/60_000},current.weather,current.weatherStatus,current.location,current.weather?.let{s.now-it.updatedAtMillis>45*60_000L},current.weather?.let{ExtraLogic.heavyRain(it.hourly,s.now)})
                DockModule.FORECAST -> listOf(current.weather,dailyPage)
                DockModule.AGENDA -> listOf(current.events,current.tomorrowEvents,current.calendar.loading,current.calendar.error,current.calendar.updated!=null,if(current.calendar.error!=null)current.calendar.updated else null,current.calendarSource,validDate,focused,s.now/60_000,current.weekEvents)
                DockModule.FX -> listOf(current.exchange,current.exchangeStatus,current.exchange?.let{s.now-it.sourceMillis>30*60_000L})
                DockModule.TIMER -> emptyList()
                DockModule.WORLD -> listOf(zones,s.now/60_000)
                DockModule.NOTES -> listOf(notes,s.now/60_000)
                DockModule.WORK -> listOf(s.now/60_000)
                DockModule.NETWORK -> listOf(info.network,s.now/60_000)
                DockModule.RSS -> listOf(info.news,info.newsAt,info.newsError,s.now/300_000)
                DockModule.FOOTBALL -> listOf(info.football,info.footballAt,info.footballError,info.news)
                DockModule.TASKS -> listOf(tasks)
                DockModule.WEEK -> listOf(current.weekEvents,current.calendar.error,current.calendar.updated,s.now/60_000)
                DockModule.HYDRATION -> listOf(water)
            }
            return common+data
        }
        fun reconcile(parent:LinearLayout,order:List<DockModule>) {
            order.forEachIndexed{index,module->
                val k=key(module)
                val old=modules[module]
                val view=if(old!=null && old.key==k && !force)old.view else {
                    old?.view?.let{(it.parent as? LinearLayout)?.removeView(it)}
                    val next=column()
                    buildModule(next,module)
                    modules[module]=ModuleCache(next,k)
                    next
                }
                if(view.parent!==parent || parent.indexOfChild(view)!=index) {
                    (view.parent as? LinearLayout)?.removeView(view)
                    parent.addView(view,index.coerceAtMost(parent.childCount),LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
                }
            }
        }
        val displayed=(placement.left+placement.right).toSet()
        (modules.keys-displayed).forEach{module->
            modules.remove(module)?.view?.let{(it.parent as? LinearLayout)?.removeView(it)}
            if(module==DockModule.TIMER)timerText=null
        }
        reconcile(left,leftList);reconcile(center,centerList);reconcile(right,rightList)
        if(changed || force){
            leftScroll.post { leftScroll.scrollTo(0,oldLeft) }
            centerScroll.post { centerScroll.scrollTo(0,oldCenter) }
            rightScroll.post { rightScroll.scrollTo(0,oldRight) }
        }
        if(prefs.animations && (transition || pageChanged || (changed && force))) {
            body.animate().cancel(); body.alpha = .78f
            body.animate().alpha(1f).setDuration(220).start()
        } else if(!prefs.animations) { body.animate().cancel(); body.alpha = 1f }
    }
    private fun categoryColor(key: String) = when (com.deskdock.app.util.ReminderCategory.from(key)) {
        com.deskdock.app.util.ReminderCategory.MEDICINE -> Color.rgb(193,169,247)
        com.deskdock.app.util.ReminderCategory.WATER -> Color.rgb(125,189,250)
        com.deskdock.app.util.ReminderCategory.MEETING -> amber
        com.deskdock.app.util.ReminderCategory.BREAK -> coral
        com.deskdock.app.util.ReminderCategory.TASK -> accent
        else -> labelColor
    }
    private fun taskPanel(parent:LinearLayout){
        val c=card(parent)
        val pending=com.deskdock.app.data.TaskStore.ordered(tasks).filter{!it.done}
        val top=row();weighted(top,heading("TAREFAS"),1f);top.addView(heading(pending.size.toString()+" PENDENTES · "+tasks.count{it.done}+" CONCLUÍDAS"));add(c,top)
        val today=java.time.LocalDate.now(zone).toString()
        if(pending.isEmpty())add(c,label("Nenhuma tarefa pendente",14f,muted),7)
        pending.take(6).forEach{t->
            val r=row().apply{setPadding(0,dp(5),0,dp(5))}
            r.addView(dot(when(t.priority){2->coral;1->accent;else->labelColor},7))
            weighted(r,label(t.title,13.5f,foreground,t.priority==2).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END},1f)
            if(t.due.isNotBlank()){
                val late=t.due<today
                val text=when{t.due==today->"hoje";late->"venceu "+t.due.substring(8,10)+"/"+t.due.substring(5,7);else->t.due.substring(8,10)+"/"+t.due.substring(5,7)}
                r.addView(label(text,11f,if(late)amber else if(t.due==today)accent else muted,late||t.due==today).apply{setPadding(dp(8),0,0,0)})
            }
            add(c,r,2)
        }
        if(pending.size>6)add(c,label("Mais "+(pending.size-6)+" pendentes",11f,labelColor),4)
        add(c,action("Gerenciar tarefas"){onTasksRequested?.invoke()},8)
    }
    private fun weekPanel(parent:LinearLayout,s:DashboardState){
        val c=card(parent)
        val top=row();weighted(top,heading("SEMANA"),1f);top.addView(heading(s.weekEvents.size.toString()+" COMPROMISSOS"));add(c,top)
        val date=Instant.ofEpochMilli(s.now).atZone(zone).toLocalDate()
        val counts=(0..6).map{i->
            val d=date.plusDays(i.toLong());val start=d.atStartOfDay(zone).toInstant().toEpochMilli();val end=d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            d to s.weekEvents.count{DashboardLayout.overlaps(it.startMillis,it.endMillis,start,end)}
        }
        val max=counts.maxOf{it.second}.coerceAtLeast(4)
        counts.forEachIndexed{i,(d,n)->
            val r=row().apply{setPadding(0,dp(4),0,dp(4))}
            r.addView(label(d.format(DateTimeFormatter.ofPattern("EEE dd",locale)).replace(".",""),12f,if(i==0)foreground else muted,i==0),LinearLayout.LayoutParams(dp(58),-2))
            weighted(r,bar(n*100/max,if(i==0)accent else Color.rgb(74,94,122),6),1f)
            r.addView(label(if(n==0)"—" else n.toString(),12f,if(n==0)labelColor else foreground,true).apply{gravity=Gravity.END},LinearLayout.LayoutParams(dp(28),-2))
            add(c,r)
        }
        add(c,action("Ver semana e ignoradas"){onWeekRequested?.invoke()},8)
    }
    private fun world(parent:LinearLayout,now:Long){
        val c=card(parent)
        add(c,heading("RELÓGIOS INTERNACIONAIS"))
        if(zones.isEmpty())add(c,label("Toque para adicionar cidades",14f,muted),6)
        val instant=Instant.ofEpochMilli(now)
        val localOffset=zone.rules.getOffset(instant).totalSeconds
        zones.forEach{id->runCatching{
            val z=ZoneId.of(id);val t=instant.atZone(z)
            val diff=(z.rules.getOffset(instant).totalSeconds-localOffset)/60
            val rel=when{diff==0->"mesmo horário";else->(if(diff>0)"+" else "−")+(kotlin.math.abs(diff)/60)+(if(kotlin.math.abs(diff)%60!=0)":"+String.format(locale,"%02d",kotlin.math.abs(diff)%60) else "")+" h"}
            val line=row().apply{setPadding(0,dp(6),0,dp(4))}
            val name=column()
            name.addView(label(ProductivityLogic.city(id),13.5f,foreground).font("sans-serif-medium"))
            name.addView(label(t.format(DateTimeFormatter.ofPattern("EEE dd/MM",locale)).replace(".","")+" · "+rel,10.5f,labelColor).apply{setPadding(0,dp(2),0,0)})
            weighted(line,name,1f)
            line.addView(label(t.format(DateTimeFormatter.ofPattern("HH:mm")),24f,foreground).font("sans-serif-light"))
            add(c,line,2)
        }}
        c.setOnClickListener{onWorldRequested?.invoke()}
    }
    private fun notePanel(parent:LinearLayout,now:Long){
        val c=card(parent)
        val top=row();weighted(top,heading("LEMBRETES E ANOTAÇÕES"),1f);if(notes.isNotEmpty())top.addView(heading(notes.size.toString()));add(c,top)
        if(notes.isEmpty())add(c,label("Toque para adicionar",14f,muted),6)
        notes.take(6).forEach{n->
            val r=row().apply{gravity=Gravity.TOP;setPadding(0,dp(5),0,dp(4))}
            r.addView(dot(categoryColor(n.category),7).apply{(layoutParams as LinearLayout.LayoutParams).topMargin=dp(5)})
            val text=column()
            text.addView(label(n.text,13.5f,foreground).font("sans-serif-medium").apply{maxLines=2;ellipsize=TextUtils.TruncateAt.END})
            if(n.due>0){
                val whenText=Instant.ofEpochMilli(n.due).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
                val state=if(n.pendingAt>0)"Pendente" else if(n.notified)"Encerrado" else "Programado"
                text.addView(label(state+" · "+com.deskdock.app.util.ReminderCategory.from(n.category).label+" · "+whenText,10.5f,if(n.pendingAt>0 || (n.due<=now && !n.notified))amber else labelColor).apply{setPadding(0,dp(2),0,0)})
            }
            weighted(r,text,1f)
            add(c,r,2)
        }
        if(notes.size>6)add(c,label("Mais "+(notes.size-6)+" · toque para gerenciar",11f,labelColor),4)
        c.setOnClickListener{onNotesRequested?.invoke()}
    }
    private fun work(parent:LinearLayout,prefs:DockSettings,time:java.time.ZonedDateTime){
        val c=card(parent)
        val w=ProductivityLogic.work(time,prefs.start,prefs.end,prefs.working(time))
        val top=row();weighted(top,heading("EXPEDIENTE"),1f);if(w!=null)top.addView(heading(w.percent.toString()+"%"));add(c,top)
        if(w==null){
            add(c,label("Fora do expediente",16f,muted).font("sans-serif-medium"),6)
            WorkSchedule.nextStart(time,prefs.start,prefs.end,prefs.weekendsOff,prefs.holidaysOff,prefs.spHolidays)?.let{
                add(c,label("Próximo início · "+it.format(DateTimeFormatter.ofPattern("EEE dd/MM · HH:mm",locale)),11f,muted),4)
            }
            return
        }
        add(c,label(Agenda.duration(w.remaining)+" restantes",18f,foreground).font("sans-serif-medium"),5)
        add(c,bar(w.percent,accent,6).apply{contentDescription=w.percent.toString()+"% do expediente"},8)
        add(c,label(String.format(locale,"%02d:00 – %02d:00",prefs.start,prefs.end)+" · "+(if(prefs.weekendsOff)"seg a sex" else "todos os dias"),11f,muted),6)
    }
    private fun signalBars(rssi:Int?):LinearLayout = row().apply{
        gravity=Gravity.BOTTOM
        val level=when{rssi==null->0;rssi>=-55->4;rssi>=-67->3;rssi>=-75->2;else->1}
        (1..4).forEach{i->addView(View(context).apply{background=color(if(i<=level)accent else track,1)},LinearLayout.LayoutParams(dp(4),dp(3+i*3)).apply{marginEnd=dp(2)})}
    }
    private fun network(parent:LinearLayout,prefs:DockSettings,now:Long){
        val c=card(parent)
        add(c,heading("CONECTIVIDADE"))
        val h=info.network;val n=h.current
        if(n==null){add(c,label("Aguardando medição",14f,muted),6);c.setOnClickListener{onNetworkRequested?.invoke()};return}
        if(prefs.network){
            val ok=n.validated
            val status=row().apply{setPadding(0,dp(8),0,0)}
            status.addView(dot(if(ok)accent else coral,9))
            status.addView(label(if(ok)"Internet conectada" else "Sem internet validada",17f,if(ok)foreground else coral).font("sans-serif-medium"))
            add(c,status)
            val latency=row().apply{gravity=Gravity.BOTTOM;setPadding(0,dp(8),0,0)}
            latency.addView(label(n.latency?.toString() ?: "—",34f,foreground).font("sans-serif-light"))
            latency.addView(label(if(n.latency!=null)" ms · resposta HTTPS" else " latência indisponível",12f,muted).apply{setPadding(dp(4),0,0,dp(5))})
            add(c,latency)
            add(c,label("Quedas observadas: "+h.outages.size+(h.downSince?.let{" · sem conexão há "+Agenda.duration(now-it)} ?: "")+(h.outages.lastOrNull()?.let{" · última "+stamp(it.first)} ?: ""),11.5f,if(h.downSince!=null)coral else muted),6)
        }
        if(prefs.wifi){
            val wifi=row().apply{setPadding(0,dp(10),0,0)}
            wifi.addView(signalBars(if(n.wifi)n.rssi else null))
            val strength=n.rssi?.let{when{it>=-55->"Excelente";it>=-67->"Boa";it>=-75->"Regular";else->"Fraca"}}
            wifi.addView(label(if(!n.wifi)"Wi-Fi não ativo" else n.rssi?.let{"Wi-Fi · $it dBm · "+strength} ?: "Wi-Fi · sinal indisponível",13.5f,foreground).apply{setPadding(dp(8),0,0,0)})
            add(c,wifi)
        }
        add(c,label(if(now-n.at>90_000)"Última amostra desatualizada · "+stamp(n.at) else "Medido às "+stamp(n.at)+" · toque para ver o histórico",10.5f,if(now-n.at>90_000)amber else labelColor),9)
        c.setOnClickListener{onNetworkRequested?.invoke()}
    }
    private fun ago(at:Long,now:Long):String{
        val m=((now-at)/60_000L).coerceAtLeast(0)
        return when{m<1->"agora";m<60->"há $m min";m<24*60->"há "+(m/60)+" h";else->Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM"))}
    }
    private fun openable(view:View,link:String?){
        if(link==null)return
        view.isClickable=true;view.isFocusable=true;view.contentDescription="Abrir notícia no navegador"
        view.setOnClickListener{onLinkRequested?.invoke(link)}
    }
    private fun rss(parent:LinearLayout,now:Long){
        val c=card(parent)
        val top=row();weighted(top,heading("NOTÍCIAS"),1f);info.newsAt?.let{top.addView(heading("ATUALIZADO "+stamp(it)))};add(c,top)
        if(info.news.isEmpty()){
            add(c,label(info.newsError ?: "Aguardando fontes",14f,muted),6)
            add(c,action("Configurar fontes RSS"){onRssRequested?.invoke()},8)
        }
        info.news.take(6).forEach{n->
            val item=column().apply{setPadding(0,dp(9),0,dp(2))}
            val meta=row()
            meta.addView(label(n.source.uppercase(locale),9.5f,if(n.title.contains("Corinthians",true))amber else accent,true).apply{letterSpacing=.06f})
            n.at?.let{meta.addView(label("  ·  "+ago(it,now),10f,labelColor))}
            item.addView(meta)
            item.addView(label(n.title,14f,foreground).font("sans-serif-medium").apply{maxLines=3;ellipsize=TextUtils.TruncateAt.END;setPadding(0,dp(3),0,0)})
            openable(item,n.link)
            add(c,item)
        }
        if(info.news.isNotEmpty() && info.newsError!=null)add(c,label(info.newsError.orEmpty(),10.5f,amber),6)
        if(info.news.isNotEmpty())add(c,label("Toque na manchete para abrir · toque longo aqui para configurar as fontes",10f,labelColor),9)
        c.setOnLongClickListener{onRssRequested?.invoke();true}
    }
    private fun football(parent:LinearLayout,now:Long){
        val f=info.football
        val c=card(parent)
        val top=row();weighted(top,heading("CORINTHIANS"),1f)
        if(f?.position!=null)top.addView(heading("BRASILEIRÃO · "+f.position+"º · "+(f.points?.toString() ?: "—")+" PTS"))
        add(c,top)
        if(f==null){
            add(c,label(info.footballError ?: "Aguardando dados",14f,muted),6)
            add(c,action("Atualizar Corinthians"){onFootballRequested?.invoke()},8)
            c.setOnLongClickListener{onFootballRequested?.invoke();true}
            return
        }
        val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun block(title:String,m:FootballMatch,tone:Int,big:Boolean){
            val box=column().apply{
                if(big){background=color(Color.rgb(20,27,37),10,Color.rgb(42,52,66));setPadding(dp(12),dp(10),dp(12),dp(10))} else setPadding(0,dp(4),0,dp(2))
            }
            val head=row();head.addView(dot(tone,6))
            weighted(head,label(title+(if(m.competition.isNotBlank())" · "+m.competition.uppercase(locale) else ""),9.5f,tone,true).apply{letterSpacing=.06f;maxLines=1;ellipsize=TextUtils.TruncateAt.END},1f)
            box.addView(head)
            val line=row().apply{setPadding(0,dp(6),0,0)}
            weighted(line,label(m.home,if(big)15f else 13.5f,foreground,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END;gravity=Gravity.END},1f)
            line.addView(label(m.score ?: "×",if(big)22f else 15f,if(m.score!=null)foreground else muted).font("sans-serif-medium").apply{setPadding(dp(10),0,dp(10),0)})
            weighted(line,label(m.away,if(big)15f else 13.5f,foreground,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END},1f)
            box.addView(line)
            val whenText=if(m.status=="IN_PLAY")(m.clock.ifBlank{"em andamento"}+" · dados da ESPN")
                else Instant.ofEpochMilli(m.date).atZone(zone).format(DateTimeFormatter.ofPattern("EEE dd/MM · HH:mm",locale)).replace(".","")
            box.addView(label(whenText,10.5f,if(m.status=="IN_PLAY")coral else muted).apply{gravity=Gravity.CENTER_HORIZONTAL;setPadding(0,dp(4),0,0)},LinearLayout.LayoutParams(-1,-2))
            add(c,box,8)
        }
        f.live?.let{block("AO VIVO",it,coral,true)}
        if(f.live==null)f.next?.let{m->
            val day=Instant.ofEpochMilli(m.date).atZone(zone).toLocalDate()
            block(if(day==today)"HOJE" else if(day==today.plusDays(1))"AMANHÃ" else "PRÓXIMO JOGO",m,if(day==today)amber else accent,true)
        }
        f.last?.let{block("ÚLTIMO RESULTADO",it,labelColor,false)}
        val more=f.upcoming.filter{it!=f.next}.take(3)
        if(more.isNotEmpty()){
            add(c,heading("CALENDÁRIO"),10)
            more.forEach{m->
                val r=row()
                r.addView(label(Instant.ofEpochMilli(m.date).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm")),11.5f,muted,true),LinearLayout.LayoutParams(dp(82),-2))
                val home=m.home.contains("Corinthians",true)
                weighted(r,label("vs "+(if(home)m.away else m.home)+" · "+(if(home)"casa" else "fora")+" · "+m.competition,12.5f,foreground).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END},1f)
                add(c,r,5)
            }
        }
        if(f.last==null && f.next==null && f.live==null)add(c,label("Nenhum jogo encontrado no período consultado",12f,muted),6)
        val status=listOfNotNull(info.footballAt?.let{"ESPN · "+stamp(it)},info.footballError).joinToString(" · ")
        if(status.isNotBlank())add(c,label(status,10.5f,if(info.footballError!=null)amber else labelColor),8)
        val headlines=info.news.filter{it.title.contains("Corinthians",true)}.take(3)
        if(headlines.isNotEmpty()){
            add(c,heading("MANCHETES"),10)
            headlines.forEach{n->
                val item=label(n.title,13f,foreground).apply{maxLines=2;ellipsize=TextUtils.TruncateAt.END}
                openable(item,n.link)
                add(c,item,6)
            }
        }
        c.setOnLongClickListener{onFootballRequested?.invoke();true}
    }
    private fun exchange(parent:LinearLayout,s:DashboardState) {
        val c=card(parent)
        val q=s.exchange
        val stale=q!=null && (s.now-q.sourceMillis>30*60_000L || s.exchangeStatus.error!=null)
        val r=row().apply{gravity=Gravity.BOTTOM}
        val value=column()
        value.addView(heading("DÓLAR · USD/BRL"))
        value.addView(label(q?.let{"R$ "+String.format(locale,"%.4f",it.bid)} ?: "—",19f,foreground).font("sans-serif-medium").apply{setPadding(0,dp(3),0,0)})
        weighted(r,value,1f)
        val source=q?.let{Instant.ofEpochMilli(it.sourceMillis).atZone(zone).format(DateTimeFormatter.ofPattern(if(stale)"dd/MM HH:mm" else "HH:mm"))}
        val meta=column().apply{gravity=Gravity.END}
        meta.addView(label(when{
            stale -> "última · "+source
            q!=null -> "compra · "+source
            s.exchangeStatus.loading -> "atualizando…"
            else -> "indisponível"
        },10.5f,if(stale) amber else labelColor))
        meta.addView(label("AwesomeAPI",9.5f,labelColor).apply{setPadding(0,dp(2),0,0)})
        r.addView(meta)
        add(c,r)
    }
    private fun timer(parent:LinearLayout) {
        val c=card(parent)
        add(c,heading("TEMPORIZADOR"))
        timerText=label(timerValue,26f,foreground).font("sans-serif-light").also{add(c,it,6)}
        add(c,label("Toque para iniciar, pausar ou cancelar",10.5f,labelColor),6)
        c.setOnClickListener{onTimerRequested?.invoke()}
    }
    private fun degree(value: Int?) = value?.let { "$it°" } ?: "—"
    private fun percent(value: Int?) = value?.let { "$it%" } ?: "—"
    private fun weatherIcon(code: Int?, day: Boolean?): Int = when {
        code == null -> R.drawable.wx_cloudy
        code == 0 -> if (day == false) R.drawable.wx_clear_night else R.drawable.wx_clear_day
        code in 1..2 -> if (day == false) R.drawable.wx_partly_night else R.drawable.wx_partly_day
        code == 3 -> R.drawable.wx_cloudy
        code in 45..48 -> R.drawable.wx_fog
        code in 71..77 || code in 85..86 -> R.drawable.wx_snow
        code >= 95 -> R.drawable.wx_storm
        code >= 51 -> R.drawable.wx_rain
        else -> R.drawable.wx_cloudy
    }
    private fun weather(parent: LinearLayout,s: DashboardState,prefs: DockSettings) {
        val w = s.weather
        val c = card(parent)
        val top = row()
        val place = if (s.location.startsWith("Pirituba")) "PIRITUBA" else if (s.location.isBlank()) "CLIMA" else "LOCAL ATUAL"
        weighted(top,heading(place),1f)
        if (prefs.radar) {
            val chip = row().apply {
                background = color(Color.TRANSPARENT,7,Color.rgb(42,52,66)); setPadding(dp(8),dp(5),dp(9),dp(5))
                isClickable = true; isFocusable = true; contentDescription = "Abrir radar de chuva"; setOnClickListener { onRadarRequested?.invoke() }
            }
            chip.addView(icon(R.drawable.ic_dd_radar,13,Color.rgb(201,210,221)))
            chip.addView(label("Radar",11f,Color.rgb(201,210,221)).apply { setPadding(dp(4),0,0,0) })
            top.addView(chip)
        }
        add(c,top)
        val main = row()
        main.addView(icon(weatherIcon(w?.weatherCode,w?.isDay),30))
        main.addView(label(degree(w?.temperatureC),32f,foreground).font("sans-serif-light").apply { setPadding(dp(8),0,dp(8),0) })
        val detail = column()
        detail.addView(label(w?.weatherCode?.let { WeatherCode.labelPtBr(it) } ?: "Clima indisponível",11.5f,foreground,true).apply { maxLines = 2 })
        detail.addView(label("Sens. " + degree(w?.feelsLikeC),11f,muted).apply { setPadding(0,dp(2),0,0) })
        detail.addView(label(degree(w?.todayMinC) + " / " + degree(w?.todayMaxC),11f,muted).apply { setPadding(0,dp(1),0,0) })
        weighted(main,detail,1f)
        add(c,main,5)
        if (w != null) {
            val stats = mutableListOf("CHUVA" to percent(w.rainChance), "UMID." to percent(w.humidityPercent))
            if (prefs.uv) stats.add("UV" to (w.uvIndex?.let { String.format(locale,"%.0f",it) } ?: "—"))
            if (prefs.air) stats.add("AQI" to (w.airQualityIndex?.toString() ?: "—"))
            val grid = row()
            stats.forEach { (k,v) ->
                val cell = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                cell.addView(label(k,9.5f,labelColor,true))
                cell.addView(label(v,12.5f,foreground,true).apply { setPadding(0,dp(2),0,0) })
                weighted(grid,cell,1f)
            }
            add(c,grid,7)
        }
        val stale = w != null && (s.now - w.updatedAtMillis > 45*60_000L || s.weatherStatus.error != null)
        val text = when {
            stale -> "Dados desatualizados · " + stamp(w?.updatedAtMillis)
            s.weatherStatus.loading -> "Atualizando clima…"
            s.weatherStatus.error != null -> s.weatherStatus.error
            w != null -> (if (prefs.sun) "Sol " + (w.sunrise ?: "—") + "–" + (w.sunset ?: "—") + " · " else "") + "Open-Meteo " + stamp(w.updatedAtMillis)
            else -> "Aguardando dados meteorológicos"
        }
        add(c,label(text,10.5f,if (stale || s.weatherStatus.error != null) amber else labelColor),7)
        if (prefs.rainAlert && w != null && !stale) {
            val warning = ExtraLogic.heavyRain(w.hourly,s.now)
            if (warning != null) {
                val tone = Color.rgb(242,197,138)
                val alert = row().apply { background = color(Color.rgb(42,31,20),8); setPadding(dp(8),dp(6),dp(8),dp(6)) }
                alert.addView(icon(R.drawable.ic_dd_warning,13,tone))
                weighted(alert,label("Chuva forte prevista · " + warning.hour,11f,tone,true).apply { setPadding(dp(6),0,0,0) },1f)
                add(c,alert,7)
            }
        }
        // 3.17: chuva prevista no ponto do painel (nowcast). Toque abre o radar.
        val soon = s.rainSoon
        if (prefs.nowcastAlert && soon?.minutes != null && soon.error == null) {
            val left = soon.minutes - ((s.now - soon.checkedAt) / 60_000L).toInt()
            if (left > -30) {
                val tone = Color.rgb(157,196,247)
                val chip = row().apply { background = color(Color.rgb(20,32,50),8); setPadding(dp(8),dp(6),dp(8),dp(6)); isClickable = true; contentDescription = "Abrir radar"; setOnClickListener { onRadarRequested?.invoke() } }
                chip.addView(icon(R.drawable.wx_rain,14))
                weighted(chip,label((if (left <= 5) "Chuva chegando" else "Chuva em ~$left min") + (soon.intensity?.let { " · $it" } ?: ""),11f,tone,true).apply { setPadding(dp(6),0,0,0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END },1f)
                add(c,chip,7)
            }
        }
    }
    private fun forecast(parent: LinearLayout,w: WeatherSnapshot?,prefs: DockSettings) {
        val c = card(parent).apply { setPadding(dp(12),dp(8),dp(12),dp(8)) }
        if (w == null) { add(c,heading("PREVISÃO")); add(c,label("Previsão indisponível",13f,muted),5); return }
        fun strip(title: String, items: List<Triple<String,Int,Pair<String,String>>>) {
            add(c,heading(title),if (c.childCount == 0) 0 else 7)
            val r = row().apply { gravity = Gravity.TOP }
            items.forEach { (top,res,v) ->
                val cell = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                cell.addView(label(top,10f,muted))
                cell.addView(icon(res,15).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(3) })
                cell.addView(label(v.first,11.5f,foreground,true).apply { setPadding(0,dp(3),0,0) })
                cell.addView(label(v.second,9.5f,accent).apply { setPadding(0,dp(1),0,0) })
                weighted(r,cell,1f)
            }
            add(c,r,5)
        }
        if (!prefs.alternate || !dailyPage) strip("PRÓXIMAS HORAS", w.hourly.take(6).map { Triple(it.hour.take(2) + "h", weatherIcon(it.weatherCode,it.isDay), degree(it.temperatureC) to percent(it.rainChance)) })
        if (!prefs.alternate || dailyPage) strip("PRÓXIMOS DIAS", w.nextDays.map { Triple(it.dayLabel.replace(".",""), weatherIcon(it.weatherCode,true), (degree(it.minC) + "/" + degree(it.maxC)) to percent(it.rainChance)) })
        if (prefs.alternate) c.setOnClickListener { toggleForecast(!dailyPage) }
    }
    private fun stamp(value: Long?): String = value?.let { Instant.ofEpochMilli(it).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm")) } ?: "—"
    private fun agenda(parent: LinearLayout,s: DashboardState,prefs: DockSettings,validDate: Boolean,focused: Boolean) {
        val events = Agenda.visible(s.events,s.now)
        val active = Agenda.active(events,s.now)
        val next = Agenda.next(events,s.now)
        fun gradient(top: Int, bottom: Int, line: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top,bottom)).apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1),line) }
        val hero = column().apply { setPadding(dp(16),dp(13),dp(16),dp(14)) }
        add(parent,hero)
        fun tag(text: String, c: Int) { val r = row(); r.addView(dot(c,7)); r.addView(label(text,10.5f,c,true).apply { letterSpacing = .08f }); add(hero,r) }
        fun ellipsized(v: TextView, lines: Int) = v.apply { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
        if (active.isNotEmpty()) {
            hero.background = gradient(Color.rgb(22,35,58),Color.rgb(17,26,40),Color.rgb(51,73,106))
            tag(if (active.size == 1) "EM ANDAMENTO" else active.size.toString() + " REUNIÕES EM ANDAMENTO", accent)
            active.forEachIndexed { index, e ->
                val primary = index == 0
                add(hero,ellipsized(label(e.title,if (primary) (if (focused) 21f else 18f) else 15f,foreground,true),2),if (primary) 9 else 14)
                val info = listOfNotNull(e.location?.takeIf { it.isNotBlank() }, Agenda.duration(e.endMillis-e.startMillis)).joinToString(" · ")
                add(hero,ellipsized(label(info,12f,muted),1),4)
                if (prefs.countdown) {
                    val left = row().apply { gravity = Gravity.BOTTOM }
                    left.addView(label("Termina em",13f,muted).apply { setPadding(0,0,0,dp(4)) })
                    left.addView(label(Agenda.duration(e.endMillis-s.now),if (primary) (if (focused) 40f else 30f) else 20f,foreground).font("sans-serif-medium").apply { setPadding(dp(8),0,0,0) })
                    add(hero,left,12)
                }
                if (prefs.progress) {
                    val value = DashboardLayout.progress(e,s.now)
                    add(hero,bar(value,accent,8).apply { contentDescription = "$value% da reunião transcorridos" },10)
                    val times = row()
                    weighted(times,label(stamp(e.startMillis),11.5f,muted),1f)
                    times.addView(label("$value%",11.5f,foreground,true))
                    weighted(times,label(stamp(e.endMillis),11.5f,muted).apply { gravity = Gravity.END },1f)
                    add(hero,times,6)
                }
            }
            if (next != null) add(hero,ellipsized(label("A seguir · " + stamp(next.startMillis) + " · " + next.title + (if (prefs.countdown) " · em " + Agenda.duration(next.startMillis-s.now) else ""),12f,muted),2),12)
        } else if (next != null) {
            val minutes = Agenda.minutes(next.startMillis-s.now)
            val urgency = if (minutes <= 15) amber else accent
            hero.background = gradient(Color.rgb(20,27,37),Color.rgb(16,22,32),if (minutes <= 5) amber else Color.rgb(42,52,66))
            tag("PRÓXIMA REUNIÃO",urgency)
            val time = row().apply { gravity = Gravity.BOTTOM }
            time.addView(label(if (prefs.countdown) "em " + Agenda.duration(next.startMillis-s.now) else stamp(next.startMillis),if (focused) 38f else 32f,urgency).font("sans-serif-medium"))
            if (prefs.countdown) time.addView(label("às " + stamp(next.startMillis),12f,muted).apply { setPadding(dp(8),0,0,dp(5)) })
            add(hero,time,4)
            add(hero,ellipsized(label(next.title,16f,foreground,true),2),4)
            val info = listOfNotNull(stamp(next.startMillis) + " – " + stamp(next.endMillis), Agenda.duration(next.endMillis-next.startMillis), next.location?.takeIf { it.isNotBlank() }).joinToString(" · ")
            add(hero,ellipsized(label(info,11.5f,muted),1),5)
        } else {
            hero.background = gradient(panel,panel,stroke)
            add(hero,heading("AGENDA"))
            add(hero,label(if (s.calendar.error != null) "Agenda indisponível" else if (s.calendar.updated == null || !validDate) "Consultando agenda…" else "Nenhuma reunião restante",18f,foreground).font("sans-serif-medium"),6)
            if (events.any { it.allDay }) add(hero,label("Eventos de dia inteiro na lista abaixo",11.5f,muted),4)
        }
        val all = s.events.sortedWith(compareBy<CalendarEvent> { if (it.allDay) 0 else 1 }.thenBy { it.startMillis })
        val list = card(parent)
        val head = row(); weighted(head,heading("HOJE"),1f); head.addView(heading(all.size.toString() + if (all.size == 1) " COMPROMISSO" else " COMPROMISSOS")); add(list,head)
        val status = s.calendar.error ?: if (s.calendar.loading && s.calendar.updated == null) "Atualizando agenda…" else null
        if (status != null) add(list,label(status + (if (s.calendar.error != null && s.calendar.updated != null) " · último dado " + stamp(s.calendar.updated) else ""),11f,amber),5)
        if (all.isEmpty() && status == null) add(list,label("Nenhum compromisso hoje",13f,muted),7)
        all.forEach { e ->
            val past = !e.allDay && e.endMillis <= s.now
            val ongoing = !e.allDay && e.startMillis <= s.now && e.endMillis > s.now
            val isNext = e == next
            val tone = when { ongoing -> accent; isNext -> if (Agenda.minutes(e.startMillis-s.now) <= 15) amber else accent; else -> Color.rgb(42,52,66) }
            val line = row().apply { setPadding(0,dp(4),0,dp(4)); alpha = if (past) .5f else 1f }
            line.addView(label(if (e.allDay) "Dia todo" else stamp(e.startMillis),12f,if (ongoing || isNext) tone else muted,true),LinearLayout.LayoutParams(dp(if (e.allDay) 58 else 42),-2))
            line.addView(View(context).apply { background = color(tone,2) },LinearLayout.LayoutParams(dp(3),dp(22)).apply { marginEnd = dp(9) })
            weighted(line,ellipsized(label(e.title,13f,foreground,ongoing || isNext),1),1f)
            if (!e.allDay && e.instanceKey.isNotBlank()) { line.isLongClickable = true; line.setOnLongClickListener { onSkipRequested?.invoke(e); true } }
            add(list,line,3)
        }
        if (all.any { !it.allDay && it.instanceKey.isNotBlank() }) add(list,label("Toque longo em um compromisso para ignorá-lo só no DeskDock",10f,labelColor),6)
        if (prefs.tomorrow && active.isEmpty() && next == null && validDate && s.calendar.updated != null) {
            val date = Instant.ofEpochMilli(s.now).atZone(zone).toLocalDate().plusDays(1)
            add(list,heading("AMANHÃ · " + date.format(DateTimeFormatter.ofPattern("dd/MM"))),10)
            if (s.tomorrowEvents.isEmpty()) add(list,label("Nenhum compromisso encontrado",12f,muted),5)
            else s.tomorrowEvents.sortedWith(compareBy<CalendarEvent> { if (it.allDay) 0 else 1 }.thenBy { it.startMillis }).take(5).forEach { e ->
                val line = row()
                val start = if (e.allDay) "Dia todo" else if (Instant.ofEpochMilli(e.startMillis).atZone(zone).toLocalDate().isBefore(date)) "Em curso" else stamp(e.startMillis)
                line.addView(label(start,12f,muted,true),LinearLayout.LayoutParams(dp(58),-2))
                weighted(line,ellipsized(label(e.title,13f,foreground),1),1f)
                add(list,line,5)
            }
        } else if (prefs.tomorrow && s.tomorrowEvents.isNotEmpty()) {
            val first = s.tomorrowEvents.filter { !it.allDay }.minByOrNull { it.startMillis }
            add(list,label("Amanhã · " + (first?.let { stamp(it.startMillis) + " primeiro compromisso" } ?: s.tomorrowEvents.size.toString() + " evento(s) de dia inteiro"),11f,labelColor),7)
        }
        if (active.isEmpty() && next == null) {
            val from = Instant.ofEpochMilli(s.now).atZone(zone).toLocalDate().plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
            val later = s.weekEvents.filter { it.endMillis > from }.sortedBy { it.startMillis }
            add(list,heading("PRÓXIMOS DIAS"),10)
            if (later.isEmpty()) add(list,label("Nenhum outro compromisso nos próximos 7 dias",12f,muted),5)
            later.take(5).forEach { e ->
                val start = Instant.ofEpochMilli(e.startMillis).atZone(zone)
                val line = row()
                line.addView(label(start.format(DateTimeFormatter.ofPattern("EEE dd/MM",locale)).replace(".",""),12f,muted,true),LinearLayout.LayoutParams(dp(78),-2))
                weighted(line,ellipsized(label((if (e.allDay) "Dia todo · " else start.format(DateTimeFormatter.ofPattern("HH:mm")) + " · ") + e.title,13f,foreground),1),1f)
                add(list,line,5)
            }
        }
    }
}

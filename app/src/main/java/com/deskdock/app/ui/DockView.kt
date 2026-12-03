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
    private var timerValue="Pronto · toque para iniciar"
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
    private var muted = Color.rgb(153,164,180)
    private var panel = Color.rgb(16,22,30)
    private var accent = Color.rgb(148,180,220)
    private val compact get() = resources.configuration.screenHeightDp < 410
    private val scale get() = if (compact) 0.83f else 1f
    private fun dp(v: Int) = (v * resources.displayMetrics.density + .5f).toInt()
    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun scroll(child: View) = ScrollView(context).apply {
        isFillViewport = false; isVerticalScrollBarEnabled = true; isScrollbarFadingEnabled=false
        addView(child, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private fun color(value: Int, radius: Int = 12) = GradientDrawable().apply { setColor(value); cornerRadius = dp(radius).toFloat() }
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
        val c=card(parent);add(c,heading("HIDRATAÇÃO"));add(c,label(water.today.toString()+" / "+water.goal+" ml",24f,foreground,true),6)
        val progress=ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply{max=water.goal;this.progress=water.today.coerceAtMost(water.goal);progressTintList=ColorStateList.valueOf(accent)};add(c,progress,6)
        val actions=row();listOf(200,300,500).forEach{ml->weighted(actions,action("+$ml"){onWaterAdd?.invoke(ml)},1f,3)};add(c,actions,6)
        add(c,action("Histórico / outro volume"){onWaterHistory?.invoke()},5)
    }
    private fun heading(value: String) = label(value, 13f, accent, true).apply { letterSpacing = .10f }
    private fun card(parent: LinearLayout, tint: Int = panel): LinearLayout = column().apply {
        background = color(tint); setPadding(dp(12),dp(9),dp(12),dp(9)); add(parent,this,8)
    }
    private fun action(value: String, click: () -> Unit) = label(value, 14f, foreground, true).apply {
        gravity = Gravity.CENTER; minHeight = dp(40); setPadding(dp(11),dp(4),dp(11),dp(4))
        background = color(panel, 9); isClickable = true; isFocusable = true; setOnClickListener { click() }
    }
    init {
        setBackgroundColor(Color.BLACK)
        shell.setPadding(dp(14),dp(7),dp(14),dp(8))
        addView(shell, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        shell.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        shell.addView(navigation,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(3)})
        shell.addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,0,1f).apply { topMargin = dp(5) })
        body.gravity = Gravity.TOP
        body.addView(leftScroll, LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,1f).apply { marginEnd = dp(15) })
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
        muted = if (night) Color.rgb(119,128,139) else Color.rgb(154,166,180)
        panel = if (night) Color.rgb(10,13,17) else Color.rgb(16,22,30)
        if (!night) panel = when(prefs.theme) { 1 -> Color.rgb(21,21,23); 2 -> Color.rgb(12,15,20); else -> panel }
        accent = when (prefs.accent) {
            1 -> Color.rgb(118,176,247); 2 -> Color.rgb(229,179,113); 3 -> Color.rgb(193,169,247)
            4 -> Color.rgb(238,152,157); 5 -> Color.rgb(224,229,235); else -> Color.rgb(148,180,220)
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
        val rebuildHeader = force || pageChanged || lastSettings != prefs || lastState?.battery != s.battery || lastState?.now?.let { prefs.working(Instant.ofEpochMilli(it).atZone(zone)) } != working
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
            header.removeAllViews()
            val brand = column()
            add(brand, label("DESKDOCK",14f,accent,true).apply { letterSpacing = .16f })
            val hot=energy.stage>=2 || (prefs.thermalAlert && (s.battery.temperatureC ?: -100f)>=prefs.thermalThreshold)
            add(brand,label(if(hot) "Atenção: bateria quente" else ProductivityLogic.names[page]+if(working) "" else " · descanso",11f,if(hot) Color.rgb(245,151,122) else muted),3)
            brand.setOnClickListener{onPageRequested?.invoke()}
            weighted(header,brand,1f)
            if (prefs.battery) {
                val b = s.battery
                val status = when (energy.sample?.plugged ?: b.charging) { true -> " · energia"; false -> " · bateria"; null -> "" }
                val value = (b.percent?.let { "$it%" } ?: "—") + status + (b.temperatureC?.let { " · " + String.format(locale,"%.1f°",it) } ?: "")
                header.addView(label(value+(if(energy.stage>0)" · proteção "+energy.stage else ""),13f,if(energy.stage>=2)Color.rgb(245,151,122) else muted).apply { setPadding(dp(4),0,dp(10),0);setOnClickListener{onEnergyRequested?.invoke()} })
            }
            if(prefs.morningBrief)header.addView(action("Resumo"){onBriefRequested?.invoke()},LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)})
            if (prefs.camera) header.addView(action("Câmera") { onCameraRequested?.invoke() }, LinearLayout.LayoutParams(-2,-2).apply { marginEnd = dp(6) })
            if(prefs.radar && !prefs.weather)header.addView(action("Radar"){onRadarRequested?.invoke()},LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)})
            header.addView(action("Status") { onDiagnosticsRequested?.invoke() }, LinearLayout.LayoutParams(-2,-2).apply { marginEnd = dp(6) })
            header.addView(action("Ajustes") { onSettingsRequested?.invoke() })
            navigation.removeAllViews()
            val shortNames=listOf("Principal","Produtividade","Rede","Notícias / Futebol")
            pages.forEach{i->
                val tab=label(shortNames[i],12f,if(i==page)foreground else muted,i==page).apply{
                    gravity=Gravity.CENTER;setPadding(dp(4),dp(5),dp(4),dp(5));background=color(if(i==page)Color.rgb(36,52,74) else panel,6)
                    setOnClickListener{onPageSelected?.invoke(i)}
                }
                weighted(navigation,tab,1f,if(i==pages.last())0 else 4)
            }
            navigation.visibility=if(pages.size>1)VISIBLE else GONE
        }
        val enabled=shown.intersect(ProductivityLogic.groups[page])
        val placement = DashboardLayout.place(prefs.order,prefs.rightModules,enabled)
        val signature = PlacementSignature(prefs.order,prefs.rightModules,enabled,newMode)
        val changed = layoutSignature != signature
        layoutSignature = signature
        val oldLeft = if(changed) 0 else leftScroll.scrollY
        val oldRight = if(changed) 0 else rightScroll.scrollY
        leftScroll.visibility = if(placement.left.isEmpty()) GONE else VISIBLE
        rightScroll.visibility = if(placement.right.isEmpty()) GONE else VISIBLE
        val focused = page==0 && (newMode == DashboardMode.MEETING || newMode == DashboardMode.UPCOMING)
        val agendaOnRight = DockModule.AGENDA in placement.right
        val leftWeight = if(focused && !agendaOnRight) 1.45f else 1f
        val rightWeight = if(focused && agendaOnRight) 1.45f else 1.06f
        if(changed || force) leftScroll.layoutParams = LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,leftWeight).apply {
            marginEnd = if(placement.right.isNotEmpty()) dp(15) else 0
        }
        if(changed || force) rightScroll.layoutParams = LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,rightWeight)
        fun buildModule(parent: LinearLayout,module: DockModule) {
            moduleScale = (prefs.sizes[module] ?: 100) / 100f
            when(module) {
                DockModule.CLOCK -> {
                    add(parent,label(time.format(DateTimeFormatter.ofPattern("HH:mm")),if(focused) 57f else 72f,foreground).apply { typeface = Typeface.create("sans-serif-light",Typeface.NORMAL) })
                    add(parent,label(time.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM",locale)).replaceFirstChar { it.uppercase(locale) },18f,muted))
                    if(prefs.holidays) {
                        val holiday=WorkSchedule.holiday(time.toLocalDate(),prefs.spHolidays)
                        val next=(WorkSchedule.holidays(time.year,prefs.spHolidays)+WorkSchedule.holidays(time.year+1,prefs.spHolidays)).firstOrNull{!it.date.isBefore(time.toLocalDate())}
                        val message=holiday?.let{"Feriado · "+it.name} ?: next?.let{"Próximo feriado · "+it.date.format(DateTimeFormatter.ofPattern("dd/MM"))+" · "+it.name} ?: "Feriados"
                        add(parent,label(message,11f,if(holiday!=null) accent else muted).apply{setOnClickListener{onHolidaysRequested?.invoke()}},4)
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
                DockModule.CLOCK -> listOf(s.now/60_000,focused)
                DockModule.WEATHER -> listOf(current.weather,current.weatherStatus,current.location,current.weather?.let{s.now-it.updatedAtMillis>45*60_000L},current.weather?.let{ExtraLogic.heavyRain(it.hourly,s.now)})
                DockModule.FORECAST -> listOf(current.weather,dailyPage)
                DockModule.AGENDA -> listOf(current.events,current.tomorrowEvents,current.calendar.loading,current.calendar.error,current.calendar.updated!=null,if(current.calendar.error!=null)current.calendar.updated else null,current.calendarSource,validDate,focused,s.now/60_000)
                DockModule.FX -> listOf(current.exchange,current.exchangeStatus,current.exchange?.let{s.now-it.sourceMillis>30*60_000L})
                DockModule.TIMER -> emptyList()
                DockModule.WORLD -> listOf(zones,s.now/60_000)
                DockModule.NOTES -> listOf(notes,s.now/60_000)
                DockModule.WORK -> listOf(s.now/60_000)
                DockModule.NETWORK -> listOf(info.network,s.now/60_000)
                DockModule.RSS -> listOf(info.news,info.newsAt,info.newsError)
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
        reconcile(left,placement.left);reconcile(right,placement.right)
        if(changed || force){
            leftScroll.post { leftScroll.scrollTo(0,oldLeft) }
            rightScroll.post { rightScroll.scrollTo(0,oldRight) }
        }
        if(prefs.animations && (transition || pageChanged || (changed && force))) {
            body.animate().cancel(); body.alpha = .78f
            body.animate().alpha(1f).setDuration(220).start()
        } else if(!prefs.animations) { body.animate().cancel(); body.alpha = 1f }
    }
    private fun taskPanel(parent:LinearLayout){
        val c=card(parent);add(c,heading("TAREFAS"))
        val pending=com.deskdock.app.data.TaskStore.ordered(tasks).filter{!it.done}
        add(c,label(pending.size.toString()+" pendentes · "+tasks.count{it.done}+" concluídas",13f,muted),5)
        pending.take(5).forEach{t->add(c,label(t.title+(if(t.priority==2)" · Alta" else "")+(if(t.due.isNotBlank())" · "+t.due else ""),15f,foreground),5)}
        add(c,action("Gerenciar tarefas"){onTasksRequested?.invoke()},6)
    }
    private fun weekPanel(parent:LinearLayout,s:DashboardState){
        val c=card(parent);add(c,heading("AGENDA SEMANAL"))
        val date=Instant.ofEpochMilli(s.now).atZone(zone).toLocalDate()
        for(i in 0..6){
            val d=date.plusDays(i.toLong());val start=d.atStartOfDay(zone).toInstant().toEpochMilli();val end=d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val count=s.weekEvents.count{DashboardLayout.overlaps(it.startMillis,it.endMillis,start,end)}
            add(c,label(d.format(DateTimeFormatter.ofPattern("EEE dd/MM"))+" · "+count+" compromissos",13f,foreground),4)
        }
        add(c,action("Ver semana / ignoradas"){onWeekRequested?.invoke()},6)
    }
    private fun world(parent:LinearLayout,now:Long){
        val c=card(parent);add(c,heading("RELÓGIOS INTERNACIONAIS"))
        if(zones.isEmpty())add(c,label("Toque para adicionar cidades",15f,muted),5)
        zones.forEach{id->runCatching{
            val t=Instant.ofEpochMilli(now).atZone(ZoneId.of(id));val line=row()
            val city=ProductivityLogic.city(id)
            weighted(line,label(city+" · "+t.format(DateTimeFormatter.ofPattern("dd/MM")),13f,muted),1f)
            line.addView(label(t.format(DateTimeFormatter.ofPattern("HH:mm")),23f,foreground,true));add(c,line,7)
        }}
        c.setOnClickListener{onWorldRequested?.invoke()}
    }
    private fun notePanel(parent:LinearLayout,now:Long){
        val c=card(parent);add(c,heading("ANOTAÇÕES E LEMBRETES"))
        if(notes.isEmpty())add(c,label("Toque para adicionar",15f,muted),5)
        notes.take(6).forEach{n->
            add(c,label(n.text,16f,foreground,true),7)
            if(n.due>0){val whenText=Instant.ofEpochMilli(n.due).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
                add(c,label((if(n.pendingAt>0)"Pendente · " else if(n.notified)"Encerrado · " else "Programado · ")+com.deskdock.app.util.ReminderCategory.from(n.category).label+" · "+whenText,12f,if(n.due<=now)Color.rgb(245,174,112) else muted),3)}
        }
        if(notes.size>6)add(c,label("Mais "+(notes.size-6)+" · toque para gerenciar",12f,muted),6)
        c.setOnClickListener{onNotesRequested?.invoke()}
    }
    private fun work(parent:LinearLayout,prefs:DockSettings,time:java.time.ZonedDateTime){
        val c=card(parent);add(c,heading("EXPEDIENTE"))
        val w=ProductivityLogic.work(time,prefs.start,prefs.end,prefs.working(time))
        if(w==null){add(c,label("Fora do expediente",18f,muted),5);return}
        add(c,label(Agenda.duration(w.remaining)+" restantes",22f,foreground,true),5)
        val bar=ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply{max=100;progress=w.percent;progressTintList=ColorStateList.valueOf(accent);contentDescription=w.percent.toString()+"% do expediente"}
        add(c,bar,5);add(c,label(w.percent.toString()+"% transcorrido · "+Agenda.duration(w.elapsed),12f,muted),3)
    }
    private fun network(parent:LinearLayout,prefs:DockSettings,now:Long){
        val c=card(parent);add(c,heading("CONECTIVIDADE"))
        val h=info.network;val n=h.current
        if(n==null){add(c,label("Aguardando medição",15f,muted),5)}
        else{
            val stale=now-n.at>90_000
            if(prefs.network){
                add(c,label(if(n.validated)"Internet conectada" else "Sem internet validada",18f,if(n.validated)accent else Color.rgb(245,151,122),true),5)
                add(c,label(n.latency?.let{"$it ms · resposta HTTPS"} ?: "Latência indisponível",17f,foreground),4)
                add(c,label("Quedas observadas: "+h.outages.size+(h.downSince?.let{" · sem conexão há "+Agenda.duration(now-it)} ?: ""),12f,muted),4)
            }
            if(prefs.wifi){
                val strength=n.rssi?.let{when{it>=-55->"Excelente";it>=-67->"Boa";it>=-75->"Regular";else->"Fraca"}}
                add(c,label(if(!n.wifi)"Wi-Fi não ativo" else n.rssi?.let{"Wi-Fi · $it dBm · "+strength} ?: "Wi-Fi · sinal indisponível",15f,foreground),5)
            }
            if(stale)add(c,label("Última amostra desatualizada",11f,muted),4)
        }
        c.setOnClickListener{onNetworkRequested?.invoke()}
    }
    private fun rss(parent:LinearLayout,now:Long){
        val c=card(parent);add(c,heading("NOTÍCIAS · RSS"))
        if(info.news.isEmpty())add(c,label(info.newsError ?: "Aguardando fontes",15f,muted),5)
        if(info.news.isEmpty())add(c,action("Configurar fontes RSS"){onRssRequested?.invoke()},5)
        else info.news.take(5).forEach{n->add(c,label(n.title,15f,foreground,true),7);add(c,label(n.source,11f,muted),2)}
        info.newsAt?.let{add(c,label("Atualizado "+stamp(it),11f,muted),4)}
        if(info.news.isNotEmpty() && info.newsError!=null)add(c,label(info.newsError.orEmpty(),11f,Color.rgb(245,174,112)),4)
        c.setOnClickListener{onRssRequested?.invoke()}
    }
    private fun football(parent:LinearLayout,now:Long){
        val c=card(parent);add(c,heading("CORINTHIANS · BRASILEIRÃO"))
        val f=info.football
        if(f==null){add(c,label(info.footballError ?: "Aguardando dados",15f,muted),5);add(c,action("Atualizar Corinthians"){onFootballRequested?.invoke()},5)}
        else{
            add(c,label(f.team,22f,foreground,true),5)
            add(c,label(if(f.position!=null)f.position.toString()+"º lugar · "+(f.points?.toString() ?: "—")+" pts" else "Classificação indisponível",14f,accent),4)
            fun match(title:String,m:FootballMatch?){
                if(m==null)return
                add(c,label(title,11f,muted,true),7)
                add(c,label(m.home+" "+(m.score ?: "×")+" "+m.away,15f,foreground,true),3)
                add(c,label(Instant.ofEpochMilli(m.date).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm")),11f,muted),2)
            }
            match("EM ANDAMENTO · DADOS DO PROVEDOR",f.live);match("ÚLTIMO RESULTADO",f.last);match("PRÓXIMO JOGO",f.next)
            if(f.last==null && f.next==null && f.live==null)add(c,label("Nenhum jogo disponível no período consultado",12f,muted),4)
            info.footballAt?.let{add(c,label("ESPN · "+stamp(it),11f,muted),5)}
            info.footballError?.let{add(c,label(it,11f,Color.rgb(245,174,112)),4)}
        }
        val headlines=info.news.filter{it.title.contains("Corinthians",true)}.take(3)
        if(headlines.isNotEmpty()){add(c,heading("CORINTHIANS · MANCHETES"),8);headlines.forEach{add(c,label(it.title,14f,foreground),5)}}
        c.setOnClickListener{onFootballRequested?.invoke()}
    }
    private fun exchange(parent:LinearLayout,s:DashboardState) {
        val c=card(parent)
        add(c,heading("DÓLAR  /  USD-BRL"))
        val q=s.exchange
        add(c,label(q?.let{"R$ "+String.format(locale,"%.4f",it.bid)} ?: "—",27f,foreground,true),4)
        val stale=q!=null && (s.now-q.sourceMillis>30*60_000L || s.exchangeStatus.error!=null)
        val source=q?.let{Instant.ofEpochMilli(it.sourceMillis).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))}
        add(c,label(when{
            stale -> "Última cotação · "+source
            q!=null -> "Compra · "+source
            s.exchangeStatus.loading -> "Atualizando…"
            else -> "Cotação indisponível"
        }+" · AwesomeAPI",11f,if(stale) Color.rgb(232,174,111) else muted),4)
    }
    private fun timer(parent:LinearLayout) {
        val c=card(parent)
        add(c,heading("TEMPORIZADOR"))
        timerText=label(timerValue,23f,foreground,true).also{add(c,it,5)}
        c.setOnClickListener{onTimerRequested?.invoke()}
    }
    private fun degree(value: Int?) = value?.let { "$it°" } ?: "—"
    private fun percent(value: Int?) = value?.let { "$it%" } ?: "—"
    private fun symbol(code: Int?, day: Boolean?): String = when {
        code == null -> "—"
        code == 0 -> if (day == false) "☾" else "☀"
        code in 1..2 -> if (day == false) "☾" else "⛅"
        code == 3 -> "☁"
        code in 45..48 -> "≋"
        code in 71..77 || code in 85..86 -> "❄"
        code >= 95 -> "ϟ"
        code >= 51 -> "☂"
        else -> "☁"
    }
    private fun weather(parent: LinearLayout,s: DashboardState,prefs: DockSettings) {
        val w = s.weather
        val c = card(parent)
        val top = row()
        val temp = row()
        temp.addView(label(symbol(w?.weatherCode,w?.isDay),32f,accent).apply { setPadding(0,0,dp(8),0) })
        temp.addView(label(degree(w?.temperatureC),40f,foreground,true))
        weighted(top,temp,1f)
        val detail = column()
        add(detail,label(w?.weatherCode?.let { WeatherCode.labelPtBr(it) } ?: "Clima indisponível",15f,foreground,true))
        add(detail,label("Sens. " + degree(w?.feelsLikeC) + "  ·  chuva " + percent(w?.rainChance),12f,muted),4)
        add(detail,label("Mín. " + degree(w?.todayMinC) + "  /  máx. " + degree(w?.todayMaxC),12f,muted),3)
        weighted(top,detail,1.3f)
        add(c,top)
        val indicators = mutableListOf<String>()
        if (w != null) {
            indicators.add("Umidade " + percent(w.humidityPercent))
            if (prefs.uv) indicators.add("UV " + (w.uvIndex?.let { String.format(locale,"%.1f",it) } ?: "—"))
            if (prefs.air) indicators.add("AQI " + (w.airQualityIndex?.toString() ?: "—"))
            if (prefs.sun) indicators.add("Sol " + (w.sunrise ?: "—") + " / " + (w.sunset ?: "—"))
        }
        if (indicators.isNotEmpty()) add(c,label(indicators.joinToString("   ·   "),12f,muted),5)
        val stale = w != null && (s.now - w.updatedAtMillis > 45*60_000L || s.weatherStatus.error != null)
        val text = when {
            stale -> "Dados desatualizados · " + stamp(w?.updatedAtMillis)
            s.weatherStatus.loading -> "Atualizando clima…"
            s.weatherStatus.error != null -> s.weatherStatus.error
            w != null -> s.location + " · " + stamp(w.updatedAtMillis)
            else -> "Aguardando dados meteorológicos"
        }
        add(c,label(text,11f,if(stale || s.weatherStatus.error != null) Color.rgb(232,174,111) else muted),5)
        if(prefs.rainAlert && w!=null && !stale) {
            val warning=ExtraLogic.heavyRain(w.hourly,s.now)
            if(warning!=null) add(c,label("Previsão de chuva forte / trovoadas · "+warning.hour,14f,Color.rgb(245,174,112),true),5)
        }
        if(prefs.radar) add(c,action("Abrir radar de chuva"){onRadarRequested?.invoke()},5)
    }
    private fun forecast(parent: LinearLayout,w: WeatherSnapshot?,prefs: DockSettings) {
        val forecast = card(parent)
        fun strip(title: String, values: List<Triple<String,String,String>>) {
            add(forecast,heading(title),3)
            val r = row()
            values.forEachIndexed { index, v ->
                val item = column()
                item.gravity = Gravity.CENTER_HORIZONTAL
                add(item,label(v.first,11f,muted).apply { gravity = Gravity.CENTER })
                add(item,label(v.second,17f,foreground,true).apply { gravity = Gravity.CENTER },3)
                add(item,label(v.third,11f,accent).apply { gravity = Gravity.CENTER },2)
                weighted(r,item,1f,if(index == values.lastIndex) 0 else 3)
            }
            add(forecast,r,4)
        }
        if (w == null) { add(forecast,label("Previsão indisponível",14f,muted)); return }
        if (!prefs.alternate || !dailyPage) strip("PRÓXIMAS HORAS", w.hourly.take(6).map { Triple(it.hour,symbol(it.weatherCode,it.isDay) + " " + degree(it.temperatureC),percent(it.rainChance)) })
        if (!prefs.alternate || dailyPage) strip("PRÓXIMOS DIAS", w.nextDays.map { Triple(it.dayLabel,symbol(it.weatherCode,true) + " " + degree(it.minC) + "/" + degree(it.maxC),percent(it.rainChance)) })
        if (prefs.alternate) forecast.setOnClickListener { toggleForecast(!dailyPage) }
    }
    private fun stamp(value: Long?): String = value?.let { Instant.ofEpochMilli(it).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm")) } ?: "—"
    private fun agenda(parent: LinearLayout,s: DashboardState,prefs: DockSettings,validDate: Boolean,focused: Boolean) {
        add(parent,heading("AGENDA  /  HOJE"),6)
        val events = Agenda.visible(s.events,s.now)
        val active = Agenda.active(events,s.now)
        val next = Agenda.next(events,s.now)
        val summary = card(parent,if (active.isNotEmpty()) Color.rgb(24,36,54) else panel)
        if (active.isNotEmpty()) {
            add(summary,heading(if (active.size == 1) "EM ANDAMENTO" else active.size.toString() + " REUNIÕES EM ANDAMENTO"))
            active.forEach { e ->
                add(summary,label(e.title,if(focused) 21f else 17f,foreground,true),4)
                if (prefs.countdown) add(summary,label("Termina em " + Agenda.duration(e.endMillis-s.now),if(focused) 20f else 14f,accent),3)
                if(prefs.progress) {
                    val value = DashboardLayout.progress(e,s.now)
                    val bar = ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100; progress = value; progressTintList = ColorStateList.valueOf(accent)
                        progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(50,62,75))
                        contentDescription = "$value% da reunião transcorridos"
                    }
                    summary.addView(bar,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,dp(7)).apply { topMargin = dp(6) })
                    add(summary,label(stamp(e.startMillis)+" — "+stamp(e.endMillis)+" · "+value+"%",11f,muted),3)
                }
            }
            if (next != null) add(summary,label("A seguir · " + stamp(next.startMillis) + if (prefs.countdown) " · em " + Agenda.duration(next.startMillis-s.now) else "",13f,muted),7)
        } else if (next != null) {
            val minutes = Agenda.minutes(next.startMillis-s.now)
            val urgency = when { minutes <= 5 -> Color.rgb(245,151,122); minutes <= 15 -> Color.rgb(237,190,112); else -> accent }
            add(summary,label("PRÓXIMA REUNIÃO",12f,urgency,true))
            if (prefs.countdown) add(summary,label("Em " + Agenda.duration(next.startMillis-s.now),if(focused) 38f else 30f,urgency,true),4)
            else add(summary,label(stamp(next.startMillis),28f,foreground,true),4)
            add(summary,label(next.title,18f,foreground,true),4)
        } else {
            add(summary,label(if(s.calendar.error != null) "Agenda indisponível" else if(s.calendar.updated == null || !validDate) "Consultando agenda…" else "Nenhuma reunião restante",22f,foreground,true))
            add(summary,label(if(events.any { it.allDay }) "Eventos de dia inteiro abaixo" else "Sua linha do tempo aparecerá aqui",13f,muted),5)
        }
        val status = s.calendar.error ?: if(s.calendar.loading) "Atualizando agenda…" else s.calendarSource
        if(status.isNotBlank()) add(parent,label(status + if(s.calendar.error != null && s.calendar.updated != null) " · último dado " + stamp(s.calendar.updated) else "",11f,if(s.calendar.error != null) Color.rgb(232,174,111) else muted),6)
        events.forEach { e ->
            val line = row()
            line.gravity = Gravity.TOP
            line.setPadding(0,dp(7),0,dp(7))
            val ongoing = !e.allDay && e.startMillis <= s.now
            val timing = label(if(e.allDay) "Dia todo" else stamp(e.startMillis) + "\n" + stamp(e.endMillis),13f,if(ongoing) accent else muted,true)
            line.addView(timing,LinearLayout.LayoutParams(dp(68),-2))
            val marker = View(context).apply { background = color(if (ongoing || e == next) accent else Color.rgb(50,62,75),3) }
            line.addView(marker,LinearLayout.LayoutParams(dp(3),dp(34)).apply { marginEnd = dp(9) })
            val title = label(e.title,16f,foreground,ongoing || e == next)
            weighted(line,title,1f)
            if(!e.allDay && e.instanceKey.isNotBlank())line.addView(action("Ignorar"){onSkipRequested?.invoke(e)})
            add(parent,line)
            add(parent,View(context).apply { setBackgroundColor(panel); minimumHeight = dp(1) })
        }
        if(prefs.tomorrow && active.isEmpty() && next == null && validDate && s.calendar.updated != null) {
            val date = Instant.ofEpochMilli(s.now).atZone(zone).toLocalDate().plusDays(1)
            val tomorrowCard = card(parent)
            add(tomorrowCard,heading("AMANHÃ · "+date.format(DateTimeFormatter.ofPattern("dd/MM"))))
            if(s.calendar.error != null) add(tomorrowCard,label("Últimos dados disponíveis",11f,muted),4)
            if(s.tomorrowEvents.isEmpty()) add(tomorrowCard,label("Nenhum compromisso encontrado",15f,muted),7)
            else s.tomorrowEvents.sortedWith(compareBy<CalendarEvent>{if(it.allDay) 0 else 1}.thenBy{it.startMillis}).forEach { e ->
                val line = row().apply { gravity = Gravity.TOP }
                val start = if(e.allDay) "Dia todo" else if(Instant.ofEpochMilli(e.startMillis).atZone(zone).toLocalDate().isBefore(date)) "Em curso" else stamp(e.startMillis)
                line.addView(label(start,13f,muted,true),LinearLayout.LayoutParams(dp(68),-2))
                weighted(line,label(e.title,15f,foreground),1f)
                add(tomorrowCard,line,7)
            }
        }
    }
}

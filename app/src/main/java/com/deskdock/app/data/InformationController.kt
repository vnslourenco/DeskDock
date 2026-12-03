package com.deskdock.app.data
import android.content.Context
import com.deskdock.app.util.ProductivityLogic
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class InformationController(private val c:Context){
    private val prefs=c.getSharedPreferences("deskdock",Context.MODE_PRIVATE)
    private val repo=InformationRepository(c)
    private val mutable=MutableStateFlow(InfoState())
    val state=mutable.asStateFlow()
    private var scope:CoroutineScope?=null
    private var net:Job?=null;private var rss:Job?=null;private var football:Job?=null
    private var lastNewsAttempt=0L;private var lastFootballAttempt=0L;private var lastFootballFull=0L
    fun start(){
        if(scope!=null)return
        val s=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate+CoroutineExceptionHandler{_,e->HealthMonitor.record(c,"Informações",e)})
        scope=s
        s.launch{while(isActive){refreshNetwork();delay(if(ThermalGate.stage>=1)120_000L else 30_000L)}}
        s.launch{while(isActive){refreshNews();delay(60_000L)}}
        s.launch{while(isActive){refreshFootball();delay(60_000L)}}
    }
    fun stop(){scope?.cancel();scope=null;net=null;rss=null;football=null}
    private fun permitted()=!HealthMonitor.safeMode(c)
    fun refreshNetwork(){
        val s=scope ?: return
        val p=DockSettings.read(prefs).forDate(java.time.ZonedDateTime.now())
        if(!permitted() || ThermalGate.stage>=2 || (2 in p.hiddenPages || (!p.network && !p.wifi)) || net?.isActive==true)return
        net=s.launch{
            try{val sample=withContext(Dispatchers.IO){repo.sample(p.network,p.wifi).let{repo.history(it,p.network)}};mutable.update{it.copy(network=sample)}}
            catch(e:CancellationException){throw e}catch(e:Exception){HealthMonitor.record(c,"Rede",e)}
        }
    }
    fun refreshNews(force:Boolean=false){
        val s=scope ?: return
        val settings=DockSettings.read(prefs).forDate(java.time.ZonedDateTime.now())
        if(!permitted() || ThermalGate.stage>=2 || 3 in settings.hiddenPages || !settings.rss || rss?.isActive==true)return
        val now=System.currentTimeMillis()
        if(!force && now-lastNewsAttempt<(if(ThermalGate.stage==1)60 else 30)*60_000L)return
        lastNewsAttempt=now
        val urls=prefs.getString("rss_urls",ProductivityLogic.DEFAULT_RSS).orEmpty().lines().map{it.trim()}.filter{it.isNotBlank()}
        if(urls.isEmpty()){mutable.update{it.copy(news=emptyList(),newsAt=null,newsError="Cadastre fontes RSS")};return}
        rss=s.launch{
            try{
                val (items,failures)=withContext(Dispatchers.IO){repo.news(urls,settings.filterNews)}
                if(failures>=urls.size)mutable.update{it.copy(newsError="Fontes indisponíveis")}
                else mutable.update{it.copy(news=items,newsAt=System.currentTimeMillis(),newsError=if(failures>0)"Algumas fontes indisponíveis" else null)}
            }catch(e:CancellationException){throw e}catch(e:Exception){HealthMonitor.record(c,"RSS",e);mutable.update{it.copy(newsError="Falha na atualização")}}
        }
    }
    fun refreshFootball(force:Boolean=false){
        val s=scope ?: return
        val settings=DockSettings.read(prefs).forDate(java.time.ZonedDateTime.now())
        if(!permitted() || ThermalGate.stage>=2 || 3 in settings.hiddenPages || !settings.football || football?.isActive==true)return
        val now=System.currentTimeMillis()
        val data=mutable.value.football
        val near=data?.live!=null || data?.next?.let{it.date-now in -3*3_600_000L..3_600_000L}==true
        val interval=if(ThermalGate.stage==1)60*60_000L else if(near)60_000L else 30*60_000L
        if(!force && now-lastFootballAttempt<interval)return
        lastFootballAttempt=now
        football=s.launch{
            try{
                // Perto do jogo ou ao vivo: só o placar do dia da competição; consulta completa a cada 30 min.
                val quick=near && data!=null && now-lastFootballFull<30*60_000L
                val result=withContext(Dispatchers.IO){
                    repo.football(data,quick)
                }
                if(!quick)lastFootballFull=now
                mutable.update{it.copy(football=result,footballAt=System.currentTimeMillis(),footballError=null)}
            }catch(e:CancellationException){throw e}catch(e:Exception){HealthMonitor.record(c,"Futebol",e);mutable.update{it.copy(footballError="ESPN indisponível · tentando novamente")}}
        }
    }
    fun configChanged(){
        net?.cancel();net=null
        rss?.cancel();rss=null;football?.cancel();football=null
        mutable.update{it.copy(news=emptyList(),newsAt=null,newsError=null,football=null,footballAt=null,footballError=null)}
        lastNewsAttempt=0;lastFootballAttempt=0;lastFootballFull=0
        refreshNetwork();refreshNews(true);refreshFootball(true)
    }
    fun refreshAll(){refreshNetwork();refreshNews(true);refreshFootball(true)}
}

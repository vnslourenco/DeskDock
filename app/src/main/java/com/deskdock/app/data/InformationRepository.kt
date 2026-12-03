package com.deskdock.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Xml
import org.json.JSONObject
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class NetworkSample(val at:Long,val validated:Boolean,val latency:Long?,val wifi:Boolean,val rssi:Int?)
data class NetworkHistory(val current:NetworkSample?=null,val outages:List<Pair<Long,Long>> = emptyList(),val downSince:Long?=null)
data class NewsItem(val title:String,val source:String,val link:String?=null,val at:Long?=null)
data class FootballTeam(val id:Int,val name:String)
data class FootballMatch(val date:Long,val home:String,val away:String,val score:String?,val status:String,val competition:String="",val league:String="",val homeAbbr:String="",val awayAbbr:String="",val clock:String="",val id:String="")
data class FootballInfo(val team:String,val position:Int?,val points:Int?,val last:FootballMatch?,val next:FootballMatch?,val live:FootballMatch?,val upcoming:List<FootballMatch> = emptyList(),val matches:List<FootballMatch> = emptyList())
data class InfoState(val network:NetworkHistory=NetworkHistory(),val news:List<NewsItem> = emptyList(),val newsAt:Long?=null,val newsError:String?=null,
    val football:FootballInfo?=null,val footballAt:Long?=null,val footballError:String?=null)

class InformationRepository(private val c:Context){
    private val prefs=c.getSharedPreferences("deskdock_information",Context.MODE_PRIVATE)
    private fun connection(url:String):HttpURLConnection=(URL(url).openConnection() as HttpURLConnection).apply{
        connectTimeout=5000;readTimeout=7000;instanceFollowRedirects=false;setRequestProperty("User-Agent","DeskDock/3.7")
    }
    @Suppress("DEPRECATION")
    fun sample(probe:Boolean,wifiEnabled:Boolean):NetworkSample {
        val cm=c.getSystemService(ConnectivityManager::class.java)
        val net=cm?.activeNetwork
        val caps=net?.let{cm.getNetworkCapabilities(it)}
        val validated=caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
        val wifi=caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true
        val rssi=if(wifi && wifiEnabled)runCatching{
            c.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.rssi?.takeIf{it in -120..-1}
        }.getOrNull() else null
        val latency=if(probe && validated)runCatching{
            val start=SystemClock.elapsedRealtime()
            val conn=connection("https://connectivitycheck.gstatic.com/generate_204")
            try{if(conn.responseCode==204)SystemClock.elapsedRealtime()-start else null}finally{conn.disconnect()}
        }.getOrNull() else null
        return NetworkSample(System.currentTimeMillis(),validated,latency,wifi,rssi)
    }
    fun history(sample:NetworkSample,track:Boolean):NetworkHistory {
        val prior=runCatching{val a=JSONArray(prefs.getString("outages","[]"));(0 until a.length()).map{i->val j=a.getJSONArray(i);j.getLong(0) to j.getLong(1)}}.getOrDefault(emptyList())
        val previous=prefs.getLong("last_sample",0)
        // Do not infer downtime while the app was not sampling.
        var down=prefs.getLong("down_since",0).takeIf{it>0 && sample.at-previous in 0..90_000}
        var list=prior
        if(track){
            if(!sample.validated && down==null)down=sample.at
            if(sample.validated && down!=null){list=(prior+(down to sample.at)).takeLast(50);down=null}
            val a=JSONArray();list.forEach{a.put(JSONArray().put(it.first).put(it.second))}
            prefs.edit().putString("outages",a.toString()).putLong("last_sample",sample.at).putLong("down_since",down ?: 0).apply()
        }else down=null
        return NetworkHistory(sample,list,down)
    }
    private fun limited(conn:HttpURLConnection,limit:Int):ByteArray{
        check(conn.responseCode in 200..299){"HTTP "+conn.responseCode}
        return conn.inputStream.use{input->
            val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192)
            while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=limit);out.write(b,0,n)}
            out.toByteArray()
        }
    }
    private fun parseDate(v:String):Long? = runCatching{java.time.ZonedDateTime.parse(v,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()}
        .recoverCatching{java.time.OffsetDateTime.parse(v).toInstant().toEpochMilli()}.getOrNull()
    fun news(urls:List<String>,filter:Boolean=true):Pair<List<NewsItem>,Int>{
        val items=mutableListOf<NewsItem>();var failures=0
        urls.take(5).forEach{u->
            try{
                val url=URL(u);require(url.protocol=="https" && url.userInfo==null && url.host.isNotBlank())
                var current=url;var content:ByteArray?=null
                repeat(4){
                    if(content==null){
                        val conn=connection(current.toString())
                        try{
                            if(conn.responseCode in 300..399){
                                val next=URL(current,conn.getHeaderField("Location"));require(next.protocol=="https" && next.userInfo==null);current=next
                            }else content=limited(conn,1_000_000)
                        }finally{conn.disconnect()}
                    }
                }
                val data=content ?: error("Redirecionamento inválido")
                val source=when{url.path.contains("/sao-paulo") || url.path.contains("/sp/sao-paulo")->"G1 São Paulo";url.path.contains("/mundo")->"G1 Mundo";url.host=="ge.globo.com" || url.path.contains("/rss/ge")->"ge";else->url.host.removePrefix("www.")}
                val parser=Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
                parser.setInput(data.inputStream(),null)
                var inside=false;var depth=0;var count=0
                var title="";var link:String?=null;var at:Long?=null
                while(parser.eventType!=XmlPullParser.END_DOCUMENT && count<20){
                    val type=parser.eventType
                    if(type==XmlPullParser.DOCDECL)error("DTD não permitido")
                    if(type==XmlPullParser.START_TAG && parser.name in listOf("item","entry")){inside=true;depth=parser.depth;title="";link=null;at=null}
                    else if(inside && type==XmlPullParser.START_TAG && parser.depth==depth+1){
                        when(parser.name){
                            "title"->title=parser.nextText().replace(Regex("\\s+")," ").trim().take(240)
                            "link"->{
                                val value=parser.getAttributeValue(null,"href") ?: parser.nextText().trim()
                                if(link==null && value.startsWith("https://") && value.length<=2048)link=value
                            }
                            "pubDate","published","updated","dc:date"->{val value=parser.nextText().trim();if(at==null)at=parseDate(value)}
                        }
                    }else if(inside && type==XmlPullParser.END_TAG && parser.depth==depth){
                        inside=false
                        if(title.isNotBlank()){items.add(NewsItem(title,source,link,at));count++}
                    }
                    parser.nextToken()
                }
            }catch(_:Exception){failures++}
        }
        val grouped=items.filter{!filter || !com.deskdock.app.util.NewsFilter.blocked(it.title,it.source=="ge")}.distinctBy{it.title}.groupBy{it.source}.values
            .map{list->list.sortedWith(compareByDescending<NewsItem>{it.title.contains("Corinthians",true)}.thenByDescending{it.at ?: 0L})}
        val balanced=(0 until 20).flatMap{i->grouped.mapNotNull{it.getOrNull(i)}}.take(30)
        return balanced to failures
    }
    private fun espn(path:String):JSONObject{
        val conn=connection("https://site.api.espn.com/"+path)
        return try{JSONObject(limited(conn,4_000_000).toString(Charsets.UTF_8))}finally{conn.disconnect()}
    }
    private fun corinthians(team:JSONObject?)=team?.let{t->t.optString("id")=="874" || listOf("displayName","name","shortDisplayName","location").any{k->t.optString(k).contains("Corinthians",true)}}==true
    private val leagues=listOf("bra.1" to "Brasileirão","bra.copa_do_brazil" to "Copa do Brasil","conmebol.libertadores" to "Libertadores","conmebol.sudamericana" to "Sul-Americana","bra.camp.paulista" to "Paulistão")
    private fun score(team:JSONObject):String? = team.optJSONObject("score")?.let{it.optString("displayValue").ifBlank{null} ?: it.optDouble("value",Double.NaN).takeIf{v->v.isFinite()}?.toInt()?.toString()}
        ?: team.optString("score").takeIf{it.isNotBlank() && it!="null"}
    private fun match(event:JSONObject,league:String,label:String):FootballMatch?=runCatching{
        val comp=event.getJSONArray("competitions").getJSONObject(0);val teams=comp.getJSONArray("competitors")
        val pair=(0 until teams.length()).map{teams.getJSONObject(it)}
        if(pair.none{corinthians(it.optJSONObject("team"))})return@runCatching null
        val home=pair.first{it.optString("homeAway")=="home"};val away=pair.first{it.optString("homeAway")=="away"}
        val statusNode=comp.optJSONObject("status") ?: event.getJSONObject("status")
        val type=statusNode.getJSONObject("type")
        val state=type.optString("state")
        val status=when{type.optBoolean("completed")->"FINISHED";state=="in"->"IN_PLAY";state=="pre" && type.optString("name") !in listOf("STATUS_POSTPONED","STATUS_CANCELED","STATUS_CANCELLED")->"SCHEDULED";else->"OTHER"}
        val hs=score(home);val aws=score(away)
        val result=if(status in listOf("FINISHED","IN_PLAY") && hs!=null && aws!=null)"$hs × $aws" else null
        val ht=home.getJSONObject("team");val at=away.getJSONObject("team")
        FootballMatch(Instant.parse(event.getString("date").let{if(it.length==17)it.dropLast(1)+":00Z" else it}).toEpochMilli(),ht.optString("displayName"),at.optString("displayName"),result,status,label,league,
            ht.optString("abbreviation"),at.optString("abbreviation"),if(status=="IN_PLAY")statusNode.optString("displayClock") else "",event.optString("id"))
    }.getOrNull()
    private fun events(path:String,league:String,label:String):List<FootballMatch> = runCatching{
        val a=espn(path).optJSONArray("events") ?: return@runCatching emptyList<FootballMatch>()
        (0 until a.length()).mapNotNull{match(a.getJSONObject(it),league,label)}
    }.getOrDefault(emptyList())
    private fun summarize(all:List<FootballMatch>,pos:Int?,pts:Int?):FootballInfo{
        val matches=all.distinctBy{it.id.ifBlank{it.date.toString()+it.home+it.away}}.sortedBy{it.date}
        check(matches.isNotEmpty() || pos!=null){"Dados esportivos indisponíveis"}
        val now=System.currentTimeMillis()
        val upcoming=matches.filter{it.status=="SCHEDULED" && it.date>=now-60_000}
        return FootballInfo("Corinthians",pos,pts,matches.lastOrNull{it.status=="FINISHED"},upcoming.firstOrNull(),matches.lastOrNull{it.status=="IN_PLAY"},upcoming.take(4),matches)
    }
    /** quick=true: só o placar do dia da competição do jogo atual/próximo (atualização a cada minuto perto do jogo). */
    fun football(previous:FootballInfo?=null,quick:Boolean=false):FootballInfo{
        val zone=java.time.ZoneId.of("America/Sao_Paulo")
        val fmt=java.time.format.DateTimeFormatter.BASIC_ISO_DATE
        val today=LocalDate.now(zone)
        val focus=previous?.live ?: previous?.next
        if(quick && previous!=null && focus!=null && focus.league.isNotBlank()){
            val label=leagues.firstOrNull{it.first==focus.league}?.second ?: focus.competition
            val fresh=events("apis/site/v2/sports/soccer/"+focus.league+"/scoreboard?dates="+today.format(fmt)+"-"+today.plusDays(1).format(fmt),focus.league,label)
            if(fresh.isNotEmpty()){
                val ids=fresh.map{it.id}.toSet()
                return summarize(previous.matches.filterNot{it.id in ids}+fresh,previous.position,previous.points)
            }
        }
        val year=today.year
        val all=mutableListOf<FootballMatch>()
        leagues.forEach{(league,label)->all+=events("apis/site/v2/sports/soccer/$league/teams/874/schedule?season=$year",league,label)}
        all+=events("apis/site/v2/sports/soccer/bra.1/scoreboard?dates="+today.minusDays(3).format(fmt)+"-"+today.plusDays(7).format(fmt)+"&limit=200","bra.1","Brasileirão")
        var pos:Int?=null;var pts:Int?=null
        runCatching{
            val standings=espn("apis/v2/sports/soccer/bra.1/standings")
            fun walk(node:JSONObject){
                val entries=node.optJSONObject("standings")?.optJSONArray("entries")
                if(entries!=null)for(i in 0 until entries.length()){
                    val row=entries.getJSONObject(i);if(!corinthians(row.optJSONObject("team")))continue
                    val stats=row.optJSONArray("stats") ?: continue
                    for(j in 0 until stats.length()){
                        val stat=stats.getJSONObject(j)
                        val value=stat.optDouble("value",Double.NaN).takeIf{it.isFinite()}?.toInt() ?: continue
                        when(stat.optString("name")){"rank"->pos=value.takeIf{it>0};"points"->pts=value}
                    }
                }
                val children=node.optJSONArray("children");if(children!=null)for(i in 0 until children.length())walk(children.getJSONObject(i))
            }
            walk(standings)
        }
        return summarize(all,pos,pts)
    }
}

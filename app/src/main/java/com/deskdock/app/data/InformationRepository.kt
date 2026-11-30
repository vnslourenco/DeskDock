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
data class NewsItem(val title:String,val source:String)
data class FootballTeam(val id:Int,val name:String)
data class FootballMatch(val date:Long,val home:String,val away:String,val score:String?,val status:String)
data class FootballInfo(val team:String,val position:Int?,val points:Int?,val last:FootballMatch?,val next:FootballMatch?,val live:FootballMatch?)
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
                val parser=Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
                parser.setInput(data.inputStream(),null)
                var inside=false;var depth=0;var count=0
                while(parser.eventType!=XmlPullParser.END_DOCUMENT && count<20){
                    if(parser.eventType==XmlPullParser.DOCDECL)error("DTD não permitido")
                    if(parser.eventType==XmlPullParser.START_TAG && parser.name in listOf("item","entry")){inside=true;depth=parser.depth}
                    else if(inside && parser.eventType==XmlPullParser.START_TAG && parser.name=="title" && parser.depth==depth+1){
                        val title=parser.nextText().replace(Regex("\\s+")," ").trim().take(240)
                        if(title.isNotBlank()){val source=when{url.path.contains("/sao-paulo") || url.path.contains("/sp/sao-paulo")->"G1 São Paulo";url.path.contains("/mundo")->"G1 Mundo";url.host=="ge.globo.com" || url.path.contains("/rss/ge")->"ge";else->url.host};items.add(NewsItem(title,source));count++}
                    }else if(parser.eventType==XmlPullParser.END_TAG && parser.depth==depth)inside=false
                    parser.nextToken()
                }
            }catch(_:Exception){failures++}
        }
        val grouped=items.filter{!filter || !com.deskdock.app.util.NewsFilter.blocked(it.title)}.distinctBy{it.title}.groupBy{it.source}.values.map{list->list.sortedByDescending{it.title.contains("Corinthians",true)}}
        val balanced=(0 until 20).flatMap{i->grouped.mapNotNull{it.getOrNull(i)}}.take(30)
        return balanced to failures
    }
    private fun espn(path:String):JSONObject{
        val conn=connection("https://site.api.espn.com/"+path)
        return try{JSONObject(limited(conn,4_000_000).toString(Charsets.UTF_8))}finally{conn.disconnect()}
    }
    private fun corinthians(team:JSONObject?)=team?.let{listOf("displayName","name","shortDisplayName","location").any{k->it.optString(k).contains("Corinthians",true)}}==true
    fun football():FootballInfo{
        val today=LocalDate.now(ZoneOffset.UTC)
        val fmt=java.time.format.DateTimeFormatter.BASIC_ISO_DATE
        val range=today.minusDays(35).format(fmt)+"-"+today.plusDays(45).format(fmt)
        val year=today.year
        val a=JSONArray()
        val routes=listOf("apis/site/v2/sports/soccer/bra.1/teams/874/schedule?season="+year,"apis/site/v2/sports/soccer/bra.1/scoreboard?dates="+range+"&limit=200")
        for(route in routes){runCatching{val events=espn(route).getJSONArray("events");for(i in 0 until events.length())a.put(events.getJSONObject(i))}}
        val matches=(0 until a.length()).mapNotNull{i->runCatching{
            val event=a.getJSONObject(i);val match=event.getJSONArray("competitions").getJSONObject(0);val teams=match.getJSONArray("competitors")
            val pair=(0 until teams.length()).map{teams.getJSONObject(it)}
            if(pair.none{corinthians(it.optJSONObject("team"))})return@runCatching null
            val home=pair.first{it.optString("homeAway")=="home"};val away=pair.first{it.optString("homeAway")=="away"}
            val type=(match.optJSONObject("status") ?: event.getJSONObject("status")).getJSONObject("type")
            val state=type.optString("state");val status=when{type.optBoolean("completed")->"FINISHED";state=="in"->"IN_PLAY";state=="pre" && type.optString("name") !in listOf("STATUS_POSTPONED","STATUS_CANCELED","STATUS_CANCELLED")->"SCHEDULED";else->"OTHER"}
            val score=if(status in listOf("FINISHED","IN_PLAY") && home.has("score") && away.has("score"))home.optString("score")+" × "+away.optString("score") else null
            FootballMatch(Instant.parse(event.getString("date")).toEpochMilli(),home.getJSONObject("team").optString("displayName"),away.getJSONObject("team").optString("displayName"),score,status)
        }.getOrNull()}.distinctBy{Triple(it.date,it.home,it.away)}.sortedBy{it.date}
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
        check(matches.isNotEmpty() || pos!=null){"Dados esportivos indisponíveis"}
        return FootballInfo("Corinthians",pos,pts,matches.lastOrNull{it.status=="FINISHED"},matches.firstOrNull{it.status=="SCHEDULED" && it.date>=System.currentTimeMillis()-60_000},matches.lastOrNull{it.status=="IN_PLAY"})
    }
}

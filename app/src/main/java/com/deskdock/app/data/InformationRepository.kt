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
    fun news(urls:List<String>):Pair<List<NewsItem>,Int>{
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
                while(parser.eventType!=XmlPullParser.END_DOCUMENT && count<8){
                    if(parser.eventType==XmlPullParser.DOCDECL)error("DTD não permitido")
                    if(parser.eventType==XmlPullParser.START_TAG && parser.name in listOf("item","entry")){inside=true;depth=parser.depth}
                    else if(inside && parser.eventType==XmlPullParser.START_TAG && parser.name=="title" && parser.depth==depth+1){
                        val title=parser.nextText().replace(Regex("\\s+")," ").trim().take(240)
                        if(title.isNotBlank()){items.add(NewsItem(title,url.host));count++}
                    }else if(parser.eventType==XmlPullParser.END_TAG && parser.depth==depth)inside=false
                    parser.nextToken()
                }
            }catch(_:Exception){failures++}
        }
        return items.distinct().take(30) to failures
    }
    private fun footballJson(path:String,token:String):JSONObject{
        val conn=connection("https://api.football-data.org/v4/"+path)
        conn.setRequestProperty("X-Auth-Token",token)
        return try{JSONObject(limited(conn,2_000_000).toString(Charsets.UTF_8))}finally{conn.disconnect()}
    }
    fun teams(competition:String,token:String):List<FootballTeam>{
        require(competition.matches(Regex("[A-Z0-9]{2,8}")) && token.isNotBlank())
        val a=footballJson("competitions/$competition/teams",token).getJSONArray("teams")
        return (0 until a.length()).map{i->val j=a.getJSONObject(i);FootballTeam(j.getInt("id"),j.optString("shortName",j.getString("name")))}.sortedBy{it.name}
    }
    fun football(competition:String,team:FootballTeam,token:String):FootballInfo{
        require(competition.matches(Regex("[A-Z0-9]{2,8}")) && team.id>0 && token.isNotBlank())
        val today=LocalDate.now(ZoneOffset.UTC)
        val a=footballJson("teams/"+team.id+"/matches?competitions="+competition+"&dateFrom="+today.minusDays(90)+"&dateTo="+today.plusDays(90),token).getJSONArray("matches")
        val matches=(0 until a.length()).mapNotNull{i->runCatching{
            val j=a.getJSONObject(i);val score=j.optJSONObject("score")?.optJSONObject("fullTime")
            val value=if(score!=null && !score.isNull("home") && !score.isNull("away"))score.getInt("home").toString()+" × "+score.getInt("away") else null
            FootballMatch(Instant.parse(j.getString("utcDate")).toEpochMilli(),j.getJSONObject("homeTeam").optString("name"),j.getJSONObject("awayTeam").optString("name"),value,j.getString("status"))
        }.getOrNull()}.sortedBy{it.date}
        val standings=footballJson("competitions/$competition/standings",token).getJSONArray("standings")
        var pos:Int?=null;var pts:Int?=null
        for(i in 0 until standings.length()){
            val st=standings.getJSONObject(i);if(st.optString("type")!="TOTAL")continue
            val table=st.getJSONArray("table")
            for(k in 0 until table.length()){
                val row=table.getJSONObject(k)
                if(row.getJSONObject("team").getInt("id")==team.id){pos=row.optInt("position").takeIf{it>0};pts=row.optInt("points")}
            }
        }
        return FootballInfo(team.name,pos,pts,matches.lastOrNull{it.status=="FINISHED"},matches.firstOrNull{it.status in listOf("SCHEDULED","TIMED") && it.date>=System.currentTimeMillis()-60_000L},matches.lastOrNull{it.status in listOf("IN_PLAY","PAUSED","LIVE")})
    }
}

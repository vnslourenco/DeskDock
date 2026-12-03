package com.deskdock.app.data
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class UpdateRepository(private val c:Context){
    data class Release(val version:String,val url:String,val size:Long)
    private fun connect(url:String):HttpURLConnection=(URL(url).openConnection() as HttpURLConnection).apply{
        connectTimeout=10_000;readTimeout=20_000;setRequestProperty("User-Agent","DeskDock/3.6");setRequestProperty("Accept","application/vnd.github+json")
    }
    private fun version(v:String)=v.removePrefix("v").split(".").map{it.toIntOrNull() ?: -1}
    private fun newer(a:String,b:String):Boolean {
        val x=version(a);val y=version(b)
        for(i in 0 until maxOf(x.size,y.size)){val d=x.getOrElse(i){0}.compareTo(y.getOrElse(i){0});if(d!=0)return d>0}
        return false
    }
    fun latest():Release? {
        val conn=connect("https://api.github.com/repos/vnslourenco/DeskDock/releases/latest")
        try{
            if(conn.responseCode==404)return null
            check(conn.responseCode==200)
            val json=JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
            val tag=json.getString("tag_name")
            if(!tag.matches(Regex("v?[0-9]+\\.[0-9]+(\\.[0-9]+)?")) || json.optBoolean("prerelease") || json.optBoolean("draft"))return null
            val current=c.packageManager.getPackageInfo(c.packageName,0).versionName.orEmpty()
            if(!newer(tag,current))return null
            val assets=json.getJSONArray("assets")
            val name="DeskDock-"+tag.removePrefix("v")+".apk"
            for(i in 0 until assets.length()){
                val a=assets.getJSONObject(i);val url=a.optString("browser_download_url");val size=a.optLong("size")
                if(a.optString("name")==name && url.startsWith("https://github.com/vnslourenco/DeskDock/releases/download/") && size in 1L..200_000_000L)return Release(tag,url,size)
            }
            return null
        }finally{conn.disconnect()}
    }
    @Suppress("DEPRECATION")
    fun download(release:Release):File {
        val folder=File(c.cacheDir,"updates").apply{mkdirs()}
        val file=File(folder,"update.apk");val tmp=File(folder,"download.apk");tmp.delete()
        var conn:HttpURLConnection?=null
        try{
            var url=release.url
            for(i in 0..5){
                val parsed=URL(url)
                check(parsed.protocol=="https" && parsed.host in listOf("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")){"Servidor de download não reconhecido: "+parsed.host}
                conn=connect(url).apply{instanceFollowRedirects=false}
                if(conn.responseCode in 300..399){url=URL(parsed,conn.getHeaderField("Location") ?: error("Redirecionamento sem destino")).toString();conn.disconnect();conn=null;continue}
                break
            }
            val active=conn ?: error("Redirecionamentos demais no download")
            check(active.responseCode==200){"Download recusado pelo servidor (HTTP "+active.responseCode+")"}
            var total=0L
            active.inputStream.use{input->tmp.outputStream().use{out->val buf=ByteArray(32768);while(true){val n=input.read(buf);if(n<0)break;total+=n;check(total<=release.size && total<=200_000_000){"Arquivo maior que o anunciado"};out.write(buf,0,n)}}}
            check(total==release.size){"Download incompleto ("+total/1_000_000+" de "+release.size/1_000_000+" MB)"}
            val pm=c.packageManager
            val flag=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val installed=pm.getPackageInfo(c.packageName,flag)
            val incoming=pm.getPackageArchiveInfo(tmp.absolutePath,flag) ?: error("O APK baixado não pôde ser lido pelo Android")
            check(incoming.packageName==c.packageName){"O APK baixado é de outro aplicativo"}
            val old=if(Build.VERSION.SDK_INT>=28)installed.longVersionCode else installed.versionCode.toLong()
            val next=if(Build.VERSION.SDK_INT>=28)incoming.longVersionCode else incoming.versionCode.toLong()
            check(next>old){"A versão baixada não é mais nova que a instalada"}
            @Suppress("DEPRECATION")
            fun legacy(info:PackageInfo?)=info?.signatures?.map{it.toCharsString()}?.toSet().orEmpty()
            fun modern(info:PackageInfo?)=if(Build.VERSION.SDK_INT>=28)info?.signingInfo?.apkContentsSigners?.map{it.toCharsString()}?.toSet().orEmpty() else legacy(info)
            // 3.13.1: no Android 9/10, getPackageArchiveInfo costuma devolver signingInfo vazio para APK baixado.
            // Nesses casos lê a assinatura v1 (GET_SIGNATURES), presente no APK, em vez de recusar a atualização.
            @Suppress("DEPRECATION")
            val expected=modern(installed).ifEmpty{legacy(pm.getPackageInfo(c.packageName,PackageManager.GET_SIGNATURES))}
            @Suppress("DEPRECATION")
            val actual=modern(incoming).ifEmpty{legacy(pm.getPackageArchiveInfo(tmp.absolutePath,PackageManager.GET_SIGNATURES))}
            check(expected.isNotEmpty()){"Não foi possível ler a assinatura do app instalado"}
            check(actual.isNotEmpty()){"Não foi possível ler a assinatura do APK baixado"}
            check(expected==actual){"A assinatura do APK baixado é diferente da instalada"}
            file.delete();check(tmp.renameTo(file));return file
        }finally{conn?.disconnect();tmp.delete()}
    }
}

package com.deskdock.app.data
import android.app.Application
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.time.Instant

class DeskDockApplication:Application(){
    override fun onCreate(){
        super.onCreate()
        val previous=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler{thread,error->
            runCatching {
                HealthMonitor.record(this,"CRASH",error)
                val p=getSharedPreferences("deskdock_health",MODE_PRIVATE)
                val now=System.currentTimeMillis()
                val count=if(now-p.getLong("last_crash",0)<120_000)p.getInt("crashes",0)+1 else 1
                p.edit().putLong("last_crash",now).putInt("crashes",count).commit()
            }
            if(previous!=null)previous.uncaughtException(thread,error) else Process.killProcess(Process.myPid())
        }
    }
}
object HealthMonitor {
    @Synchronized fun record(c:Context,area:String,error:Throwable?=null){
        runCatching {
            val file=File(c.filesDir,"health.log")
            val where=error?.stackTrace?.firstOrNull{it.className.startsWith("com.deskdock.app")}
            val entry=Instant.now().toString()+" · "+area+" · "+(error?.javaClass?.simpleName ?: "falha")+ (where?.let{" · "+it.className.substringAfterLast('.')+":"+it.lineNumber} ?: "")+"\n"
            if(file.length()>64*1024)file.writeText(file.readLines().takeLast(150).joinToString("\n")+"\n")
            file.appendText(entry)
        }
    }
    @Synchronized fun history(c:Context):String=runCatching{File(c.filesDir,"health.log").readLines().takeLast(80).joinToString("\n")}.getOrDefault("").ifBlank{"Nenhuma falha registrada."}
    @Synchronized fun clear(c:Context){File(c.filesDir,"health.log").delete()}
    fun safeMode(c:Context):Boolean {
        val p=c.getSharedPreferences("deskdock_health",Context.MODE_PRIVATE)
        return p.getBoolean("safe",false) || (p.getInt("crashes",0)>=2 && System.currentTimeMillis()-p.getLong("last_crash",0)<600_000)
    }
    fun setSafe(c:Context,value:Boolean){
        c.getSharedPreferences("deskdock_health",Context.MODE_PRIVATE).edit().putBoolean("safe",value).putInt("crashes",0).apply()
    }
    data class Metrics(val pssMb:Long,val heapMb:Long,val cpu:Double?)
    class Sampler {
        private var cpu=Process.getElapsedCpuTime();private var time=SystemClock.elapsedRealtime()
        fun sample():Metrics {
            val now=SystemClock.elapsedRealtime();val total=Process.getElapsedCpuTime()
            val elapsed=now-time
            val percent=if(elapsed>0)(100.0*(total-cpu)/elapsed/Runtime.getRuntime().availableProcessors().coerceAtLeast(1)).coerceIn(0.0,100.0) else null
            cpu=total;time=now
            val mem=Debug.MemoryInfo();Debug.getMemoryInfo(mem)
            val r=Runtime.getRuntime()
            return Metrics(mem.totalPss/1024L,(r.totalMemory()-r.freeMemory())/(1024L*1024L),percent)
        }
    }
}

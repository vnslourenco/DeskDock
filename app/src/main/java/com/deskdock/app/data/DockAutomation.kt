package com.deskdock.app.data

import android.app.*
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.*
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.deskdock.app.MainActivity
import com.deskdock.app.util.WorkSchedule
import java.time.ZonedDateTime

class DockAdminReceiver:DeviceAdminReceiver()

object DockAutomation {
    const val WAKE="com.deskdock.app.WAKE"
    const val TIMER="com.deskdock.app.TIMER"
    const val REMINDER="com.deskdock.app.REMINDER"
    private const val CHANNEL="deskdock_alerts"
    fun prefs(c:Context)=c.getSharedPreferences("deskdock",Context.MODE_PRIVATE)
    fun admin(c:Context)=ComponentName(c,DockAdminReceiver::class.java)
    fun adminEnabled(c:Context)=c.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(admin(c))==true
    fun exactAllowed(c:Context)=Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms()==true
    private fun pending(c:Context,action:String)=PendingIntent.getBroadcast(c,when(action){WAKE->51;REMINDER->55;else->52},
        Intent(c,DockAlarmReceiver::class.java).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun schedule(c:Context,action:String,at:Long?) {
        val alarm=c.getSystemService(AlarmManager::class.java) ?: return;val pi=pending(c,action)
        alarm.cancel(pi)
        if(at==null)return
        try {
            if(exactAllowed(c)) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
            else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
        } catch(_:SecurityException){alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)}
    }
    fun scheduleWake(c:Context) {
        val s=DockSettings.read(prefs(c));val now=ZonedDateTime.now()
        val next=if(s.wake && !HealthMonitor.safeMode(c)) WorkSchedule.nextStart(now,s.start,s.end,s.weekendsOff,s.holidaysOff,s.spHolidays)?.toInstant()?.toEpochMilli() else null
        schedule(c,WAKE,next)
    }
    fun scheduleTimer(c:Context,deadline:Long?)=schedule(c,TIMER,deadline)
    fun scheduleReminder(c:Context,deadline:Long?)=schedule(c,REMINDER,deadline)
    fun setTimer(c:Context,seconds:Long) {
        val end=System.currentTimeMillis()+seconds*1000L
        prefs(c).edit().putLong("timer_end",end).putLong("timer_paused",0).putBoolean("timer_finished",false).apply()
        scheduleTimer(c,end)
    }
    fun finishTimer(c:Context) {
        val p=prefs(c);val end=p.getLong("timer_end",0)
        if(end>0 && end<=System.currentTimeMillis()) {
            p.edit().putLong("timer_end",0).putBoolean("timer_finished",true).apply()
            scheduleTimer(c,null)
            notify(c,52,"Temporizador encerrado","O tempo configurado terminou.")
        }
    }
    fun notify(c:Context,id:Int,title:String,body:String,sound:Boolean=true) {
        try {
            val manager=c.getSystemService(NotificationManager::class.java) ?: return
            val channel=if(sound)CHANNEL else "deskdock_silent"
            manager.createNotificationChannel(NotificationChannel(channel,if(sound)"Alertas DeskDock" else "Lembretes silenciosos",if(sound)NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW).apply{if(!sound){setSound(null,null);enableVibration(false)}})
            val pi=PendingIntent.getActivity(c,100+id,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(id,Notification.Builder(c,channel).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body)).setContentIntent(pi).setAutoCancel(true).build())
        } catch(_:SecurityException){}
    }
    fun openOrNotify(c:Context,title:String) {
        // On newer Android background activity launches may be blocked; notification is the supported fallback.
        if(Build.VERSION.SDK_INT<29 || Settings.canDrawOverlays(c)) {
            val result=runCatching {c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("scheduled_launch",true))}
            if(result.isFailure) notify(c,51,title,"Toque para abrir o painel. O bloqueio de tela do Android continua ativo.")
        } else notify(c,51,title,"Toque para abrir o painel. O bloqueio de tela do Android continua ativo.")
    }
    @Suppress("DEPRECATION")
    fun wakeDisplay(c:Context) {
        runCatching {
            val pm=c.getSystemService(PowerManager::class.java) ?: return
            val lock=pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,"DeskDock:scheduledWake")
            lock.acquire(20_000L)
        }
    }
}

class DockAlarmReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        when(intent.action) {
            DockAutomation.TIMER -> DockAutomation.finishTimer(context)
            DockAutomation.REMINDER -> NotesStore(context).deliverDue()
            DockAutomation.WAKE -> {
                val s=DockSettings.read(DockAutomation.prefs(context))
                if(s.wake && !HealthMonitor.safeMode(context) && s.working(ZonedDateTime.now())) {DockAutomation.wakeDisplay(context);DockAutomation.openOrNotify(context,"Início do expediente")}
                DockAutomation.scheduleWake(context)
            }
            Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val p=DockAutomation.prefs(context);val s=DockSettings.read(p)
                DockAutomation.scheduleWake(context)
                NotesStore(context).deliverDue()
                if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) LocalServerService.start(context)
                val end=p.getLong("timer_end",0)
                if(end>System.currentTimeMillis()) DockAutomation.scheduleTimer(context,end) else DockAutomation.finishTimer(context)
                if(intent.action==Intent.ACTION_BOOT_COMPLETED && s.boot && !HealthMonitor.safeMode(context) && (!s.sleep || s.working(ZonedDateTime.now()))) DockAutomation.openOrNotify(context,"DeskDock iniciado")
            }
        }
    }
}

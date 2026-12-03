package com.deskdock.app.data
import android.content.*
import android.database.sqlite.*
import android.os.BatteryManager
import com.deskdock.app.util.EnergyLogic
import java.time.*
import org.json.JSONObject

object ThermalGate{@Volatile var stage=0}
data class EnergySample(val at:Long,val percent:Int?,val temperature:Float?,val plugged:Boolean?,val currentMa:Int?,val voltageMv:Int?)
data class PowerEvent(val at:Long,val plugged:Boolean)
data class EnergyStatus(val sample:EnergySample?=null,val stage:Int=0,val unpluggedSince:Long?=null,val minutes:Long?=null)
class EnergyStore(private val context:Context):SQLiteOpenHelper(context,"deskdock_energy.db",null,1){
    @Volatile var status=EnergyStatus();private set
    companion object { @Volatile private var instance:EnergyStore?=null; fun get(c:Context):EnergyStore=instance ?: synchronized(this){instance ?: EnergyStore(c.applicationContext).also{instance=it}} }
    private var previous:EnergySample?=null
    private var lastSaved=0L
    private var dischargeStart:EnergySample?=null
    override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE samples(at INTEGER PRIMARY KEY, pct INTEGER, temp REAL, plugged INTEGER, current INTEGER, voltage INTEGER)");db.execSQL("CREATE TABLE power(at INTEGER PRIMARY KEY, plugged INTEGER NOT NULL)")}
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){}
    @Synchronized fun sample(protection:Boolean):EnergyStatus{
        val now=System.currentTimeMillis()
        val intent=context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return status
        val level=intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);val scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE,-1)
        val percent=if(level>=0&&scale>0)(level*100/scale).coerceIn(0,100) else null
        val temp=intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE).takeIf{it in -200..900}?.div(10f)
        val plugged=intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1).takeIf{it>=0}?.let{it!=0}
        val current=runCatching{context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)}.getOrNull()?.takeIf{it!=Int.MIN_VALUE && it in -20_000_000..20_000_000}?.div(1000)
        val voltage=intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0).takeIf{it in 1000..20000}
        val s=EnergySample(now,percent,temp,plugged,current,voltage);val old=previous
        val stage=EnergyLogic.stage(temp,ThermalGate.stage,protection);ThermalGate.stage=stage
        val changed=old?.plugged!=null && plugged!=null && old.plugged!=plugged
        val gap=old==null || now-old.at>90_000L || now<old.at
        if(plugged==false && (gap || changed || dischargeStart==null))dischargeStart=s
        if(plugged!=false)dischargeStart=null
        if(changed && !gap){writableDatabase.insertWithOnConflict("power",null,ContentValues().apply{put("at",now);put("plugged",if(plugged==true)1 else 0)},SQLiteDatabase.CONFLICT_REPLACE)}
        if(lastSaved==0L || now-lastSaved>=300_000L || now<lastSaved || changed){
            val db=writableDatabase
            db.insertWithOnConflict("samples",null,ContentValues().apply{put("at",now);put("pct",percent);put("temp",temp);put("plugged",plugged?.let{if(it)1 else 0});put("current",current);put("voltage",voltage)},SQLiteDatabase.CONFLICT_REPLACE)
            val cutoff=now-7*24*3_600_000L;db.delete("samples","at < ?",arrayOf(cutoff.toString()));db.delete("power","at < ?",arrayOf(cutoff.toString()))
            lastSaved=now
        }
        val start=dischargeStart
        val minutes=if(start?.percent!=null && percent!=null)EnergyLogic.remainingMinutes(start.at,now,start.percent,percent)else null
        status=EnergyStatus(s,stage,start?.at,minutes);previous=s;return status
    }
    @Synchronized fun history(limit:Int=2016):List<EnergySample>{
        val out=mutableListOf<EnergySample>()
        readableDatabase.rawQuery("SELECT at,pct,temp,plugged,current,voltage FROM samples ORDER BY at DESC LIMIT "+limit.coerceIn(1,2400),null).use{c->
            while(c.moveToNext())out.add(EnergySample(c.getLong(0),if(c.isNull(1))null else c.getInt(1),if(c.isNull(2))null else c.getFloat(2),if(c.isNull(3))null else c.getInt(3)!=0,if(c.isNull(4))null else c.getInt(4),if(c.isNull(5))null else c.getInt(5)))
        };return out
    }
    @Synchronized fun events():List<PowerEvent>{
        val out=mutableListOf<PowerEvent>()
        readableDatabase.rawQuery("SELECT at,plugged FROM power ORDER BY at DESC LIMIT 200",null).use{c->while(c.moveToNext())out.add(PowerEvent(c.getLong(0),c.getInt(1)!=0))};return out
    }
}
data class HydrationStatus(val today:Int=0,val goal:Int=2000,val days:List<Pair<String,Int>> = emptyList(),val lastAt:Long=0)
class HydrationStore(c:Context){
    private val p=c.getSharedPreferences("deskdock_hydration",Context.MODE_PRIVATE)
    @Synchronized fun status(goal:Int):HydrationStatus{
        val date=LocalDate.now();val a=runCatching{JSONObject(p.getString("days","{}").orEmpty())}.getOrDefault(JSONObject())
        val days=(0..6).map{val d=date.minusDays(it.toLong()).toString();d to a.optInt(d,0)}
        return HydrationStatus(days.first().second,goal,days,p.getLong("last",0))
    }
    @Synchronized fun add(ml:Int,goal:Int):HydrationStatus{
        require(ml in 1..2000){"Informe um volume de 1 a 2000 ml."}
        val old=status(goal);require(old.today+ml<=20000){"Limite de registro diário atingido."}
        val j=JSONObject();old.days.forEach{(d,v)->j.put(d,v)};j.put(LocalDate.now().toString(),old.today+ml)
        check(p.edit().putString("days",j.toString()).putLong("last",System.currentTimeMillis()).commit())
        return status(goal)
    }
    @Synchronized fun reset(goal:Int):HydrationStatus{
        val j=JSONObject();status(goal).days.forEach{(d,v)->j.put(d,if(d==LocalDate.now().toString())0 else v)};check(p.edit().putString("days",j.toString()).putLong("last",System.currentTimeMillis()).commit());return status(goal)
    }
}

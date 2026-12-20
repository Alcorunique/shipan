package cn.shipan.app

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import java.time.LocalDate
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private fun <T> JSONArray.ls(f: (Int) -> T) = List(length(), f)
private fun Plan.json() = JSONObject().put("mode",mode).put("low",JSONArray(low))
    .put("high",JSONArray(high)).put("ratios",JSONArray(ratios))
private fun JSONObject.plan():Plan {
    fun range(key:String) = getJSONArray(key).run { ls { getDouble(it) } }
    val p=Plan(getString("mode"),range("low"),range("high"),getJSONArray("ratios").run { ls { getInt(it) } })
    require(p.mode in listOf("减脂","增肌","维持") && p.low.size==4 && p.high.size==4 &&
        p.low.indices.all { p.low[it]>0 && p.low[it]<=p.high[it] && p.high[it]<=100000 } &&
        p.ratios.size==4 && p.ratios.all { it in 0..100 } && p.ratios.sum()==100)
    return p
}
internal fun Day.json() = JSONObject().put("date", date.toString()).put("plan", plan.json()).put("closed",closed)
    .put("workouts",JSONArray(workouts.map { w -> JSONObject().put("kind",w.kind).put("minutes",w.minutes)
        .put("kcal",w.kcal).put("extra",w.extra) }))
    .put("seeded",seeded).put("weight",weight).put("meals",JSONArray(meals.map { meal ->
        JSONObject().put("slot",meal.slot).put("skipped",meal.skipped).put("foods",JSONArray(meal.foods.map { f ->
            JSONObject().put("name",f.name).put("grams",f.grams).put("source",f.source)
                .put("values",JSONArray().apply { f.values.forEach { put(it ?: JSONObject.NULL) } })
        }))
    }))
internal fun JSONObject.day():Day {
    val meals = getJSONArray("meals").run { ls { i ->
        val m=getJSONObject(i)
        val foods=m.getJSONArray("foods").run { ls { j ->
            val f=getJSONObject(j)
            val v=f.getJSONArray("values").run { ls { k -> if(isNull(k)) null else getDouble(k) } }
            require(v.size==4 && v.all { it==null || it in 0.0..1e8 })
            Food(f.getString("name"),f.getDouble("grams"),v,f.getString("source").replace("演示","模拟")).also {
                require(it.name.isNotBlank() && it.name.length<=256 && it.grams in 0.0..1e7 && it.source.length<=512)
            }
        } }
        Meal(m.getInt("slot"),foods,m.getBoolean("skipped")).also {
            require(it.slot in 0..3 && it.skipped == foods.isEmpty() && foods.size<=500)
        }
    } }
    require(meals.distinctBy { it.slot }.size==meals.size)
    val weight=if(isNull("weight")) null else getDouble("weight").also { require(it in 0.1..1500.0) }
    val workouts=if(!has("workouts")) emptyList() else getJSONArray("workouts").run {
        require(length()<=100)
        ls { i-> getJSONObject(i).run { Workout(getInt("kind"),getInt("minutes"),getInt("kcal"),getBoolean("extra")) } }
    }
    require(workouts.sumOf {it.minutes}<=1440 && workouts.sumOf {it.kcal}<=20000)
    return Day(LocalDate.parse(getString("date")),getJSONObject("plan").plan(),meals,getBoolean("closed"),weight,optBoolean("seeded",false),workouts)
        .also { require(!it.closed || it.ready()) }
}
fun Day.ready() = plan.ratios.indices.all { i -> plan.ratios[i]==0 || meals.any { it.slot==i } } &&
    evaluate(copy(closed=true)).score!=null

class MarketModel(private val app:Application):AndroidViewModel(app) {
    private val prefs=app.getSharedPreferences("settings",0)
    private val db=Room.databaseBuilder(app,Ledger::class.java,"shipan.db").build()
    private val dao get()=db.records()
    var today by mutableStateOf(LocalDate.now())
        private set
    var defaultIndex by mutableIntStateOf(prefs.getInt("defaultIndex",STATUS).takeIf {it in headline}?:STATUS)
    var marketIndex by mutableIntStateOf(defaultIndex)
    var defaultPeriod by mutableIntStateOf(prefs.getInt("defaultPeriod",1))
    var maMask by mutableIntStateOf(prefs.getInt("maMask",15))
    var showMacd by mutableStateOf(prefs.getBoolean("macd",true))
    var nickname by mutableStateOf(prefs.getString("nickname","").orEmpty())
    var height by mutableStateOf(prefs.getString("height","").orEmpty())
    var currentWeight by mutableStateOf(prefs.getString("currentWeight","").orEmpty())
    var sex by mutableIntStateOf(prefs.getInt("sex",-1))
    var activity by mutableIntStateOf(prefs.getInt("activity",-1))
    fun body()=Body(age,height,currentWeight.ifBlank {
        if(demo) "" else days.lastOrNull {it.weight!=null && !it.seeded}?.weight?.toString().orEmpty()
    },sex,activity)
    var startWeight by mutableStateOf(prefs.getString("goalStart","").orEmpty())
        private set
    fun updateBody(b:Body,target:String=targetWeight) {
        startWeight=goalBaseline(startWeight,targetWeight,target,b.weight)
        targetWeight=target
        age=b.age; height=b.height; currentWeight=b.weight; sex=b.sex; activity=b.activity
        settings()
    }
    var age by mutableStateOf(prefs.getString("age","").orEmpty())
    var targetWeight by mutableStateOf(prefs.getString("targetWeight","").orEmpty())
    val ai=DeepSeek(app)
    var connected by mutableStateOf(ai.configured())
    private var anchor by mutableStateOf(today)
    val market by derivedStateOf { MarketData(days,today,anchor,demo) }
    var averageView by mutableStateOf(prefs.getBoolean("averageView",false))
        private set
    fun chooseAverage(average:Boolean) {
        averageView=average
        prefs.edit().putBoolean("averageView",average).apply()
    }
    var selected by mutableStateOf(today)
    var initialized by mutableStateOf(prefs.getBoolean("profileReady",false))
        private set
    var demo by mutableStateOf(initialized && prefs.getBoolean("demo",false))
        private set
    var light by mutableStateOf(prefs.getBoolean("paperTheme3",false))
    var endpoint by mutableStateOf(prefs.getString("url","").orEmpty())
    var favorites by mutableStateOf(prefs.getString("stars","01").orEmpty())
    var days by mutableStateOf(emptyList<Day>())
        private set
    var plans by mutableStateOf(mapOf<LocalDate,Plan>())
        private set
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf(false)
        private set
    var switching by mutableStateOf(false)
        private set
    val book get()=if(demo) 1 else 0
    fun planFor(date:LocalDate)=plans.filterKeys { it<=date }.maxByOrNull { it.key }?.value
        ?: (if(!demo) plans.minByOrNull { it.key }?.value else null) ?: Plan()
    fun day(date:LocalDate=selected)=days.find { it.date==date } ?: Day(date,planFor(date))
    fun settings() {
        prefs.edit().putBoolean("demo",demo).putBoolean("paperTheme3",light)
            .putInt("defaultIndex",defaultIndex).putInt("defaultPeriod",defaultPeriod)
            .putInt("maMask",maMask).putBoolean("macd",showMacd)
            .putString("nickname",nickname).putString("height",height)
            .putBoolean("profileReady",initialized).putString("goalStart",startWeight)
            .putString("currentWeight",currentWeight).putInt("sex",sex).putInt("activity",activity)
            .putString("age",age).putString("targetWeight",targetWeight)
            .putString("start$book",anchor.toString())
            .putString("url",endpoint).putString("stars",favorites).apply()
    }
    fun toast(msg:String) = Toast.makeText(app,msg,Toast.LENGTH_SHORT).show()
    private fun runIo(message:String, job:suspend ()->Unit) {
        if(busy) return
        busy=true
        viewModelScope.launch {
            try { job() } catch(e:Exception) {
                if(e is CancellationException) throw e
                android.util.Log.e("Shipan","Storage error: "+e.javaClass.simpleName)
                toast(message)
            } finally { busy=false;switching=false }
        }
    }
    private fun row(d:Day,id:Int=book)=Ledger.Record(id,d.date.toString(),d.json().toString())
    private fun planRow(date:LocalDate,p:Plan,id:Int=book)=Ledger.Record(id,"p$date",p.json().toString())
    init { load() }
    fun refreshDate() {
        val now=LocalDate.now()
        if(today!=now && !busy) {
            if(selected==today || selected>now) selected=now
            today=now
        }
    }
    fun load(useDemo:Boolean=demo, reset:Boolean=false) = runIo("读取失败，请重试。原记录已保留") {
        switching=true
        val id=if(useDemo) 1 else 0
        failure=days.isEmpty()
        val (history,versions)=withContext(Dispatchers.IO) {
            var rows=dao.read(id)
            if(useDemo && (reset || rows.isEmpty())) {
                val data=simulationYear(today).map { row(it,id) }
                db.runInTransaction { dao.clear(id); dao.put(data) }
                rows=data
            }
            val (p,d)=rows.partition { it.stamp.startsWith("p") }
            val saved=d.map { JSONObject(it.body).day() }
            val history=if(useDemo && saved.size in 1..365 && !prefs.contains("annualSim"))
                simulationYear(today,saved) else saved
            if(history.size>saved.size) dao.put(history.take(history.size-saved.size).map { row(it,id) })
            history to p.associate {
                LocalDate.parse(it.stamp.drop(1)) to JSONObject(it.body).plan()
            }
        }
        anchor=if(reset) today else prefs.getString("start$id",null)?.let {LocalDate.parse(it)} ?: today
        if(useDemo) prefs.edit().putBoolean("annualSim",true).apply()
        days=history
        plans=versions
        selected=today
        marketIndex=defaultIndex
        demo=useDemo
        failure=false
        settings()
    }
    fun save(d:Day, done:()->Unit={})=runIo("记录未能保存，请重试") {
        val entry=d.copy(closed=d.closed && d.ready(),seeded=false)
        withContext(Dispatchers.IO) { dao.put(listOf(row(entry))) }
        days=(days.filterNot { it.date==d.date } + entry).sortedBy { it.date }
        done()
    }
    fun begin(b:Body,target:String,p:Plan,from:LocalDate) {
        if(demo || !b.complete() || !validGoal(target)) return
        setPlan(p,from,b.weight.toDouble()) {
            initialized=true
            updateBody(b,target)
            marketIndex=defaultIndex
        }
    }
    fun setPlan(p:Plan,start:LocalDate,initialKg:Double?=null,done:()->Unit)=runIo("计划未能保存") {
        val existing=day(start)
        val first=existing.copy(plan=p,weight=existing.weight?:initialKg)
        withContext(Dispatchers.IO) {
            dao.put(listOf(planRow(start,p)) + if(start==today) listOf(row(first)) else emptyList())
        }
        plans=plans+(start to p)
        if(start==today) days=(days.filterNot { it.date==start } + first).sortedBy { it.date }
        done()
    }
    fun export(uri:Uri)=runIo("导出失败，请更换位置") {
        val history=days
        val versions=plans
        withContext(Dispatchers.IO) {
            val data=JSONObject().put("version",1).put("demo",demo).put("start",anchor.toString())
                .put("days",JSONArray(history.map { it.json() }))
                .put("plans",JSONObject().apply { versions.forEach { (d,p)-> put(d.toString(),p.json()) } })
            requireNotNull(app.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(data.toString()) }
        }
        toast("已导出当前账本")
    }
    fun restore(uri:Uri)=runIo("导入失败，请检查文件和账本类型。原记录已保留") {
        switching=true
        val (history,versions,origin)=withContext(Dispatchers.IO) {
            val bytes=requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                val buf=ByteArray(8192)
                val out=java.io.ByteArrayOutputStream()
                while(true) {
                    val n=input.read(buf)
                    if(n<0) break
                    require(out.size()+n<=16*1024*1024)
                    out.write(buf,0,n)
                }
                out.toByteArray()
            }
            val data=JSONObject(bytes.decodeToString())
            require(data.getInt("version")==1 && data.getBoolean("demo")==demo)
            val items=data.getJSONArray("days").run { ls { getJSONObject(it).day() } }.sortedBy { it.date }
            require(demo || items.none {it.seeded})
            require(items.distinctBy { it.date }.size==items.size && items.all { it.date.year>=1900 && it.date<=today })
            val versions=data.getJSONObject("plans").run {
                keys().asSequence().associate { LocalDate.parse(it) to getJSONObject(it).plan() }
            }
            val launch=LocalDate.parse(data.optString("start",today.toString()))
            require(launch.year>=1900 && launch<=today)
            val rows=items.map { row(it) }+versions.map { planRow(it.key,it.value) }
            db.runInTransaction { dao.clear(book); dao.put(rows) }
            Triple(items,versions,launch)
        }
        anchor=origin
        settings()
        days=history
        plans=versions
        selected=today
        toast("已恢复 ${history.size} 天记录")
    }
}

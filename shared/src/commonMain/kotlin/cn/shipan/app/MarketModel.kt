package cn.shipan.app

import androidx.compose.runtime.*

import kotlinx.coroutines.*

import kotlinx.serialization.*

private class Preferences(private val host: Platform) {
    fun getInt(key: String, fallback: Int) = host.preference(key)?.toIntOrNull() ?: fallback
    fun getString(key: String, fallback: String?) = host.preference(key) ?: fallback
    fun getBoolean(key: String, fallback: Boolean) = host.preference(key)?.toBooleanStrictOrNull() ?: fallback
    fun contains(key: String) = host.preference(key) != null
    fun set(key: String, value: Any) = host.setPreference(key, value.toString())
}

fun Day.ready() = plan.ratios.indices.all { i -> plan.ratios[i]==0 || meals.any { it.slot==i } } &&
    evaluate(copy(closed=true)).score!=null

class MarketModel(val platform: Platform, private val scope: CoroutineScope) {
    private val prefs=Preferences(platform)
    var today by mutableStateOf(localNow().date)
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
    val ai=DeepSeek(platform)
    var connected by mutableStateOf(ai.configured())
    private var anchor by mutableStateOf(today)
    val market by derivedStateOf { MarketData(days,today,anchor,demo) }
    var averageView by mutableStateOf(prefs.getBoolean("averageView",false))
        private set
    fun chooseAverage(average:Boolean) {
        averageView=average
        prefs.set("averageView",average)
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
        prefs.set("demo",demo)
        prefs.set("paperTheme3",light)
        prefs.set("defaultIndex",defaultIndex)
        prefs.set("defaultPeriod",defaultPeriod)
        prefs.set("maMask",maMask)
        prefs.set("macd",showMacd)
        prefs.set("nickname",nickname)
        prefs.set("height",height)
        prefs.set("profileReady",initialized)
        prefs.set("goalStart",startWeight)
        prefs.set("currentWeight",currentWeight)
        prefs.set("sex",sex)
        prefs.set("activity",activity)
        prefs.set("age",age)
        prefs.set("targetWeight",targetWeight)
        prefs.set("start$book",anchor.toString())
        prefs.set("url",endpoint)
        prefs.set("stars",favorites)
    }
    fun toast(msg:String) = platform.notice(msg)
    private fun runIo(message:String, job:suspend ()->Unit) {
        if(busy) return
        busy=true
        scope.launch {
            try { job() } catch(e:Exception) {
                if(e is CancellationException) throw e
                toast(message)
            } finally { busy=false;switching=false }
        }
    }
    private fun row(d: Day) = d.date.toString() to codec.encodeToString(d)
    private fun planRow(date: LocalDate, p: Plan) = "p$date" to codec.encodeToString(p)
    private fun write(id: Int, rows: Map<String,String>, replace: Boolean = false) {
        check(platform.writeRows(id, codec.encodeToString(rows), replace))
    }
    init { load() }
    fun refreshDate() {
        val now=localNow().date
        if(today!=now && !busy) {
            if(selected==today || selected>now) selected=now
            today=now
        }
    }
    fun load(useDemo:Boolean=demo, reset:Boolean=false) = runIo("读取失败，请重试。原记录已保留") {
        switching=true
        val id=if(useDemo) 1 else 0
        failure=days.isEmpty()
        val (history,versions)=withContext(Dispatchers.Default) {
            var rows=codec.decodeFromString<Map<String,String>>(checkNotNull(platform.readRows(id)))
            if(useDemo && (reset || rows.isEmpty())) {
                rows=simulationYear(today).associate(::row)
                write(id,rows,true)
            }
            val (p,d)=rows.entries.partition { it.key.startsWith("p") }
            val saved=d.map { decodeDay(it.value) }.sortedBy { it.date }
            val history=if(useDemo && saved.size in 1..365 && !prefs.contains("annualSim"))
                simulationYear(today,saved) else saved
            if(history.size>saved.size) write(id,history.take(history.size-saved.size).associate(::row))
            history to p.associate {
                LocalDate.parse(it.key.drop(1)) to codec.decodeFromString<Plan>(it.value).checked()
            }
        }
        anchor=if(reset) today else prefs.getString("start$id",null)?.let {LocalDate.parse(it)} ?: today
        if(useDemo) prefs.set("annualSim",true)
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
        withContext(Dispatchers.Default) { write(book,mapOf(row(entry))) }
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
        withContext(Dispatchers.Default) {
            write(book,mapOf(planRow(start,p)) + if(start==today) mapOf(row(first)) else emptyMap())
        }
        plans=plans+(start to p)
        if(start==today) days=(days.filterNot { it.date==start } + first).sortedBy { it.date }
        done()
    }
    fun export(name:String)=runIo("导出失败，请更换位置") {
        val data=Backup(1,demo,anchor,days,plans.mapKeys {it.key.toString()})
        val encoded=withContext(Dispatchers.Default) { codec.encodeToString(data) }
        platform.exportBackup(name,encoded)
    }

    fun restore(text:String)=runIo("导入失败，请检查文件和账本类型。原记录已保留") {
        switching=true
        val data=withContext(Dispatchers.Default) {
            val data=decodeBackup(text,demo,today)
            val rows=data.days.associate(::row) + data.plans.map { (d,p)->planRow(LocalDate.parse(d),p) }
            write(book,rows,true)
            data
        }
        anchor=data.start
        settings()
        days=data.days
        plans=data.plans.mapKeys { LocalDate.parse(it.key) }
        selected=today
        toast("已恢复 ${days.size} 天记录")
    }
}

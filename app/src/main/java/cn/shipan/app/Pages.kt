package cn.shipan.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import java.time.YearMonth
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.*

@Composable fun Quotes(vm:MarketModel,index:Int,select:(Int)->Unit,open:(Int)->Unit) {
    var span by rememberSaveable { mutableIntStateOf(1) }
    var weight by remember { mutableStateOf(false) }
    var food by remember { mutableStateOf<Food?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    val d=vm.day(vm.today)
    val labels=metrics+"体重"
    val length=listOf(7,30,90,365)[span]
    val history=remember(vm.days,vm.today,length) {
        val byDate=vm.days.associateBy { it.date }
        List(length){byDate[vm.today.minusDays((length-it-1).toLong())]}
    }
    val series=remember(history) {
        history.map { day-> if(day==null) List<Double?>(5){null} else evaluate(day).totals+day.weight }
    }
    val values=series.map { it[index] }
    val p=d.plan
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)) {
        MarketList(vm,open)
        Head("指标走势","记录体重"){weight=true}
        Tabs(listOf("近 7 日","近 30 日","近 90 日","近一年"),span){span=it}
        Head(labels[index]+"  ·  "+unitOf(index),if(index==4) "记录体重" else ""){weight=true}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            listOf("今天" to values.last(),"区间均值" to values.filterNotNull().ifEmpty { null }?.average(),
                "记录天数" to values.count { it!=null }.toDouble()).forEachIndexed { i,(k,v)->
                Column {
                    Note(k)
                    Text(v.fmt(if(i==2) 0 else 1),fontFamily=mono,fontWeight=FontWeight.Bold,fontSize=20.sp)
                }
            }
        }
        Trend(values,p.low.getOrNull(index),p.high.getOrNull(index))
        Note(if(index==4) "体重记录用于查看趋势。个人盘同步至「我的」，已确认的评分计划不变。" else
            "背景带为当前计划 ${p.low[index].fmt(0)}–${p.high[index].fmt(0)} ${unitOf(index)} · 含未收盘摄入")
        Head("自选指标","记录体重"){weight=true}
        Note("点星标置顶，点指标查看走势。右列为较昨日的摄入或体重变化。")
        val order=vm.favorites.mapNotNull { it.digitToIntOrNull() }+labels.indices.filter { it.toString() !in vm.favorites }
        order.forEach { i->
            val starred=i.toString() in vm.favorites
            val value=series.last()[i]
            val delta=series[length-2][i]?.let { value?.minus(it) }
            Row(Modifier.fillMaxWidth().clickable { select(i) }.padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(starred) "★" else "☆",fontSize=21.sp,color=if(starred) accent else muted,
                    modifier=Modifier.clickable {
                        vm.favorites=if(starred) vm.favorites.replace(i.toString(),"") else "$i"+vm.favorites
                        vm.settings()
                    }.padding(vertical=8.dp).width(34.dp))
                Text(labels[i],fontSize=14.sp,color=if(i==index) accent else ink,modifier=Modifier.weight(1f))
                Text(value.fmt()+" "+unitOf(i),fontFamily=mono,fontSize=13.sp)
                Box(Modifier.width(80.dp),contentAlignment=Alignment.CenterEnd) {
                    Text(delta?.signed() ?: "—",fontFamily=mono,color=muted,fontSize=14.sp)
                }
            }
            Line()
        }
        Head("食物档案")
        OutlinedTextField(search,{search=it},label={Text("搜索食物或历史记录")},singleLine=true,modifier=Modifier.fillMaxWidth())
        val all=remember(vm.days){vm.days.flatMap { it.meals }.flatMap { it.foods }}
        val frequency=remember(all){all.groupingBy {it.name}.eachCount()}
        (catalog+all.asReversed()).distinctBy { it.name }.filter { it.name.contains(search.trim()) }
            .sortedByDescending { item -> frequency[item.name]?:0 }.take(if(search.isEmpty()) 6 else 40).forEach { f->
                Row(Modifier.fillMaxWidth().clickable { food=f }.padding(vertical=14.dp)) {
                    Text(f.name,modifier=Modifier.weight(1f),fontSize=14.sp)
                    Note("累计记录 ${frequency[f.name]?:0} 次  ›")
                }
                Line()
            }
        Spacer(Modifier.height(18.dp))
    }
    if(weight) {
        var value by remember { mutableStateOf(d.weight?.toString().orEmpty()) }
        val n=value.toDoubleOrNull()
        AlertDialog(onDismissRequest={weight=false},title={Text("今日体重")},text={
            OutlinedTextField(value,{value=it},singleLine=true,label={Text("千克（kg）")},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        },confirmButton={TextButton(enabled=n!=null && n in 0.1..1500.0 && (vm.demo || vm.body().copy(weight=value).complete()),onClick={
            vm.save(d.copy(weight=n)){
                if(!vm.demo) vm.updateBody(vm.body().copy(weight=value))
                weight=false;select(4)
            }
        }){Text("保存")}},dismissButton={TextButton(onClick={weight=false}){Text("取消")}})
    }
    food?.let { f->
        val recent=history.filterNotNull().flatMap { it.meals }.flatMap { it.foods }
        val entries=recent.filter { it.name==f.name }
        val total=recent.mapNotNull { it.values[1] }.sum()
        val share=if(total>0 && entries.any { it.values[1]!=null }) 100*entries.mapNotNull { it.values[1] }.sum()/total else null
        AlertDialog(onDismissRequest={food=null},title={Text(f.name)},text={Column {
            Note((if(f.grams>0) "每 ${f.grams.fmt(0)} g" else "整餐")+" · "+f.source)
            metrics.indices.forEach { i-> Text("${metrics[i]}   ${f.values[i].fmt()} ${unitOf(i)}",modifier=Modifier.padding(top=8.dp)) }
            Spacer(Modifier.height(14.dp))
            Line()
            Note("近 $length 天共记录 ${entries.size} 次\n有重量记录合计 ${entries.sumOf { it.grams }.fmt(0)} g\n占已知蛋白质摄入 ${share.fmt()}%",Modifier.padding(top=12.dp))
        }},confirmButton={TextButton(onClick={food=null}){Text("关闭")}})
    }
}

@Composable fun Review(vm:MarketModel,go:()->Unit,edit:(Int?)->Unit) {
    val d=vm.day()
    val r=evaluate(d)
    val byDate=remember(vm.days){vm.days.associateBy { it.date }}
    var period by rememberSaveable { mutableIntStateOf(1) }
    val month=YearMonth.from(d.date)
    val start=when(period){
        0->d.date.minusDays((d.date.dayOfWeek.value-1).toLong())
        1->month.atDay(1)
        else->d.date.withDayOfYear(1)
    }
    val end=when(period){0->start.plusDays(6);1->month.atEndOfMonth();else->start.plusYears(1).minusDays(1)}
    val records=remember(vm.days,start,end) {vm.days.filter { it.closed && it.date in start..end }}
    val scores=records.mapNotNull { vm.market.at(it.date,STATUS).close }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)) {
        PageTitle("收盘复盘",if(vm.demo) "模拟盘" else "个人盘")
        Tabs(listOf("周报","月报","年报"),period){period=it}
        fun shift(n:Long)=when(period){0->d.date.plusWeeks(n);1->d.date.plusMonths(n);else->d.date.plusYears(n)}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick={vm.selected=shift(-1)}){Text("‹ 上期")}
            Text(when(period){0->"${start.monthValue}/${start.dayOfMonth} – ${end.monthValue}/${end.dayOfMonth}";1->"${d.date.year} 年 ${month.monthValue} 月";else->"${d.date.year} 年"},fontWeight=FontWeight.Bold)
            TextButton(onClick={vm.selected=minOf(vm.today,shift(1))},enabled=end<vm.today){Text("下期 ›")}
        }
        val mean=if(scores.isEmpty()) "—" else scores.average().price()
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            listOf("已收盘" to (scores.size.toString()+" 天"), "状态均值" to mean, "最高" to scores.maxOrNull().price(), "最低" to scores.minOrNull().price()).forEach { (label,v) ->
                Column { Note(label); Text(v,fontSize=14.sp,fontWeight=FontWeight.Medium) }
            }
        }
        Spacer(Modifier.height(10.dp))
        val first=start.minusDays((start.dayOfWeek.value-1).toLong())
        val weekCount=((end.toEpochDay()-first.toEpochDay())/7+1).toInt()
        val annual=period==2
        val settled=vm.market
        @Composable fun cell(date:LocalDate,modifier:Modifier) {
            val e=byDate[date]
            val score=if(e?.closed==true) settled.at(date,STATUS).close else null
            val gain=if(score==null) null else settled.at(date,STATUS).percent
            val mapColor=tint(gain)
            val active=date in start..minOf(vm.today,end)
            val chosen=d.date==date
            val shape=RoundedCornerShape(if(annual) 2.dp else 6.dp)
            val bg=if(gain==null) Color.Transparent else mapColor.copy(alpha=.16f+.78f*(sqrt(abs(gain)/10.0)).toFloat().coerceIn(0f,1f))
            Box(modifier.padding(if(annual) 1.dp else 2.dp).clip(shape)
                .background(if(active) bg else Color.Transparent)
                .border(if(chosen) 2.dp else 0.6.dp,when {chosen->accent;active->grid;else->Color.Transparent},shape)
                .clickable(enabled=active){vm.selected=date},contentAlignment=Alignment.Center) {
                if(!annual && date in start..end) {
                    Text(date.dayOfMonth.toString(),color=if(!active) muted.copy(.4f) else if(gain!=null && abs(gain)>5 && vm.light) Color.White else ink,
                        fontSize=13.sp,fontFamily=mono)
                }
                if(active && score==null && !e?.meals.isNullOrEmpty()) Box(Modifier.align(Alignment.BottomCenter)
                    .padding(bottom=2.dp).size(4.dp).background(muted,CircleShape))
            }
        }
        if(annual) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                repeat(weekCount) { w->Column {
                    repeat(7) { i->cell(first.plusDays(w*7L+i),Modifier.size(15.dp)) }
                } }
            }
        } else {
            Row { "一二三四五六日".forEach { Box(Modifier.weight(1f),contentAlignment=Alignment.Center){ Note(it.toString()) } } }
            repeat(weekCount) { w-> Row { repeat(7) { i->cell(first.plusDays(w*7L+i),Modifier.weight(1f).height(38.dp)) } } }
        }
        Note("状态红涨绿跌，灰色持平  ·  小圆点未收盘  ·  空格未记",Modifier.padding(vertical=9.dp))
        Line()
        Head(d.date.toString()+"  "+if(d.closed) "收盘" else "盘中","回看大盘 ›",go)
        val status=settled.at(d.date,STATUS)
        if(!status.sample || vm.demo) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("个人状态  "+status.close.price(),fontSize=20.sp,fontWeight=FontWeight.SemiBold)
                Text("    "+status.delta.pointDelta()+"  "+status.percent.pctText(),color=tint(status.delta),fontSize=14.sp)
            }
        } else Note("模拟行情不计入个人复盘")
        Analysis(vm,d,records,period,start,minOf(end,vm.today))
        if(r.score!=null) {
            val best=r.parts.indices.maxBy { r.parts[it]!! }
            val worst=r.parts.indices.minBy { r.parts[it]!! }
            val high=r.scored[worst]!!>d.plan.high[worst]*r.fraction
            val good=r.parts[worst]==100.0
            val suggestion=if(good) "下次可复用今天的搭配，按实际份量调整。" else if(high)
                "下次记餐时先核对${metrics[worst]}较高的食物份量和配料。" else listOf("核对是否漏记饮料、主食或烹饪用油。",
                "下一餐可考虑搭配鸡蛋或豆腐。","下一餐可考虑搭配一份主食。","核对坚果和烹调用油的份量。")[worst]
            val lines=listOf("${metrics[best]}最接近计划，匹配分 ${r.parts[best].fmt()}。",
                if(good) "四项都在当前目标区间。" else "${metrics[worst]}偏离最多，${if(high) "高于上限" else "低于下限"}。",
                suggestion)
            Column(Modifier.padding(vertical=10.dp).fillMaxWidth().background(panel,RoundedCornerShape(10.dp)).padding(14.dp)) {
                Note("本地规则分析 · ${if(d.closed) "全天目标" else slots[r.slot!!]+"目标"}")
                lines.forEachIndexed { i,s->Text("0${i+1}    $s",fontSize=14.sp,lineHeight=20.sp,modifier=Modifier.padding(top=9.dp)) }
            }
            Note(r.points.joinToString("  →  "){slots[it.slot]+" "+it.score.fmt()+" 分"})
        } else Note("记录并核对餐次后，这里会显示分项分析和用餐建议。")
        WorkoutSection(vm,d)
        MealList(vm,d,edit)
        Spacer(Modifier.height(16.dp))
    }
}
@Composable fun MarketList(vm:MarketModel,open:(Int)->Unit) {
    var sort by rememberSaveable {mutableIntStateOf(0)}
    var group by rememberSaveable {mutableIntStateOf(0)}
    val market=vm.market
    val list=when(group) {
        1 -> headline
        2 -> metrics.indices.toList()
        else -> indices
    }
    val entries=list.map {it to market.at(vm.today,it)}
    val rows=when(sort) {
        1 -> entries.sortedByDescending {it.second.percent}
        2 -> entries.sortedBy {it.second.percent}
        else -> entries
    }
    PageTitle("行情", (if(vm.demo) "模拟盘" else "个人盘")+"   "+vm.today)
    Row(Modifier.fillMaxWidth().height(40.dp),verticalAlignment=Alignment.CenterVertically) {
        listOf("全部","主题指数","营养板块").forEachIndexed {i,label->
            Text(label,color=if(group==i) ink else muted,fontWeight=if(group==i) FontWeight.Bold else FontWeight.Normal,
                fontSize=16.sp,modifier=Modifier.clickable {group=i}.padding(end=20.dp))
        }
    }
    Line()
    Row(Modifier.fillMaxWidth().padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
        Note("指数名称",Modifier.weight(1f))
        Note("近 20 日",Modifier.width(62.dp))
        Text("最新点位",fontSize=12.sp,color=muted,textAlign=TextAlign.End,modifier=Modifier.width(71.dp))
        Text(listOf("涨幅 ⇅","涨幅 ↓","涨幅 ↑")[sort],fontSize=12.sp,color=if(sort==0) muted else accent,
            textAlign=TextAlign.End,modifier=Modifier.width(79.dp).clickable {sort=(sort+1)%3})
    }
    rows.forEach { (metric,q)->
        val c=tint(q.delta?.times(POINTS_PER_UNIT))
        val data=market.daily(metric).takeLast(20)
        val red=up
        val green=down
        val neutral=muted
        Line()
        Row(Modifier.fillMaxWidth().height(58.dp).clickable {open(metric)},verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(indexTitle(metric).removeSuffix("指数"),fontSize=16.sp,fontWeight=FontWeight.Medium,maxLines=1)
                Note("SP  "+(1001+indices.indexOf(metric)))
            }
            Canvas(Modifier.width(62.dp).height(30.dp)) {
                val high=data.maxOf {it.bar?.high?:it.held?:0.0}
                val low=data.minOf {it.bar?.low?:it.held?:0.0}
                fun y(v:Double)=size.height*((high-v)/max(.001,high-low)).toFloat()
                val step=size.width/data.size
                data.forEachIndexed {i,m->
                    val x=step*(i+.5f)
                    val b=m.bar
                    val color=when {b==null || b.close==b.open->neutral;b.close>b.open->red;else->green}
                    if(b!=null) {
                        drawLine(color,Offset(x,y(b.high)),Offset(x,y(b.low)),1f)
                        drawRect(color,Offset(x-step*.34f,y(max(b.open,b.close))),Size(step*.68f,max(1f,abs(y(b.open)-y(b.close)))))
                    } else m.held?.let {drawLine(neutral,Offset(x-step*.4f,y(it)),Offset(x+step*.4f,y(it)),2f)}
                }
            }
            Column(Modifier.width(71.dp),horizontalAlignment=Alignment.End) {
                Text(q.close.price(),color=c,fontSize=15.sp,fontWeight=FontWeight.Medium)
                Text(q.delta.pointDelta(),color=c,fontSize=12.sp)
            }
            Spacer(Modifier.width(9.dp))
            Box(Modifier.width(70.dp).height(32.dp).background(c.copy(.18f),RoundedCornerShape(3.dp)),contentAlignment=Alignment.Center) {
                Text(q.percent.pctText(),fontWeight=FontWeight.SemiBold,fontSize=15.sp,color=c)
            }
        }
    }
    Line()
    Note("较前收涨跌   ·   点击指数看 K 线   ·   启动前为模拟走势",Modifier.padding(vertical=10.dp))
}

internal fun reviewSummary(days:List<Day>,label:String,question:String):String {
    val reports=days.map {it to evaluate(it)}
    return buildString {
        appendLine("$label，共 ${days.size} 天。$question")
        val exercise=days.flatMap {it.workouts}
        if(exercise.isNotEmpty()) appendLine("共运动 ${exercise.sumOf {it.minutes}} 分钟，额外活动 ${days.sumOf {it.extraKcal}} kcal。运动单独奖励，不改变饮食目标，请勿用消耗量抵扣摄入。")
        appendLine("目标模式 "+days.groupingBy {it.plan.mode}.eachCount().entries.joinToString("、"){"${it.key} ${it.value} 天"})
        for(i in metrics.indices) {
            val valid=reports.filter {it.second.scored[i]!=null && it.second.fraction>0}
            val low=valid.count {(d,r)->r.scored[i]!!<d.plan.low[i]*r.fraction}
            val high=valid.count {(d,r)->r.scored[i]!!>d.plan.high[i]*r.fraction}
            val mean=valid.takeIf {it.isNotEmpty()}?.map {it.second.scored[i]!!}?.average()
            appendLine("${metrics[i]}均值 ${mean.fmt()} ${unitOf(i)}，有效${valid.size}天，低于计划${low}天，高于计划${high}天。")
        }
        slots.indices.forEach {i->
            val meals=days.flatMap {it.meals}.filter {it.slot==i && !it.skipped}
            val kcal=meals.filter {m->m.foods.all {it.values[0]!=null}}.map {m->m.foods.sumOf {it.values[0]!!}}
            val scores=reports.mapNotNull { (_,r)->r.points.firstOrNull {it.slot==i}?.score }
            if(scores.isNotEmpty()) appendLine("${slots[i]}独立评分均值 ${scores.average().fmt()} 分。")
            if(kcal.isNotEmpty()) appendLine("${slots[i]}记录${kcal.size}次，平均${kcal.average().fmt(0)}千卡。")
        }
    }
}

@Composable fun Analysis(vm:MarketModel,d:Day,records:List<Day>,period:Int,start:LocalDate,end:LocalDate) {
    val range=listOf("本周","本月","本年")[period]
    var mode by rememberSaveable {mutableIntStateOf(1)}
    var topic by rememberSaveable {mutableIntStateOf(0)}
    val sample=if(mode==0) listOf(d).filter {it.meals.isNotEmpty()} else records
    val title=if(mode==0) d.date.toString()+if(d.closed) " 已收盘" else " 未收盘，营养均值仅按最近有占比的餐次计算" else "$start 至 $end 已收盘记录"
    val question=listOf("找出最影响达标的因素。","重点分析蛋白质与其他营养的匹配。","分析三餐和加餐的热量分布。")[topic]
    val data=remember(sample,title,question) {reviewSummary(sample,title,question)}
    key(data,vm.book) {
        val scope=rememberCoroutineScope()
        var answer by remember {mutableStateOf("")}
        var confirm by remember {mutableStateOf(false)}
        var loading by remember {mutableStateOf(false)}
        Head("DeepSeek 复盘",if(vm.connected) "查看摘要 ›" else ""){confirm=true}
        Tabs(listOf("所选日",range),mode){mode=it}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            listOf("达标分析","营养结构","餐次分布").forEachIndexed {i,text->
                Text(text,fontSize=14.sp,color=if(i==topic) accent else muted,modifier=Modifier.clickable {topic=i}.padding(vertical=12.dp))
            }
        }
        Note(if(sample.isEmpty()) "暂无可分析的记录，周期复盘仅统计已收盘日。" else if(!vm.connected) "请在「我的」配置 DeepSeek Key，下方仍可查看本地分析。" else "$title · ${sample.size} 天")
        if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(answer.isNotEmpty()) Text(answer,fontSize=14.sp,lineHeight=22.sp,modifier=Modifier.padding(vertical=9.dp))
        OutlinedButton(onClick={confirm=true},enabled=vm.connected && !loading && sample.isNotEmpty(),modifier=Modifier.fillMaxWidth()) {
            Text(if(loading) "正在分析…" else if(answer.isEmpty()) "生成复盘" else "重新分析")
        }
        if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("发送到 DeepSeek？")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Note("仅发送以下汇总，会消耗 API 额度。分析供参考。")
                Text(data,fontSize=14.sp,modifier=Modifier.padding(top=10.dp))
            }
        },confirmButton={TextButton(enabled=sample.isNotEmpty() && vm.connected && !loading,onClick={
            confirm=false
            loading=true
            scope.launch {
                try {answer=withContext(Dispatchers.IO){vm.ai.review(data)}}
                catch(e:CancellationException){throw e}
                catch(e:Exception){answer=aiError(e)}
                finally {loading=false}
            }
        }){Text("确认分析")}},dismissButton={TextButton(onClick={confirm=false}){Text("取消")}})
    }
}

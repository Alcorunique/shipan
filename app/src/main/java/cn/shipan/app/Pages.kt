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

@Composable fun Quotes(vm:MarketModel,index:Int,select:(Int)->Unit) {
    var span by rememberSaveable { mutableIntStateOf(1) }
    var weight by remember { mutableStateOf(false) }
    var food by remember { mutableStateOf<Food?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    val d=vm.day(vm.today)
    val labels=metrics+"体重"
    val length=listOf(7,30,90)[span]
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
        PageTitle("指标行情",if(vm.demo) "演示盘 · 截至今天" else "个人盘 · 截至今天")
        Tabs(listOf("近 7 日","近 30 日","近 90 日"),span){span=it}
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
        Note(if(index==4) "体重仅作趋势记录，不参与指数计算。" else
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
        val all=vm.days.flatMap { it.meals }.flatMap { it.foods }
        (catalog+all.asReversed()).distinctBy { it.name }.filter { it.name.contains(search.trim()) }
            .sortedByDescending { item -> all.count { it.name==item.name } }.take(if(search.isEmpty()) 6 else 40).forEach { f->
                Row(Modifier.fillMaxWidth().clickable { food=f }.padding(vertical=14.dp)) {
                    Text(f.name,modifier=Modifier.weight(1f),fontSize=14.sp)
                    Note("累计记录 ${all.count { it.name==f.name }} 次  ›")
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
        },confirmButton={TextButton(enabled=n!=null && n in 0.1..1500.0,onClick={
            vm.save(d.copy(weight=n)){weight=false;select(4)}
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
    val scores=vm.days.filter { it.closed && it.date in start..end }.mapNotNull { evaluate(it).score }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)) {
        PageTitle("收盘复盘",if(vm.demo) "演示盘" else "个人盘")
        Tabs(listOf("周报","月报","年报"),period){period=it}
        fun shift(n:Long)=when(period){0->d.date.plusWeeks(n);1->d.date.plusMonths(n);else->d.date.plusYears(n)}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick={vm.selected=shift(-1)}){Text("‹ 上期")}
            Text(when(period){0->"${start.monthValue}/${start.dayOfMonth} – ${end.monthValue}/${end.dayOfMonth}";1->"${d.date.year} 年 ${month.monthValue} 月";else->"${d.date.year} 年"},fontWeight=FontWeight.Bold)
            TextButton(onClick={vm.selected=minOf(vm.today,shift(1))},enabled=end<vm.today){Text("下期 ›")}
        }
        val mean=if(scores.isEmpty()) "—" else scores.average().price()
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            listOf("已收盘" to (scores.size.toString()+" 天"), "综合均值" to mean, "最高" to scores.maxOrNull().price(), "最低" to scores.minOrNull().price()).forEach { (label,v) ->
                Column { Note(label); Text(v,fontSize=14.sp,fontWeight=FontWeight.Medium) }
            }
        }
        Spacer(Modifier.height(10.dp))
        val first=start.minusDays((start.dayOfWeek.value-1).toLong())
        val weekCount=((end.toEpochDay()-first.toEpochDay())/7+1).toInt()
        val annual=period==2
        val settled=remember(vm.days){statusHistory(vm.days)}
        @Composable fun cell(date:LocalDate,modifier:Modifier) {
            val e=byDate[date]
            val score=e?.takeIf { it.closed }?.let { evaluate(it).score }
            val gain=if(score==null) null else reportFor(e,STATUS,settled).score?.let {it*POINTS_PER_UNIT-settled.opening(date)}
            val mapColor=tint(gain)
            val active=date in start..minOf(vm.today,end)
            val chosen=d.date==date
            val shape=RoundedCornerShape(if(annual) 2.dp else 6.dp)
            val bg=if(gain==null) Color.Transparent else mapColor.copy(alpha=.16f+.78f*(abs(gain)/40).toFloat().coerceIn(0f,1f))
            Box(modifier.padding(if(annual) 1.dp else 2.dp).clip(shape)
                .background(if(active) bg else Color.Transparent)
                .border(if(chosen) 2.dp else 0.6.dp,when {chosen->accent;active->grid;else->Color.Transparent},shape)
                .clickable(enabled=active){vm.selected=date},contentAlignment=Alignment.Center) {
                if(!annual && date in start..end) {
                    Text(date.dayOfMonth.toString(),color=if(!active) muted.copy(.4f) else if(gain!=null && abs(gain)>25 && vm.light) Color.White else ink,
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
        Text("综合 "+r.score.price()+" 点",color=ink,fontSize=21.sp,fontWeight=FontWeight.Bold)
        val status=reportFor(d,STATUS,settled)
        val delta=status.score?.minus(settled.opening(d.date)/POINTS_PER_UNIT)
        Text("个人状态  "+(status.score?:settled.opening(d.date)/POINTS_PER_UNIT).price()+"   "+
            (if(!d.closed && delta!=null) "预计 " else "")+delta.pointDelta(),color=tint(delta?.times(POINTS_PER_UNIT)),
            fontSize=15.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=5.dp))
        if(r.score!=null) {
            val best=r.parts.indices.maxBy { r.parts[it]!! }
            val worst=r.parts.indices.minBy { r.parts[it]!! }
            val high=r.totals[worst]!!>d.plan.high[worst]*r.fraction
            val good=r.parts[worst]==100.0
            val suggestion=if(good) "下次可复用今天的搭配，按实际份量调整。" else if(high)
                "下次记餐时先核对${metrics[worst]}较高的食物份量和配料。" else listOf("核对是否漏记饮料、主食或烹饪用油。",
                "下一餐可考虑搭配鸡蛋或豆腐。","下一餐可考虑搭配一份主食。","核对坚果和烹调用油的份量。")[worst]
            val lines=listOf("${metrics[best]}最接近计划，匹配分 ${r.parts[best].fmt()}。",
                if(good) "四项都在当前目标区间。" else "${metrics[worst]}偏离最多，${if(high) "高于上限" else "低于下限"}。",
                suggestion)
            Column(Modifier.padding(vertical=10.dp).fillMaxWidth().background(panel,RoundedCornerShape(10.dp)).padding(14.dp)) {
                Note("本地规则分析 · ${if(d.closed) "全天目标" else "阶段目标"}")
                lines.forEachIndexed { i,s->Text("0${i+1}    $s",fontSize=14.sp,lineHeight=20.sp,modifier=Modifier.padding(top=9.dp)) }
            }
            Note(r.points.joinToString("  →  "){slots[it.slot]+" "+it.score.price()})
        } else Note("记录并核对餐次后，这里会显示分项分析和用餐建议。")
        MealList(vm,d,edit)
        Spacer(Modifier.height(16.dp))
    }
}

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


@Composable fun DateSwitch(vm:MarketModel) {
    val date=vm.selected
    Text("‹",color=muted,fontSize=24.sp,modifier=Modifier.clickable { vm.selected=date.minusDays(1) }.padding(horizontal=10.dp))
    Text(if(date==vm.today) "今天  %02d/%02d".format(date.monthValue,date.dayOfMonth) else date.toString(),
        color=ink,fontSize=14.sp,modifier=Modifier.clickable { vm.selected=vm.today }.padding(vertical=6.dp))
    Text("›",fontSize=24.sp,color=if(date==vm.today) grid else muted,modifier=Modifier
        .clickable(enabled=date<vm.today){vm.selected=date.plusDays(1)}.padding(start=10.dp,end=4.dp))
}

data class Snapshot(val index:Int,val score:Double?,val delta:Double?,val percent:Double?)
fun snapshot(vm:MarketModel,id:Int):Snapshot {
    val q=vm.market.at(vm.selected,id)
    return Snapshot(id,q.close,q.delta,q.percent)
}
@Composable fun TerminalHeader(vm:MarketModel,metric:Int,screen:Int,choose:(Int)->Unit,changeTab:(Int)->Unit,profile:()->Unit) {
    val topColor=if(vm.light) terminalRed else panel
    val all=indices
    val position=all.indexOf(metric)
    var picker by remember { mutableStateOf(false) }
    val title=when(screen) { 1->"大盘热力图";2->"涨跌排行";else->indexTitle(metric) }
    Box(Modifier.fillMaxWidth().height(52.dp).background(topColor)) {
        Text("食盘",color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,
            modifier=Modifier.align(Alignment.CenterStart).clickable {profile()}.padding(horizontal=13.dp,vertical=9.dp))
        Row(Modifier.align(Alignment.Center),verticalAlignment=Alignment.CenterVertically) {
            if(screen==0) Text("‹",fontSize=25.sp,color=Color.White.copy(.9f),modifier=Modifier.clickable {
                choose(all[(position+all.lastIndex)%all.size])
            }.padding(horizontal=15.dp))
            Column(Modifier.clickable {picker=true},horizontalAlignment=Alignment.CenterHorizontally) {
                Text(title,color=Color.White,fontSize=18.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold)
                Text((if(vm.demo) "模拟盘" else "个人盘")+"  "+vm.day().plan.mode+"计划",fontSize=12.sp,lineHeight=16.sp,color=Color.White.copy(.88f))
            }
            if(screen==0) Text("›",fontSize=25.sp,color=Color.White.copy(.9f),modifier=Modifier.clickable {
                choose(all[(position+1)%all.size])
            }.padding(horizontal=15.dp))
        }
        Box(Modifier.align(Alignment.CenterEnd).size(46.dp).clickable { picker=true },contentAlignment=Alignment.Center) {
            Canvas(Modifier.size(21.dp)) {
                val s=size.width/20
                for(i in 0..2) {
                    val y=(4+6*i)*s
                    drawCircle(Color.White,s,androidx.compose.ui.geometry.Offset(2*s,y))
                    drawLine(Color.White,androidx.compose.ui.geometry.Offset(5*s,y),androidx.compose.ui.geometry.Offset(19*s,y),1.6f*s)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().height(37.dp)) {
        listOf("状态","减脂","增肌","热力图","排行").forEachIndexed { i,name->
            val on=if(i<headline.size) screen==0 && metric==headline[i] else screen==i-headline.size+1
            Box(Modifier.fillMaxHeight().weight(1f).clickable { if(i<headline.size) choose(headline[i]) else changeTab(i-headline.size+1) },
                contentAlignment=Alignment.Center) {
                Text(name,fontSize=15.sp,fontWeight=if(on) FontWeight.Bold else FontWeight.Normal,color=if(on) ink else muted)
                if(on) Box(Modifier.align(Alignment.BottomCenter).size(17.dp,3.dp).background(accent))
            }
        }
    }
    Line()
    if(picker) AlertDialog(onDismissRequest={picker=false},title={Text("切换指数")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            all.forEach { id ->
                val q=snapshot(vm,id)
                Row(Modifier.fillMaxWidth().clickable {choose(id);picker=false}.padding(vertical=12.dp)) {
                    Text(indexTitle(id),modifier=Modifier.weight(1f),fontSize=15.sp)
                    Text(q.score.price(),fontSize=14.sp,color=tint(q.delta?.times(POINTS_PER_UNIT)))
                    Text("   "+q.percent.pctText(),fontSize=14.sp,color=tint(q.delta?.times(POINTS_PER_UNIT)))
                }
                Line()
            }
        }
    },confirmButton={TextButton(onClick={picker=false}){Text("关闭")}})
}

@Composable fun Tape(q:Quote,info:()->Unit) {
    val bar=q.bar
    val color=tint(q.delta?.times(40))
    val amplitude=if(q.base!=null && q.base>0 && bar!=null) ((bar.high-bar.low)*100/q.base).fmt(2)+"%" else "—"
    Row(Modifier.fillMaxWidth().clickable(onClick=info).padding(horizontal=5.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1.56f)) {
            Text(q.close.price(),color=color,fontSize=26.sp,lineHeight=32.sp,letterSpacing=(-.5).sp,fontWeight=FontWeight.Medium,maxLines=1)
            Text(q.delta.pointDelta()+"  "+q.percent.pctText(),fontSize=13.sp,color=color,maxLines=1,letterSpacing=0.sp)
        }
        @Composable fun field(label:String,value:Double?,formatted:String=value.price()) {
            val c=if(value==null) ink else tint(q.base?.let {(value-it)*40})
            Row(Modifier.fillMaxWidth().height(25.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(label,color=muted,fontSize=13.sp)
                Spacer(Modifier.weight(1f))
                Text(formatted,color=c,fontSize=13.sp,letterSpacing=0.sp,maxLines=1,fontWeight=FontWeight.Medium)
            }
        }
        Column(Modifier.weight(1.08f)) {field("高",bar?.high?:q.held);field("低",bar?.low?:q.held)}
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1.08f)) {field("开",bar?.open?:q.held);field("前",q.base)}
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(.97f)) {field("量",null,q.kcal.fmt(0));field("振",null,amplitude)}
    }
}

@Composable fun Boards(vm:MarketModel,screen:Int,edit:(Int?)->Unit,open:(Int)->Unit) {
    val d=vm.day()
    val r=evaluate(d)
    val indices=remember(d,vm.market) { (headline+metrics.indices).map { snapshot(vm,it) } }
    val sectors=indices.takeLast(4)
    val rise=sectors.count { (it.delta?:0.0)>.0001 }
    val fall=sectors.count { (it.delta?:0.0)<-.0001 }
    val flat=sectors.count { it.delta!=null && abs(it.delta)<.0001 }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    var by by rememberSaveable { mutableIntStateOf(0) }
    key(screen) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp)) {
            Row(Modifier.fillMaxWidth().height(46.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(screen==1) "营养板块" else "指数排行",fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                DateSwitch(vm)
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(vm.market.at(d.date,STATUS).sample) Note("模拟行情") else if(d.meals.isEmpty()) Note("未记餐 · 持平") else Note("较前收")
                Note(if(screen==2) "   ·   状态指数较上次结算" else if(d.closed) "   ·   全天目标" else "   ·   分餐评分")
            }
            if(screen==1) {
                if(indices.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(vertical=9.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("上涨  $rise",fontSize=15.sp,color=up,fontWeight=FontWeight.SemiBold)
                        Text("持平  $flat",fontSize=15.sp,color=muted)
                        Text("下跌  $fall",fontSize=15.sp,color=down,fontWeight=FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        listOf(rise to up,flat to muted,fall to down).forEach { (count,c)->
                            if(count>0) Box(Modifier.fillMaxHeight().weight(count.toFloat()).background(c))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                repeat(2) { row->
                    Row(Modifier.fillMaxWidth().padding(bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        repeat(2) { col->
                            val item=sectors[row*2+col]
                            val i=item.index
                            val c=tint(item.delta)
                            val strength=sqrt(abs(item.percent?:0.0)/10.0).coerceIn(0.0,1.0).toFloat()
                            val cell=androidx.compose.ui.graphics.lerp(c,Color.Black,.37f-strength*.3f)
                            Column(Modifier.weight(1f).background(cell)
                                .clickable { open(i) }.padding(10.dp)) {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    Text(metrics[i],fontSize=15.sp,color=Color.White,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                                    Text(item.score.price(),fontSize=13.sp,color=Color.White)
                                }
                                Text(item.percent?.pctText() ?: item.delta?.let {it.pointDelta()+" 点"} ?: "—",
                                    fontSize=20.sp,fontWeight=FontWeight.Bold,color=Color.White,maxLines=1,modifier=Modifier.padding(vertical=3.dp))
                                Text("${r.totals[i].fmt()} ${unitOf(i)}  ›",color=Color.White,fontSize=13.sp)
                            }
                        }
                    }
                }
                Note("点击板块查看走势。涨跌相对前收计算。",Modifier.padding(top=6.dp,bottom=10.dp))
                Line()
                Head("食物贡献")
                FoodMap(d){edit(it)}
            } else {
                Spacer(Modifier.height(10.dp))
                Tabs(listOf("涨幅榜","跌幅榜","点位榜"),sort){sort=it}
                Row(Modifier.fillMaxWidth().padding(vertical=12.dp)) {
                    Note("名称",Modifier.weight(1f))
                    Note("点位",Modifier.width(70.dp))
                    Note("涨跌",Modifier.width(63.dp))
                    Note("涨幅",Modifier.width(72.dp))
                }
                val ranked=indices.sortedByDescending {
                    when(sort){0->it.percent;1->it.percent?.unaryMinus();else->it.score}
                }
                ranked.forEach { q->
                    Line()
                    Row(Modifier.fillMaxWidth().clickable { open(q.index) }.padding(vertical=11.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Text(if(q.index==STATUS) "状态指数" else indexTitle(q.index),fontSize=15.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                        Text(q.score.price(),fontSize=14.sp,modifier=Modifier.width(70.dp))
                        Text(q.delta.pointDelta(),fontSize=13.sp,color=tint(q.delta?.times(POINTS_PER_UNIT)),modifier=Modifier.width(61.dp))
                        val c=tint(q.delta?.times(POINTS_PER_UNIT))
                        Box(Modifier.width(74.dp).background(c.copy(.15f),RoundedCornerShape(4.dp)).padding(vertical=5.dp),contentAlignment=Alignment.Center) {
                            Text(q.percent.pctText(),fontSize=14.sp,color=c,fontWeight=FontWeight.Bold,maxLines=1)
                        }
                    }
                }
                Line()
                Head("食物贡献排行")
                Tabs(listOf("当日","近 7 天","近 30 天"),period){period=it}
                Spacer(Modifier.height(6.dp))
                Tabs(metrics,by){by=it}
                val since=d.date.minusDays(listOf(0L,6L,29L)[period])
                val top=remember(vm.days,d.date,by,since) {
                    vm.days.filter { it.date in since..d.date }.flatMap { it.meals }.flatMap { it.foods }
                        .filter { (it.values[by]?:0.0)>0 }.groupBy { it.name }
                        .mapValues { (_,items)->items.sumOf { it.values[by]!! } }.toList().sortedByDescending { it.second }
                }
                val sum=top.sumOf { it.second }
                Note("按已知摄入量排序，截止所选日期。",Modifier.padding(vertical=12.dp))
                if(top.isEmpty()) Note("暂无可比较的食物")
                top.take(10).forEachIndexed { i,(name,amount)->
                    Column(Modifier.padding(bottom=14.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("%02d".format(i+1),fontFamily=mono,color=if(i<3) accent else muted,fontSize=14.sp)
                            Text("   $name",modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
                            Text("${amount.fmt()} ${unitOf(by)}   ${(amount*100/sum).fmt()}%",fontFamily=mono,fontSize=14.sp)
                        }
                        Box(Modifier.padding(top=6.dp).fillMaxWidth().height(4.dp).background(grid,CircleShape)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth((amount/top.first().second).toFloat()).background(accent,CircleShape))
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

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

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.res.painterResource

@Composable fun Dashboard(vm:MarketModel,edit:(Int?)->Unit,quote:(Int)->Unit,profile:()->Unit) {
    val d=vm.day()
    var screen by rememberSaveable {mutableIntStateOf(0)}
    var metric by vm::marketIndex
    var info by remember {mutableStateOf(false)}
    val q=vm.market.at(d.date,metric)
    val r=remember(d){evaluate(d)}
    val previous=vm.days.lastOrNull {it.date<d.date && it.closed}?.let { evaluate(it) }
    val ref=previous?.parts
    val previousTotals=previous?.totals
    val idea=remember(d,vm.days){nextIdea(d,vm.days)}
    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(screen) { listState.scrollToItem(0) }
    androidx.activity.compose.BackHandler(screen!=0 || metric!=vm.defaultIndex) {
        if(screen!=0) screen=0 else metric=vm.defaultIndex
    }
    Column(Modifier.fillMaxSize()) {
        TerminalHeader(vm,metric,screen,{metric=it;screen=0},{screen=it},profile)
        if(screen!=0) {
            Boards(vm,screen,edit) { metric=it;screen=0 }
            return@Column
        }
        LazyColumn(state=listState,modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=6.dp)) {
        item {
            MarketChart(vm,d,metric,{info=true},profile)
            Line()
            val hint=when {
                q.sample -> if(vm.demo) "模拟点位与餐食样本仅用于试用。" else "模拟行情不计入个人饮食统计和复盘。"
                d.meals.isEmpty() -> "未记录沿用前收。记一餐后查看盘中变化。"
                r.score==null -> "尚缺营养值或计划占比，补全后再计算。"
                else -> {
                    val i=if(metric in 0..3) metric else r.parts.indices.minBy { r.parts[it]!! }
                    val gap=r.totals[i]!!-r.totals[i]!!.coerceIn(d.plan.low[i]*r.fraction,d.plan.high[i]*r.fraction)
                    "均衡 "+r.score.fmt()+" 分   "+when {
                        gap==0.0 -> (if(metric in 0..3) metrics[i] else "四项")+"在目标内"
                        else -> metrics[i]+(if(gap>0) "偏高 " else "偏低 ")+abs(gap).fmt()+" "+unitOf(i)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("解读",modifier=Modifier.clickable {info=true},color=accent,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                Text("   $hint",fontSize=14.sp,color=ink,modifier=Modifier.weight(1f))
            }
            Line()
        }
        item {
            if(idea!=null) {
                Row(Modifier.fillMaxWidth().clickable { edit(4) }.padding(vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Note("下一餐 · 试试之前的搭配")
                        Text(idea.foods.joinToString("、"){it.name},fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Text("  模拟${slots[idea.slot]} ›",fontSize=13.sp,color=accent)
                }
                Line()
            }
            Head("营养板块","查看行情 ›"){quote(0)}
            for(row in 0..1) {
                Row(Modifier.fillMaxWidth().padding(bottom=7.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    for(i in row*2..row*2+1) {
                        val value=r.totals[i]
                        val before=ref?.get(i)
                        val part=r.parts[i]
                        val delta=if(part==null || before==null) null else part-before
                        val c=if(delta==null || abs(delta)<0.05) accent else tint(delta)
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(if(delta!=null && abs(delta)>=0.05) c.copy(.105f) else panel)
                            .clickable { quote(i) }.padding(10.dp)) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text(metrics[i],fontSize=13.sp,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
                                Text(when { delta==null -> "—"; abs(delta)<.05 -> "持平"; else -> delta.signed()+" 分" },
                                    fontSize=11.sp,color=if(delta==null) muted else c)
                            }
                            Row(verticalAlignment=Alignment.Bottom) {
                                Text(value.fmt(if(i==0) 0 else 1),fontSize=21.sp,fontWeight=FontWeight.SemiBold,fontFamily=mono)
                                Note("  "+unitOf(i),Modifier.padding(bottom=2.dp))
                            }
                            val plan=d.plan
                            Box(Modifier.fillMaxWidth().padding(vertical=5.dp).height(3.dp).background(grid,CircleShape)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(((value?:0.0)/plan.high[i]).toFloat().coerceIn(0f,1f)).background(c,CircleShape))
                            }
                            val low=plan.low[i]*r.fraction
                            val high=plan.high[i]*r.fraction
                            val status=when {
                                value==null || r.fraction==0.0 -> "待核对"
                                value<low -> "偏低"
                                value>high -> "偏高"
                                else -> "区间内"
                            }
                            val intake=previousTotals?.get(i)?.let { priorValue->value?.minus(priorValue) }
                            if(intake!=null) Note("摄入 ${intake.signed()} ${unitOf(i)}")
                            Note("全天 ${plan.low[i].fmt(0)}–${plan.high[i].fmt(0)}")
                            if(!d.closed && r.fraction>0.0) Note("阶段 ${low.fmt(1)}–${high.fmt(1)}")
                            Note("$status · 匹配 ${part.fmt()} 分")
                        }
                    }
                }
            }
            Note("色块显示匹配分变化，进度条显示全天摄入进度。")
            Spacer(Modifier.height(12.dp))
            Line()
        }
        item {
            MealList(vm,d,edit)
            Head("食物贡献热力图")
            FoodMap(d){ edit(it) }
            Spacer(Modifier.height(30.dp))
        }
    }
    }
    if(info) AlertDialog(onDismissRequest={info=false},title={Text("点位与涨跌")},text={
        Text("""开盘沿用前收。每餐根据已核对餐次的阶段目标估算，影线记录餐后高低点。全天确认收盘后才累计。漏记、未结算的往日持平。

红涨绿跌。个人状态取均衡、热量和最弱项中限制最大的变化，减脂和增肌按不同权重衡量匹配度。热量偏离目标区间超过 5% 时这三项转跌。单项指数看各自的目标。每日点位相对前收最多涨跌 1.5%，例如前收 3000 点，今日就在 2955 至 3045 点之间波动。

前为上一周期收盘，量为热量（kcal），振为高低差占前收的比例。点均线数值切换显示。MACD 反映点位变化速度。

启动走势从零模拟到约 3000 点。模拟行情不计入个人营养统计。所有指数仅供记录计划执行情况，不能衡量身体健康或实际增肌减脂量。""",fontSize=14.sp,modifier=Modifier.verticalScroll(rememberScrollState()))
    },confirmButton={TextButton(onClick={info=false}){Text("知道了")}})
}

@Composable fun MealList(vm:MarketModel,d:Day,edit:(Int?)->Unit) {
    Head("餐次明细","＋ 记一餐"){edit(null)}
    slots.forEachIndexed { i,name ->
        val m=d.meals.find { it.slot==i }
        val missing=m?.foods?.any { f-> f.values.any { it==null } }==true
        Row(Modifier.fillMaxWidth().clickable { edit(i) }.padding(vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(name,fontSize=14.sp,fontWeight=FontWeight.Medium)
            Text(when {m==null -> "未记录";m.skipped -> "已跳过";else -> m.foods.joinToString("、"){it.name}},
                color=muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                modifier=Modifier.weight(1f).padding(horizontal=12.dp))
            Text(when { m==null -> "＋";m.skipped -> "0 kcal";missing -> "待补全"
                else -> m.foods.sumOf { it.values[0]!! }.fmt(0)+" kcal" },
                fontFamily=mono,color=if(m==null || missing) accent else ink,fontSize=12.sp)
            Text("  ›",color=muted)
        }
        Line()
    }
    val ready=d.ready()
    if(!ready) Note("核对有计划占比的餐次并补齐营养值后可收盘。没吃的餐次可标为跳过。",Modifier.padding(top=10.dp))
    OutlinedButton(onClick={vm.save(d.copy(closed=!d.closed)) {vm.toast(if(d.closed) "已重新开盘" else "全天已结算，可在复盘中查看")}},
        enabled=ready && !vm.busy,modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),shape=RoundedCornerShape(10.dp)) {
        Text(if(d.closed) "重新开盘" else "核对完成，确认收盘")
    }
}


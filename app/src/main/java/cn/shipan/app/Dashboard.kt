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
    val ref=if(d.closed) previous?.parts else previous?.points?.find {it.slot==r.slot}?.parts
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
                    val i=if(metric in 0..3) metric else r.parts.indices.maxBy { (100-r.parts[it]!!)*indexWeights(metric)[it] }
                    val gap=r.scored[i]!!-r.scored[i]!!.coerceIn(d.plan.low[i]*r.fraction,d.plan.high[i]*r.fraction)
                    val match=weightedMatch(r.parts,metric)
                    (r.slot?.let {slots[it]}?:"全天")+" "+match.fmt()+" 分   "+when {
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
            WorkoutSection(vm,d)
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
                            val scored=r.scored[i]
                            val low=plan.low[i]*r.fraction
                            val high=plan.high[i]*r.fraction
                            val status=when {
                                scored==null || r.fraction==0.0 -> "待核对"
                                scored<low -> "偏低"
                                scored>high -> "偏高"
                                else -> "区间内"
                            }
                            val intake=previousTotals?.get(i)?.let { priorValue->value?.minus(priorValue) }
                            if(intake!=null) Note("摄入 ${intake.signed()} ${unitOf(i)}")
                            Note("全天 ${plan.low[i].fmt(0)}–${plan.high[i].fmt(0)}")
                            if(!d.closed && r.fraction>0.0) Note("${slots[r.slot!!]} ${scored.fmt()} / ${low.fmt(1)}–${high.fmt(1)}")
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
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val available=!q.sample && r.score!=null
            val weights=indexWeights(metric)
            Text(indexTitle(metric)+" · "+(if(available) (r.slot?.let {slots[it]}?:"全天")+"匹配" else "评分权重"),
                fontWeight=FontWeight.Bold,color=ink)
            if(available) Text(weightedMatch(r.parts,metric).fmt()+" 分",fontFamily=mono,fontSize=24.sp,
                color=ink,fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=4.dp))
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                listOf("指标","匹配分","权重","计入分").forEachIndexed {i,label->
                    Text(label,fontSize=12.sp,color=muted,modifier=Modifier.weight(1f),
                        textAlign=if(i==0) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End)
                }
            }
            Line()
            weights.forEachIndexed { i,w->
                if(w>0) Row(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                    val v=r.parts[i].takeIf {available}
                    Text(metrics[i],fontSize=14.sp,color=ink,modifier=Modifier.weight(1f))
                    listOf(v.fmt(),"${(w*100).toInt()}%",v?.times(w).fmt(2)).forEachIndexed {j,label->
                        Text(label,fontFamily=mono,fontSize=14.sp,color=if(j==2) ink else muted,modifier=Modifier.weight(1f),
                            textAlign=androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
            Line()
            if(weights[3]>0) {
                Head("脂肪超标怎么扣")
                if(available) {
                    val high=d.plan.high[3]*r.fraction
                    val fat=r.scored[3]!!
                    val gap=if(fat>high) "，超出 "+((fat/high-1)*100).fmt()+"%" else ""
                    Text("摄入 ${fat.fmt()} g，上限 ${high.fmt()} g$gap",fontSize=14.sp,color=ink)
                }
                Text("超出 10% 得 95 分，超出 20% 得 50 分，超出 30% 得 5 分。低于下限时按普通偏差扣分。",fontSize=14.sp)
            }
            Head("分餐与收盘")
            Text("每餐单独评分，盘中看最近一餐。热量偏离区间 10% 得 97 分，20% 得 94 分。收盘按全天总量重算，包含加餐，不累加单餐扣分。",fontSize=14.sp)
            Head("从分数到涨跌")
            Text("匹配分按表中权重相加。热量、脂肪或最弱项的匹配分过低时，减脂和增肌指数可能转跌。额外运动不改变饮食分。单餐饮食涨跌最多 1.5%，全天上限为 ±10%。",fontSize=14.sp)
            Note("红涨绿跌，未结算的往日持平。前为上一周期收盘，量为摄入热量，振为高低差占前收的比例。模拟行情不计入个人复盘。指数只表示计划匹配情况。",Modifier.padding(top=10.dp))
        }
    },confirmButton={TextButton(onClick={info=false}){Text("知道了")}})
}

@Composable fun MealList(vm:MarketModel,d:Day,edit:(Int?)->Unit) {
    val report=remember(d){evaluate(d)}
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
            Column(horizontalAlignment=Alignment.End) {
            val score=report.points.find {it.slot==i}?.score
            if(score!=null) Text(score.fmt()+" 分",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
            else if(m!=null && d.plan.ratios[i]==0) Note("计入全天")
            Text(when { m==null -> "＋";m.skipped -> "0 kcal";missing -> "待补全"
                else -> m.foods.sumOf { it.values[0]!! }.fmt(0)+" kcal" },
                fontFamily=mono,color=if(m==null || missing) accent else ink,fontSize=12.sp)
            }
            Text("  ›",color=muted)
        }
        Line()
    }
    val ready=d.ready()
    if(ready) {
        val final=if(d.closed) report else evaluate(d.copy(closed=true))
        val base=vm.market.editOpen(d.date,STATUS)
        val rate=change(final.project(base,STATUS),base)
        Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
            Text(if(d.closed) "全天收盘" else "预计收盘",modifier=Modifier.weight(1f))
            Text(final.score.fmt()+" 分    ",fontWeight=FontWeight.Bold)
            Text(rate.pctText(),color=tint(rate))
        }
        Note("合计三餐与加餐后，按全天目标重新评分。")
    }
    if(!ready) Note("核对有计划占比的餐次并补齐营养值后可收盘。没吃的餐次可标为跳过。",Modifier.padding(top=10.dp))
    OutlinedButton(onClick={vm.save(d.copy(closed=!d.closed)) {vm.toast(if(d.closed) "已重新开盘" else "全天已结算，可在复盘中查看")}},
        enabled=ready && !vm.busy,modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),shape=RoundedCornerShape(10.dp)) {
        Text(if(d.closed) "重新开盘" else "核对完成，确认收盘")
    }
}


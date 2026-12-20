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
    val series=remember(vm.days,vm.today) {
        if(vm.days.lastOrNull()?.date==vm.today) vm.days else vm.days+vm.day(vm.today)
    }
    var screen by rememberSaveable { mutableIntStateOf(0) }
    var metric by vm::marketIndex
    var compareClose by rememberSaveable { mutableStateOf(false) }
    val previousClose=d.closed || compareClose
    val status=remember(series) {statusHistory(series)}
    val isStatus=metric==STATUS
    val daily=remember(d){evaluate(d)}
    val statusReport=remember(status,d){reportFor(d,STATUS,status)}
    val opening=status.opening(d.date)/POINTS_PER_UNIT
    var info by remember { mutableStateOf(false) }
    val r=remember(d,metric,status){reportFor(d,metric,status)}
    val prev=vm.days.find { it.date==d.date.minusDays(1) && it.closed }?.let {reportFor(it,metric,status)}
    val prior=r.points.dropLast(1).lastOrNull()
    val previousTotals=if(previousClose) prev?.totals else if(prior!=null)
        evaluate(d.copy(meals=d.meals.dropLast(1))).totals else null
    val idea=remember(d,vm.days) { nextIdea(d,vm.days) }
    val base=if(isStatus) opening else if(previousClose) prev?.score else prior?.score
    val held=when {
        r.score!=null -> null
        isStatus -> opening
        d.meals.isEmpty() -> vm.days.lastOrNull { it.closed && it.date<d.date }?.let { reportFor(it,metric).score }
        else -> null
    }
    val shown=if(held!=null) r.copy(score=held) else r
    val ref=if(previousClose) prev?.parts else prior?.parts
    val diff=if(base!=null && r.score!=null) r.score-base else null
    val state=when {
        d.closed -> "已收盘"
        d.meals.isEmpty() -> "待开盘"
        r.score==null -> "记录不全"
        else -> "盘中估算"
    }
    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(screen) { listState.scrollToItem(0) }
    androidx.activity.compose.BackHandler(screen!=0 || metric!=-1) {
        if(screen!=0) screen=0 else metric=-1
    }
    Column(Modifier.fillMaxSize()) {
        TerminalHeader(vm,metric,screen,previousClose,{metric=it;screen=0},{screen=it},profile)
        if(screen!=0) {
            Boards(vm,screen,ref,previousClose,{compareClose=!compareClose},edit) { metric=it;screen=0 }
            return@Column
        }
        LazyColumn(state=listState,modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=10.dp)) {
        item {
            Tape(shown,prev,isStatus,if(held!=null) 0.0 else diff,held?:base,d) { info=true }
            Row(Modifier.fillMaxWidth().height(32.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("$state  ·  ",fontSize=12.sp,color=muted)
                if(held!=null) Note("沿用前值") else if(isStatus) Note("较上次结算")
                else CompareLabel(d.closed,previousClose){compareClose=!compareClose}
                Text("  ⓘ ",color=muted,fontSize=14.sp,modifier=Modifier.clickable {info=true})
                Spacer(Modifier.weight(1f))
                DateSwitch(vm)
            }
            Line()
            if(series.none { it.meals.isNotEmpty() }) {
                Column(Modifier.fillMaxWidth().padding(vertical=28.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.logo),null,Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)))
                    Text("从第一餐开始看盘",fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp))
                    Note("记下食物和份量，即可查看餐后指数与走势。",Modifier.padding(vertical=12.dp))
                    Button(onClick={edit(null)},shape=RoundedCornerShape(9.dp)) { Text("＋ 记录第一餐") }
                }
            } else MarketChart(series,d,metric,vm.averageView,vm::chooseAverage){vm.selected=it}
            if(isStatus) {
                val settled=opening*POINTS_PER_UNIT
                Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Note(if(vm.demo) "模拟历史" else "个人记录")
                    Spacer(Modifier.weight(1f))
                    Note("起点 3000  ·  已结算 ")
                    val gain=(if(d.closed) (r.score?:opening)*POINTS_PER_UNIT else settled)-BASE_POINTS
                    Text((if(gain>0) "+" else "")+gain.fmt(2)+" 点",color=tint(gain),fontSize=13.sp)
                    Text("   规则 ›",color=accent,fontSize=13.sp,modifier=Modifier.clickable {info=true})
                }
            } else if(metric==-1) {
                Row(Modifier.fillMaxWidth().clickable {metric=STATUS}.padding(vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text("个人状态",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    val movement=statusReport.score?.minus(opening)
                    val priceColor=tint(movement?.times(POINTS_PER_UNIT))
                    Text("  "+(statusReport.score?:opening).price(),color=priceColor,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
                    if(movement!=null) Text("   "+movement.pointDelta(),color=priceColor,fontSize=13.sp)
                    Spacer(Modifier.weight(1f))
                    Note(if(d.closed) "已结算  ›" else "预估走势  ›")
                }
            }
            Line()
            val impact=ref?.mapIndexedNotNull { i,v-> if(v!=null && r.parts[i]!=null) i to ((r.parts[i]!!-v)*indexWeights(metric)[i]) else null }
                ?.maxByOrNull { abs(it.second) }
            val hint=when {
                isStatus && r.score==null -> "未结算，保留上次点位。漏记不会扣分。"
                isStatus -> {
                    val driver=daily.driver()
                    val index=metrics.indexOf(driver)
                    val why=if(index<0) "均衡分 "+daily.score.fmt() else {
                        val high=d.plan.high[index]*r.fraction
                        val low=d.plan.low[index]*r.fraction
                        val amount=daily.totals[index]!!
                        val gap=if(amount>high) amount-high else low-amount
                        driver+(if(amount>high) "超出" else "低于")+(if(!d.closed) "阶段" else "")+"目标 "+gap.fmt()+" "+unitOf(index)
                    }
                    why+"，"+(if(d.closed) "结算 " else "预计 ")+diff.pointDelta()+" 点"
                }
                d.meals.isEmpty() -> "这一天尚未记录，可从下方补记。"
                r.totals.any { it==null } -> "尚缺营养值，补全后即可计算指数。"
                r.fraction==0.0 -> "记下一顿有计划占比的正餐后开始计分。"
                metric in 0..3 -> "摄入 ${r.totals[metric].fmt()} ${unitOf(metric)} · 目标 ${(d.plan.low[metric]*r.fraction).fmt()}–${(d.plan.high[metric]*r.fraction).fmt()}"
                impact==null -> "已核对全天计划的 ${(r.fraction*100).roundToInt()}% · 等待可比记录"
                abs(impact.second)<0.05 -> "各项与目标的接近程度基本持平"
                else -> "${metrics[impact.first]}匹配度${if(impact.second>0) "上升" else "下降"}，影响指数 ${impact.second.pointDelta()} 点"
            }
            Row(Modifier.fillMaxWidth().padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("解读",color=accent,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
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
    if(info) AlertDialog(onDismissRequest={info=false},title={Text(if(isStatus) "个人状态怎么涨" else "指数怎么读")},text={
        Text(if(isStatus) "从 3000 点起步，按当天饮食与个人计划的匹配分累计，长期达标可以持续上涨，没有上限。\n\n均衡分以 80 为基准，每高或低 1 分对应 2 点。热量偏离目标区间超过 5%，或任一分项不足 65 分，当天转为下跌。吃多和吃少都会影响点位。\n\n取以下三项中最低的变化量，单日最多涨 40 点、跌 30 点，保底 1000 点。\n①（均衡分 − 80）× 2\n②（热量分 − 95）× 8，负值改乘 2\n③（最低分项 − 65）× 1.2\n\n盘中仅预估，确认收盘才计入累计。未记、未补全或未收盘的日期不加不减。修改历史会重算后续点位。\n\n演示盘使用模拟记录。该指数只反映饮食计划的执行情况，不能衡量身体健康或体脂变化。" else "点位 = 计划匹配分 × 40，满分为 4000 点。红绿 K 线比较开盘和收盘，顶部涨跌按标注的基准计算。除个人状态外，各指数按当天计划计算。按热量、蛋白质、碳水、脂肪的顺序，各项权重为\n\n综合    25%  /  25%  /  25%  /  25%\n减脂    50%  /  25%  /  10%  /  15%\n增肌    25%  /  45%  /  20%  /  10%\n\n目标区间内得满分，偏低或偏高按偏离边界的比例扣分。盘中按已核对餐次的计划占比评分，收盘按全天目标结算。影线显示餐后分波动。MA7 和 MA30 分别取最近 7 天和 30 天内有效收盘的平均值。没有新收盘时均线持平。\n\n权重为产品演示规则。涨跌表示饮食匹配度变化，不能推断实际增肌量或减脂量。",fontSize=14.sp,modifier=Modifier.verticalScroll(rememberScrollState()))
    },confirmButton={TextButton(onClick={info=false}) {Text("知道了")}})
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


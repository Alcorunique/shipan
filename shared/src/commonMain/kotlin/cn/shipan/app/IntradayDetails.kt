package cn.shipan.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.abs

private fun Long.points()=(if(this>0) "+" else "")+(this/100.0).fmt(2)
private fun IntradayMove.reason():String {
    val driver=largest
    return when {
        quote.sample -> "模拟点位"
        quote.activity -> "额外运动"
        driver==null -> "点位持平"
        driver.nutrient==null -> driver.label
        else -> driver.label+if(driver.cents>0) "拉升" else "拖累"
    }
}

@Composable internal fun IntradayList(day:Day,moves:List<IntradayMove>,selected:Int,held:Boolean,open:(Int)->Unit) {
    if(moves.isEmpty()) {
        Note(if(day.meals.isEmpty()) "记录第一餐后可查看分时明细。" else "请补齐营养数据。有计划占比的餐次可生成分时点位。",Modifier.padding(vertical=10.dp))
        return
    }
    val last=moves.last().quote
    val net=last.close!!.priceCents()-last.base!!.priceCents()
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(if(last.sample) "模拟分时" else "涨跌归因",fontSize=16.sp,fontWeight=FontWeight.Bold,color=ink,modifier=Modifier.weight(1f))
        Note(if(held) "未结算预览  " else if(day.closed || last.sample) "全天净变化  " else "盘中净变化  ")
        Text(net.points()+" 点",fontFamily=mono,color=tint(net.toDouble()),fontSize=16.sp,fontWeight=FontWeight.Bold)
    }
    if(held) Note("仅显示有效餐次的试算，日 K 沿用前收。")
    else if(last.sample) Note("初始行情由模拟点位生成，无餐食归因。")
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=5.dp)) {
        listOf("节点","主要因素","本次变化","较前收").forEachIndexed {i,title->
            Text(title,fontSize=12.sp,color=muted,modifier=Modifier.weight(listOf(.74f,1.24f,1f,1f)[i]),
                textAlign=if(i>=2) TextAlign.End else TextAlign.Start)
        }
        Spacer(Modifier.width(15.dp))
    }
    Line()
    moves.forEachIndexed { i,m->
        Row(Modifier.fillMaxWidth().background(if(i==selected) panel else surfaceBg)
            .clickable {open(i)}.heightIn(min=43.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(m.label,color=ink,fontSize=14.sp,modifier=Modifier.weight(.74f))
            Text(m.reason(),color=muted,fontSize=13.sp,modifier=Modifier.weight(1.24f))
            Text(m.cents.points(),color=tint(m.cents.toDouble()),fontSize=14.sp,fontFamily=mono,
                textAlign=TextAlign.End,modifier=Modifier.weight(1f))
            Text(m.quote.percent.pctText(),color=tint(m.quote.percent),fontSize=13.sp,fontFamily=mono,
                textAlign=TextAlign.End,modifier=Modifier.weight(1f))
            Text("›",color=muted,modifier=Modifier.width(15.dp),textAlign=TextAlign.End)
        }
        Line()
    }
    val absent=day.meals.filter { meal-> moves.none {it.quote.slot==meal.slot} }
    if(!last.sample && absent.isNotEmpty()) Note(absent.joinToString("  ·  ") {
        slots[it.slot]+if(day.plan.ratios[it.slot]==0) "仅计入全天" else "营养待补"
    },Modifier.padding(top=6.dp))
    Spacer(Modifier.height(8.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MoveSheet(day:Day,metric:Int,moves:List<IntradayMove>,selected:Int,held:Boolean,
                                   pick:(Int)->Unit,close:()->Unit) {
    val m=moves.getOrNull(selected)?:return
    val q=m.quote
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=surfaceBg,contentColor=ink,dragHandle=null) {
        Column(Modifier.fillMaxWidth().padding(horizontal=17.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth().padding(top=6.dp)) {
                Text(if(q.sample) "分时详情" else "涨跌归因",fontSize=19.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                TextButton(onClick=close){Text("关闭")}
            }
            Note("${day.date}  ·  ${indexTitle(metric)}"+if(held) "  ·  未结算预览" else if(q.sample) "  ·  模拟行情" else "")
            Spacer(Modifier.height(10.dp))
            Tabs(moves.map {it.label},selected,pick)
            key(selected) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Note("比${m.previousLabel}变化 · 点")
                            Text(m.cents.points(),color=tint(m.cents.toDouble()),fontFamily=mono,
                                fontSize=25.sp,fontWeight=FontWeight.Bold)
                        }
                        Column(horizontalAlignment=Alignment.End) {
                            Text(m.before.price()+" → "+q.close.price(),fontFamily=mono,fontSize=14.sp)
                            Text("较前收  "+q.percent.pctText(),color=tint(q.percent),fontSize=14.sp)
                        }
                    }
                    Line()
                    when {
                        q.sample -> Note("这段历史仅用于展示模拟走势。点位与示例餐食独立生成，无法拆分营养贡献。",Modifier.padding(vertical=16.dp))
                        q.activity -> {
                            Head("运动明细")
                            day.workouts.forEach { w->
                                Row(Modifier.fillMaxWidth().padding(vertical=5.dp)) {
                                    Text(exerciseNames[w.kind]+"  "+(if(w.minutes>0) "${w.minutes} 分钟" else "未填时长"),modifier=Modifier.weight(1f),fontSize=14.sp)
                                    Text(if(w.extra) "额外" else "日常",color=muted,fontSize=13.sp)
                                    Text("   ${w.kcal} kcal",fontFamily=mono,fontSize=13.sp)
                                }
                            }
                            Note("运动汇总在各餐之后展示。仅计算填写时长的额外运动，不改变餐次得分。",Modifier.padding(top=8.dp))
                        }
                        else -> NutritionDetails(day,m,metric,selected==0)
                    }
                }
            }
        }
    }
}

@Composable private fun NutritionDetails(day:Day,m:IntradayMove,metric:Int,first:Boolean) {
    val slot=m.quote.slot
    val meal=day.meals.firstOrNull {it.slot==slot}
    val source=when {
        meal==null -> "全天合计 · 含已记加餐"
        meal.skipped -> "本餐标为跳过，按零摄入计算"
        else -> meal.foods.joinToString("、"){it.name+if(it.grams>0) " ${it.grams.fmt(0)}g" else ""}
    }
    Text(source,fontSize=14.sp,lineHeight=20.sp,modifier=Modifier.padding(top=12.dp))
    val match=weightedMatch(m.parts,metric)
    Head("分项贡献")
    val weights=indexWeights(metric)
    val items=m.impacts.filter {it.nutrient==null || weights[it.nutrient]>0}
    val scale=items.maxOf { abs(it.cents) }.coerceAtLeast(1L)
    items.forEach { impact->
        val i=impact.nutrient
        val tone=tint(impact.cents.toDouble())
        Row(Modifier.fillMaxWidth().padding(top=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(impact.label,fontWeight=FontWeight.Medium,fontSize=14.sp,modifier=Modifier.widthIn(min=54.dp))
            Box(Modifier.weight(1f).height(15.dp).padding(horizontal=8.dp),contentAlignment=Alignment.Center) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(muted))
                Row(Modifier.fillMaxWidth()) {
                    for(sign in listOf(-1,1)) Box(Modifier.weight(1f),contentAlignment=if(sign<0) Alignment.CenterEnd else Alignment.CenterStart) {
                        if(impact.cents*sign>0) Box(Modifier.fillMaxWidth(abs(impact.cents).toFloat()/scale)
                            .height(7.dp).background(tone,RoundedCornerShape(1.dp)))
                    }
                }
            }
            Text(impact.cents.points(),color=tone,fontSize=15.sp,fontFamily=mono,modifier=Modifier.widthIn(min=76.dp),textAlign=TextAlign.End)
        }
        if(i!=null) {
            val low=day.plan.low[i]*m.fraction
            val high=day.plan.high[i]*m.fraction
            val value=m.intake[i]
            val gap=when {value>high -> "超出 "+(value-high).fmt()+" "+unitOf(i);value<low -> "低于下限 "+(low-value).fmt()+" "+unitOf(i);else -> "在范围内"}
            val change=if(first) m.parts[i].fmt() else m.priorParts[i].fmt()+" → "+m.parts[i].fmt()
            Note("摄入 ${value.fmt()} ${unitOf(i)}  ·  目标 ${low.fmt()}–${high.fmt()}")
            Note("${gap}  ·  匹配 $change 分",Modifier.padding(bottom=7.dp))
        }
    }
    Line()
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
        Text("匹配 ${match.fmt()} 分",fontSize=14.sp,modifier=Modifier.weight(1f))
        Text("合计  ${m.cents.points()} 点",fontWeight=FontWeight.Bold,color=tint(m.cents.toDouble()),fontSize=14.sp)
    }
    val explain=when {
        slot==null -> "按全天总量重算，已计运动不重复累加。"
        first -> "首餐以各项 82 分的持平点为比较基准。"
        else -> "与上一有效餐次的匹配分比较，两餐各自按计划占比评分。"
    }
    Note(explain+"各项会相互影响，按四项的 24 种替换顺序取平均分摊点数。")
}

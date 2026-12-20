package cn.shipan.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun WorkoutSection(vm:MarketModel,day:Day) {
    var editing by rememberSaveable(day.date,vm.book) {mutableIntStateOf(-2)}
    Head("运动记录","＋ 记运动") {editing=-1}
    if(day.workouts.isEmpty()) Note("额外运动每 10 分钟加 0.10 个百分点，全天最多加 0.60。")
    else {
        day.workouts.forEachIndexed { index,w ->
            Row(Modifier.fillMaxWidth().clickable {editing=index}.padding(vertical=9.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(exerciseNames[w.kind],fontWeight=FontWeight.Medium,fontSize=14.sp)
                Note(if(w.minutes>0) "   ${w.minutes} 分钟" else "")
                Note(if(w.extra) "   额外" else "   日常",Modifier.weight(1f))
                Text("${w.kcal} kcal  ›",fontFamily=mono,fontSize=14.sp)
            }
        }
        Note("额外消耗 ${day.extraKcal} kcal  ·  运动奖励 +${(day.activityBonus*100).fmt(2)} 个百分点")
        if(day.activityBonus>0) Note("计入个人状态、减脂和增肌指数，有餐次评分后生效，涨停封顶。")
    }
    Spacer(Modifier.height(10.dp))
    Line()
    if(editing>=-1) key(editing,day.date) {
        val old=day.workouts.getOrNull(editing)
        var kind by rememberSaveable {mutableIntStateOf(old?.kind?:0)}
        var minutes by rememberSaveable {mutableStateOf(old?.minutes?.toString()?:"30")}
        var kg by rememberSaveable {mutableStateOf(day.weight?.toString()?:if(vm.demo) "64" else vm.body().weight)}
        var manual by rememberSaveable {mutableStateOf(old?.kcal?.toString().orEmpty())}
        var extra by rememberSaveable {mutableStateOf(old?.extra?:true)}
        var recalculate by rememberSaveable {mutableStateOf(false)}
        var remove by rememberSaveable {mutableStateOf(false)}
        val n=if(kind==3 && minutes.isEmpty()) 0 else minutes.toIntOrNull()?:-1
        val kcal=when {
            kind==3 -> manual.toIntOrNull()
            old!=null && !recalculate -> old.kcal
            else -> exerciseEstimate(kind,n,kg.toDoubleOrNull())
        }
        val records=day.workouts.toMutableList()
        val valid=remove || (n in 0..1440 && (kind==3 || n>0) && kcal!=null && kcal in 1..20000)
        if(remove && old!=null) records.removeAt(editing)
        else if(valid && kcal!=null) {
            val w=Workout(kind,n,kcal,extra)
            if(old==null) records.add(w) else records[editing]=w
        }
        val ok=valid && records.size<=100 && records.sumOf {it.kcal}<=20000 && records.sumOf {it.minutes}<=1440
        val updated=day.copy(workouts=records.toList(),seeded=false)
        val projection=remember(day,updated,vm.market) { vm.market.forecast(day,updated) }
        AlertDialog(onDismissRequest={editing=-2},title={Text(if(remove) "删除这条运动？" else if(old==null) "记运动" else "修改运动")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Note(day.date.toString()+"  ·  "+if(vm.demo) "模拟盘" else "个人盘")
                if(!remove) {
                    Tabs(exerciseNames,kind){kind=it;recalculate=true}
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedTextField(minutes,{v->if(v.length<=4 && v.all {it.isDigit()}) {minutes=v;recalculate=true}},
                            label={Text("时长 min",fontSize=12.sp)},singleLine=true,modifier=Modifier.weight(1f),
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                        if(kind==3) OutlinedTextField(manual,{v->if(v.length<=5 && v.all {it.isDigit()})manual=v},
                            label={Text("净消耗 kcal",fontSize=12.sp)},singleLine=true,modifier=Modifier.weight(1f),
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                        else OutlinedTextField(kg,{v->if(v.length<=6){kg=v;recalculate=true}},
                            label={Text("体重 kg",fontSize=12.sp)},singleLine=true,modifier=Modifier.weight(1f),
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                    }
                    if(kind!=3) Note(if(kcal==null) "请填写体重和运动时长，也可手填净消耗。" else
                        "净消耗约 $kcal kcal，按成人活动强度估算。")
                    Tabs(listOf("额外运动","已算入日常"),if(extra) 0 else 1){extra=it==0}
                    Note("额外运动按分钟加分，最多计 60 分钟。已算入日常或未填时长的运动只记录。")
                }
                if(ok) {
                    Line()
                    Text("全天运动奖励  +${(updated.activityBonus*100).fmt(2)} 个百分点",fontWeight=FontWeight.Bold,fontSize=15.sp)
                    Note("餐次评分与热量目标不变，全天涨幅上限 10%。")
                    Text("个人状态  "+projection.delta.pointDelta()+" 点",color=tint(projection.delta),fontSize=14.sp)
                    Text("较前收  "+projection.percent.pctText(),color=tint(projection.percent),fontSize=14.sp)
                    if(projection.final!=null) Text("预计收盘  "+projection.closingPercent.pctText(),color=tint(projection.closingPercent),fontSize=14.sp)
                    else Note(if(day.date<vm.today) "往日未收盘沿用前收。" else "有餐次评分后加分，收盘只计一次。")
                } else Note("请检查时长和消耗，全天累计时长不得超过 1440 分钟。")
                if(old!=null && !remove) TextButton(onClick={remove=true}) {Text("删除这条记录")}
            }
        },confirmButton={TextButton(enabled=ok && !vm.busy,onClick={
            vm.save(updated){editing=-2;vm.toast("运动记录已更新")}
        }){Text(if(remove) "确认删除" else "保存")}},
            dismissButton={TextButton(onClick={editing=-2}){Text("取消")}})
    }
}

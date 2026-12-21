package cn.shipan.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

private val bodySaver=listSaver<Body,String>(
    save={listOf(it.age,it.height,it.weight,it.sex.toString(),it.activity.toString())},
    restore={Body(it[0],it[1],it[2],it[3].toInt(),it[4].toInt())}
)

@Composable internal fun FirstPlan(vm:MarketModel,onStart:()->Unit) {
    val old=vm.day(vm.today)
    val existing=old.meals.isNotEmpty()
    val from=if(existing) vm.today.plusDays(1) else vm.today
    val plan=vm.planFor(from)
    var b by rememberSaveable(stateSaver=bodySaver){mutableStateOf(vm.body())}
    var target by rememberSaveable {mutableStateOf(vm.targetWeight)}
    var mode by rememberSaveable {mutableStateOf(plan.mode)}
    var manual by remember {mutableStateOf(false)}
    val modes=listOf("减脂","维持","增肌")
    val ready=b.complete() && validGoal(target)
    val estimate=b.suggest(mode,plan.ratios)
    fun begin(p:Plan) {
        if(!vm.busy && ready) {
            manual=false
            onStart()
            vm.begin(b,target,p,from)
        }
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=16.dp)) {
        Text("食盘   /   个人盘",fontWeight=FontWeight.SemiBold,color=accent,fontSize=14.sp)
        Text("设置你的评分标准",fontWeight=FontWeight.Bold,fontSize=26.sp,modifier=Modifier.padding(top=14.dp,bottom=6.dp))
        Note("先根据身体资料确定每日范围，再按你的计划给每一餐打分。资料保存在本机。")
        Spacer(Modifier.height(14.dp))
        Line()
        Head("基础信息")
        BodyFields(b){b=it}
        Head("当前目标")
        Tabs(modes,modes.indexOf(mode)){mode=modes[it]}
        OutlinedTextField(target,{target=it.take(6)},label={Text("目标体重 kg（选填）")},singleLine=true,
            isError=!validGoal(target),modifier=Modifier.fillMaxWidth().padding(top=8.dp),
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        Spacer(Modifier.height(12.dp))
        Line()
        if(ready && estimate!=null) {
            Head("每日评分范围")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                for(col in 0..1) Column(Modifier.weight(1f)) {
                    for(i in listOf(col,col+2)) {
                        Note(metrics[i]+"  /  "+unitOf(i))
                        Text(estimate.low[i].fmt(0)+" – "+estimate.high[i].fmt(0),fontSize=18.sp,
                            fontFamily=mono,modifier=Modifier.padding(bottom=6.dp))
                    }
                }
            }
            Note("早、午、晚和加餐比例依次为 "+plan.ratios.joinToString(" / "){"$it%"}+"。可在「我的」调整。")
        } else Note(when {
            !validGoal(target) -> "请核对目标体重，或留空。"
            !ready -> "请补全年龄、身高、体重、性别和日常活动量。"
            b.maintenance()==null -> "当前资料不适用成人自动估算，请核对资料或按专业计划自定范围。"
            else -> "当前资料不适合自动生成减脂计划，请选择维持或按专业计划自定范围。"
        },Modifier.padding(vertical=12.dp))
        Note("自动估算适用于 19–100 岁的一般成人。孕期、哺乳期或有特殊营养需求时请使用专业计划。",Modifier.padding(top=8.dp))
        if(existing) Note("已有餐次保留原评分计划，新目标从明天开始。")
        Button(onClick={estimate?.let(::begin)},enabled=ready && estimate!=null && !vm.busy,
            modifier=Modifier.fillMaxWidth().padding(top=14.dp).heightIn(min=48.dp)) {
            Text("确认计划，进入个人盘",fontWeight=FontWeight.Bold)
        }
        TextButton(onClick={manual=true},enabled=ready && !vm.busy,modifier=Modifier.fillMaxWidth()) {
            Text(if(vm.plans.isEmpty()) "已有专业计划，手动填写" else "查看或沿用原计划")
        }
    }
    if(manual) PlanDialog(vm,if(vm.plans.isEmpty()) estimate ?: plan.copy(mode=mode) else plan,
        !existing,{manual=false},{p,_->begin(p)},profile=b,manual=true)
}

@Composable internal fun BodyReview(vm:MarketModel,settings:()->Unit) {
    val stats=vm.body().stats(vm.startWeight,vm.targetWeight)
    if(stats==null) {
        Head("体重目标")
        Note("当前资料不适用一般成人 BMI 参考，暂不生成身体解读。",Modifier.padding(bottom=12.dp))
        return
    }
    val recent=remember(vm.days,vm.today,vm.demo){recentMatches(vm.days,vm.today,vm.demo)}
    key(stats,recent,vm.connected) {
        var show by remember {mutableStateOf(false)}
        var include by remember {mutableStateOf(false)}
        var answer by remember {mutableStateOf("")}
        var loading by remember {mutableStateOf(false)}
        val scope=rememberCoroutineScope()
        val summary=stats.summary()+if(include && recent!=null) "\n$recent" else ""
        Head("体重目标",if(loading) "" else "DeepSeek 解读 ›"){show=true}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Column {
                Note("BMI")
                Text(stats.bmi.fmt(2),fontFamily=mono,fontSize=22.sp,fontWeight=FontWeight.Bold)
            }
            Column {
                Note("成人参考体重 · 约 kg")
                Text("${stats.low.fmt()} 至 <${stats.high.fmt()}",fontFamily=mono,fontSize=19.sp)
            }
        }
        Text(stats.band+"  ·  "+stats.goalText,fontSize=14.sp,lineHeight=21.sp,modifier=Modifier.padding(vertical=6.dp))
        stats.progress?.let { progress->
            LinearProgressIndicator(progress={progress.toFloat()},modifier=Modifier.fillMaxWidth())
            Note("起始 ${stats.start.fmt()} kg   →   当前 ${stats.kg.fmt()} kg   →   目标 ${stats.target.fmt()} kg",Modifier.padding(top=5.dp))
        }
        Note("中国一般成人参考 18.5 ≤ BMI < 24。BMI 无法区分肌肉与脂肪，孕期等特殊情况不适用。")
        if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(answer.isNotBlank()) {
            Text("DeepSeek 解读 · 仅供参考",fontWeight=FontWeight.SemiBold,fontSize=14.sp,modifier=Modifier.padding(top=10.dp))
            Text(answer,fontSize=14.sp,lineHeight=22.sp)
        }
        Spacer(Modifier.height(12.dp))
        if(show) AlertDialog(onDismissRequest={show=false},title={Text("身体指标解读")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Note("确认后，以下摘要将发给 DeepSeek（api.deepseek.com），可能产生费用。不会发送昵称、照片或餐食明细。")
                if(recent!=null) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(include,{include=it})
                    Text("附上近 7 天饮食匹配均分",fontSize=14.sp)
                }
                Text(summary,fontSize=14.sp,lineHeight=22.sp)
                Note(if(vm.connected) "解读不会改动评分或个人计划。" else "需先配置 API Key，当前没有发送数据。")
            }
        },confirmButton={TextButton(enabled=!loading,onClick={
            show=false
            if(!vm.connected) settings()
            else {
                loading=true
                answer=""
                scope.launch {
                    try {answer=withContext(Dispatchers.Default){vm.ai.bodyReview(summary)}}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){vm.toast(aiError(e))}
                    finally {loading=false}
                }
            }
        }){Text(if(vm.connected) "确认发送" else "配置 API Key")}},
            dismissButton={TextButton(onClick={show=false}){Text("取消")}})
    }
}

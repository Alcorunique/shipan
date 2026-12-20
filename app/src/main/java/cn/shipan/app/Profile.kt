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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import android.net.Uri
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.*

@Composable fun Profile(vm:MarketModel,go:()->Unit) {
    var dialog by remember { mutableStateOf("") }
    var uri by remember { mutableStateOf<Uri?>(null) }
    val out=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::export) }
    val input=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if(it!=null){uri=it;dialog="恢复备份"} }
    val today=vm.day(vm.today)
    val tomorrow=vm.today.plusDays(1)
    val next=vm.planFor(tomorrow)
    var url by remember(vm.endpoint) { mutableStateOf(vm.endpoint) }
    val valid=url.isBlank() || runCatching { ServerRecognizer(url) }.isSuccess
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)) {
        PageTitle("我的","食盘  ${BuildConfig.VERSION_NAME}")
        Head(vm.nickname.ifBlank {"个人资料"},"编辑资料 ›"){dialog="资料"}
        val identity=listOf(vm.age to " 岁",vm.height to " cm",vm.body().weight to " kg",vm.targetWeight to " kg 目标").filter {it.first.isNotBlank()}
        Note(identity.joinToString("   "){it.first+it.second}.ifBlank {"填写身高和当前体重，可估算个人饮食目标。"})
        Spacer(Modifier.height(12.dp))
        Line()
        if(!vm.demo) {
            BodyReview(vm) {dialog="DeepSeek"}
            Line()
        }
        Head("饮食目标","按身高体重设置 ›"){dialog="计划"}
        Note("今日 "+today.plan.mode+"  "+today.plan.low[0].fmt(0)+"–"+today.plan.high[0].fmt(0)+" kcal   ·   "+if(vm.demo) "模拟盘" else "个人盘")
        Spacer(Modifier.height(10.dp))
        Line()
        Head("当前账本",if(vm.demo) "重置模拟盘" else ""){dialog="重置模拟盘"}
        Tabs(listOf("个人盘","模拟盘"),vm.book){if(it!=vm.book && !vm.busy){vm.load(it==1);go()}}
        Note(if(vm.demo) "含一年模拟记录。重置仅替换模拟盘数据。" else "个人盘只统计自己的记录。启动行情与真实餐食分开。",Modifier.padding(vertical=8.dp))
        Line()
        Head("DeepSeek",if(vm.connected) "已配置 · 管理 ›" else "配置 API Key ›"){dialog="DeepSeek"}
        Note(if(vm.demo) "切换到个人盘，可查看体重目标和 DeepSeek 解读。" else "支持身体指标解读、餐食识别和饮食复盘，发送前可核对数据。")
        Spacer(Modifier.height(12.dp))
        Line()
        Head("看盘偏好")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("浅色模式",fontSize=14.sp,modifier=Modifier.weight(1f))
            Switch(vm.light,{vm.light=it;vm.settings()})
            Spacer(Modifier.width(24.dp))
            Text("MACD",fontSize=14.sp,modifier=Modifier.padding(end=10.dp))
            Switch(vm.showMacd,{vm.showMacd=it;vm.settings()})
        }
        Note("默认指数",Modifier.padding(vertical=6.dp))
        Tabs(listOf("状态","减脂","增肌"),headline.indexOf(vm.defaultIndex)){
            vm.defaultIndex=headline[it];vm.marketIndex=vm.defaultIndex;vm.settings()
        }
        Note("默认周期",Modifier.padding(vertical=6.dp))
        Tabs(periods,vm.defaultPeriod){vm.defaultPeriod=it;vm.settings()}
        Note("主图样式",Modifier.padding(vertical=6.dp))
        Tabs(listOf("K 线叠加均线","仅看均线"),if(vm.averageView) 1 else 0){vm.chooseAverage(it==1)}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            lengths.forEachIndexed {i,n->
                val active=vm.maMask and (1 shl i)!=0
                Text("MA$n",fontSize=14.sp,color=if(active) accent else muted,
                    modifier=Modifier.clickable {
                        val mask=vm.maMask xor (1 shl i)
                        if(mask!=0){vm.maMask=mask;vm.settings()} else vm.toast("至少保留一条均线")
                    }.padding(vertical=12.dp))
            }
        }
        Line()
        Head("基础计划  ·  ${today.plan.mode}","设置目标 ›"){dialog="计划"}
        metrics.indices.forEach { i->
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                Text(metrics[i],fontSize=14.sp,modifier=Modifier.weight(1f))
                Text("${today.plan.low[i].fmt(0)} – ${today.plan.high[i].fmt(0)} ${unitOf(i)}",fontFamily=mono,fontSize=14.sp)
            }
        }
        Note(slots.indices.joinToString("   "){"${slots[it]} ${today.plan.ratios[it]}%"},Modifier.padding(vertical=8.dp))
        if(next!=today.plan) Text("明日启用新计划 · ${next.mode}",color=accent,fontSize=13.sp)
        Note("计划按日期保存，资料变化后可重新估算。",Modifier.padding(bottom=12.dp))
        Line()
        Head("备用识别接口")
        Note("可选。未配置 DeepSeek 时，使用独立 HTTPS 服务识别餐食，不传递 DeepSeek 密钥。")
        OutlinedTextField(url,{url=it},label={Text("HTTPS 接口地址")},isError=!valid,singleLine=true,modifier=Modifier.fillMaxWidth())
        Row(verticalAlignment=Alignment.CenterVertically) {
            Note(when { !valid->"请检查 HTTPS 地址";vm.endpoint.isBlank()->"当前为本地模式";else->"已配置 · 上传前需确认"},Modifier.weight(1f))
            TextButton(enabled=valid && url!=vm.endpoint,onClick={vm.endpoint=url.trim();vm.settings();vm.toast("已保存识别设置")}) { Text("保存地址") }
        }
        Line()
        Head("账本备份")
        Note("仅备份当前账本的计划、体重、运动和餐食记录。文件为明文，请妥善保管。")
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            TextButton(onClick={out.launch("shipan-${if(vm.demo) "demo" else "personal"}-${vm.today}.json")}) {Text("导出 JSON")}
            TextButton(onClick={input.launch(arrayOf("application/json","text/plain","application/octet-stream"))}) {Text("导入备份")}
        }
        Spacer(Modifier.height(24.dp))
    }
    if(dialog=="资料") IdentityDialog(vm,{dialog=""}) {dialog=if(it && !vm.demo) "重算" else ""}
    else if(dialog=="DeepSeek") KeyDialog(vm){dialog=""}
    else if(dialog=="计划" || dialog=="重算") PlanDialog(vm,next,today.meals.isEmpty(),{dialog=""}, { plan,now ->
        vm.setPlan(plan,if(now) vm.today else tomorrow){dialog="";vm.toast(if(now) "今日生效" else "明日生效")}
    },recalculate=dialog=="重算") else if(dialog.isNotEmpty()) AlertDialog(onDismissRequest={dialog=""},title={Text(dialog)},text={
        Text(if(dialog=="重置模拟盘") "模拟记录将恢复为初始示例。个人盘保持不变。" else
            "将用所选备份替换当前${if(vm.demo) "模拟" else "个人"}盘的全部记录与计划。请先确认已备份。")
    },confirmButton={TextButton(onClick={
        if(dialog=="重置模拟盘") vm.load(true,true) else uri?.let(vm::restore)
        dialog=""
    }){Text("确认替换")}},dismissButton={TextButton(onClick={dialog=""}){Text("取消")}})
}

@Composable fun PlanDialog(vm:MarketModel,initial:Plan,allowToday:Boolean,dismiss:()->Unit,save:(Plan,Boolean)->Unit,profile:Body=vm.body(),manual:Boolean=false,recalculate:Boolean=false) {
    val modes=listOf("减脂","维持","增肌")
    var body by remember { mutableStateOf(profile) }
    var auto by remember { mutableStateOf(!manual && (recalculate || initial==Plan() || initial==body.suggest(initial.mode,initial.ratios))) }
    var mode by remember { mutableStateOf(initial.mode) }
    fun fields(p:Plan)=(p.low+p.high).map { it.toString().removeSuffix(".0") }+p.ratios.map { it.toString() }
    var fields by remember {
        val values=fields(initial)
        mutableStateOf(if(manual && vm.plans.isEmpty() && profile.suggest(initial.mode,initial.ratios)==null)
            List(8){""}+values.drop(8) else values)
    }
    var now by remember { mutableStateOf(manual || (recalculate && allowToday)) }
    val ratios=fields.drop(8).map { it.toIntOrNull()?:-1 }
    val suggested=body.suggest(mode,ratios)
    val visible=if(auto && suggested!=null) fields(suggested) else fields
    val nums=visible.take(8).map { it.toDoubleOrNull()?:0.0 }
    val valid=(!auto || suggested!=null) && (0..3).all { nums[it] in 0.1..nums[it+4] && nums[it+4]<=100000 && ratios[it] in 0..100 } && ratios.sum()==100
    @Composable fun field(i:Int,modifier:Modifier,label:String) {
        OutlinedTextField(visible[i],{ v-> if(v.length<=8 && v.all { it.isDigit() || it=='.' })
            fields=fields.toMutableList().apply { set(i,v) } },readOnly=auto && i<8,singleLine=true,label={Text(label,fontSize=11.sp)},
            keyboardOptions=KeyboardOptions(keyboardType=if(i>=8) KeyboardType.Number else KeyboardType.Decimal),modifier=modifier)
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(if(manual) "确认自定目标" else "个人目标")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Tabs(modes,modes.indexOf(mode)) { mode=modes[it] }
            Spacer(Modifier.height(8.dp))
            if(!manual) Tabs(listOf("按身体资料估算","手动设置"),if(auto) 0 else 1) {
                if(it==1 && auto && suggested!=null) fields=visible
                auto=it==0
            }
            if(auto) {
                BodyFields(body){body=it}
                val base=body.maintenance()
                if(base!=null) Text("维持估算  "+base.fmt(0)+" kcal / 天",fontSize=14.sp,
                    fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
                Note(when {
                    base==null -> "填写年龄、身高、当前体重并选择性别和活动量。估算适用于 19–100 岁、120–230 cm、30–250 kg 的一般成人。"
                    suggested==null -> "当前资料不适合自动生成减脂目标，可选维持或使用专业指导下的计划。"
                    else -> "按成人 EER 估算。"+when(mode) {"减脂"->"预设下调 10%。";"增肌"->"预设上调 5%。";else->"采用维持量。"}+"切换手动可微调。"
                },Modifier.padding(top=6.dp))
                Note("孕期、哺乳期或有特殊营养需求，请使用专业计划。")
            } else Note("填写或调整目标区间。切换模式保留手填值。",Modifier.padding(top=8.dp))
            if(!auto || suggested!=null) {
            metrics.indices.forEach { i->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(metrics[i],fontSize=13.sp,modifier=Modifier.width(44.dp))
                    field(i,Modifier.weight(1f),"下限 "+unitOf(i))
                    field(i+4,Modifier.weight(1f),"上限 "+unitOf(i))
                }
            }
            }
            Note("各餐独立打分，占比合计 100%。零占比仅计入全天。",Modifier.padding(top=10.dp))
            repeat(2){r->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                repeat(2){c->val i=2*r+c;field(8+i,Modifier.weight(1f),slots[i]+" %")}
            }}
            if(manual) Note("请按已有专业计划填写各项范围。")
            else if(allowToday) Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(now,{now=it});Text("从今天开始",fontSize=13.sp)
            } else Note("今天已有记录，新计划从明天开始。")
            if(!valid && (!auto || suggested!=null)) Text("请检查上下限和餐次占比。",fontSize=12.sp,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=valid,onClick={
        if(auto && !vm.demo) vm.updateBody(body)
        save(Plan(mode,nums.take(4),nums.drop(4),ratios),now)
    }){Text(if(manual) "确认并开始" else if(now) "今日生效" else "明日生效")}},dismissButton={TextButton(onClick=dismiss){Text("取消")}})
}

@Composable internal fun BodyFields(b:Body,update:(Body)->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        listOf("年龄 岁","身高 cm","体重 kg").forEachIndexed { i,title ->
            OutlinedTextField(listOf(b.age,b.height,b.weight)[i],{ v ->
                if(v.length<=6 && v.all {it.isDigit() || (i>0 && it=='.')}) update(when(i) {
                    0 -> b.copy(age=v)
                    1 -> b.copy(height=v)
                    else -> b.copy(weight=v)
                })
            },label={Text(title,fontSize=11.sp,maxLines=1)},modifier=Modifier.weight(1f),singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=if(i==0) KeyboardType.Number else KeyboardType.Decimal))
        }
    }
    Note("性别",Modifier.padding(vertical=4.dp))
    Tabs(sexNames,b.sex){update(b.copy(sex=it))}
    Note("日常活动量",Modifier.padding(vertical=4.dp))
    Tabs(activityNames,b.activity){update(b.copy(activity=it))}
}

@Composable private fun IdentityDialog(vm:MarketModel,close:()->Unit,saved:(Boolean)->Unit) {
    var name by remember {mutableStateOf(vm.nickname)}
    var body by remember {mutableStateOf(vm.body())}
    var target by remember {mutableStateOf(vm.targetWeight)}
    val valid=body.complete() && validGoal(target)
    val changed=body!=vm.body()
    AlertDialog(onDismissRequest=close,title={Text("个人资料")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(name,{name=it.take(20)},label={Text("昵称")},singleLine=true)
            BodyFields(body){body=it}
            OutlinedTextField(target,{target=it.take(6)},label={Text("目标体重 kg（选填）")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            Note(if(valid) "修改目标体重后，从当前体重重新计算进度。基础资料保存在本机。" else "请填写完整的年龄、身高、体重、性别和活动量，并核对目标体重。")
            if(changed && !vm.demo) Note("保存后可确认新的评分计划，已记录的餐次保持原计划。")
        }
    },confirmButton={TextButton(enabled=valid,onClick={
        vm.nickname=name.trim();vm.updateBody(body,target);saved(changed)
    }){Text("保存")}},dismissButton={TextButton(onClick=close){Text("取消")}})
}

@Composable private fun KeyDialog(vm:MarketModel,close:()->Unit) {
    var token by remember {mutableStateOf("")}
    var status by remember {mutableStateOf("")}
    var pending by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun submit(test:Boolean,remove:Boolean=false) {
        pending=true
        status=""
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if(test) vm.ai.test() else vm.ai.save(if(remove) "" else token.trim())
                }
                vm.connected=vm.ai.configured()
                token=""
                status=when {test->"连接成功";remove->"已移除密钥";else->"已加密保存，可测试连接"}
            } catch(e:Exception) {
                status=if(test) aiError(e) else "保存失败，请检查密钥格式或系统安全设置。"
            } finally {pending=false}
        }
    }
    AlertDialog(onDismissRequest={if(!pending) close()},title={Text("DeepSeek API")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("api.deepseek.com  ·  deepseek-flash",fontSize=14.sp)
            Note("密钥保存在本机，使用 Android Keystore 加密，不随账本导出。识别和复盘需确认发送，接口可能计费。",Modifier.padding(vertical=10.dp))
            OutlinedTextField(token,{token=it.take(512)},label={Text(if(vm.connected) "更换 Key（已配置）" else "API Key")},
                singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!pending,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
            if(vm.connected) Row {
                TextButton(enabled=!pending && token.isBlank(),onClick={submit(true)}){Text("测试连接")}
                TextButton(enabled=!pending,onClick={submit(false,true)}){Text("移除密钥")}
            }
            if(pending) LinearProgressIndicator(Modifier.fillMaxWidth())
            Note(status)
        }
    },confirmButton={TextButton(enabled=!pending && token.isNotBlank(),onClick={submit(false)}){Text("保存")}},
        dismissButton={TextButton(enabled=!pending,onClick=close){Text("关闭")}})
}

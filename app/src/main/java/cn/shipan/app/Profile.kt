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
        PageTitle("我的","食盘  0.3.1")
        Head(vm.nickname.ifBlank {"个人资料"},"编辑资料 ›"){dialog="资料"}
        val identity=listOf(vm.age to " 岁",vm.height to " cm",vm.targetWeight to " kg 目标").filter {it.first.isNotBlank()}
        Note(identity.joinToString("   "){it.first+it.second}.ifBlank {"设置昵称、年龄、身高和目标体重。仅保存在本机。"})
        Spacer(Modifier.height(12.dp))
        Line()
        Head("当前账本",if(vm.demo) "重置模拟盘" else ""){dialog="重置模拟盘"}
        Tabs(listOf("个人盘","模拟盘"),vm.book){if(it!=vm.book && !vm.busy){vm.load(it==1);go()}}
        Note(if(vm.demo) "含一年模拟记录。重置仅替换模拟盘数据。" else "个人盘只统计自己的记录。启动行情与真实餐食分开。",Modifier.padding(vertical=8.dp))
        Line()
        Head("DeepSeek",if(vm.connected) "已配置 · 管理 ›" else "配置 API Key ›"){dialog="DeepSeek"}
        Note("识别文字、餐食照片，生成所选日、周、月或年度复盘。")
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
        Head("个人计划  ·  ${today.plan.mode}","设置目标 ›"){dialog="计划"}
        metrics.indices.forEach { i->
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                Text(metrics[i],fontSize=14.sp,modifier=Modifier.weight(1f))
                Text("${today.plan.low[i].fmt(0)} – ${today.plan.high[i].fmt(0)} ${unitOf(i)}",fontFamily=mono,fontSize=14.sp)
            }
        }
        Note(slots.indices.joinToString("   "){"${slots[it]} ${today.plan.ratios[it]}%"},Modifier.padding(vertical=8.dp))
        if(next!=today.plan) Text("明日启用新计划 · ${next.mode}",color=accent,fontSize=13.sp)
        Note("初始数值为模拟参数。指数只衡量计划匹配度。",Modifier.padding(bottom=12.dp))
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
        Note("仅备份当前账本的计划、体重和餐食记录。文件为明文，请妥善保管。")
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            TextButton(onClick={out.launch("shipan-${if(vm.demo) "demo" else "personal"}-${vm.today}.json")}) {Text("导出 JSON")}
            TextButton(onClick={input.launch(arrayOf("application/json","text/plain","application/octet-stream"))}) {Text("导入备份")}
        }
        Spacer(Modifier.height(24.dp))
    }
    if(dialog=="资料") IdentityDialog(vm){dialog=""}
    else if(dialog=="DeepSeek") KeyDialog(vm){dialog=""}
    else if(dialog=="计划") PlanDialog(next,today.meals.isEmpty(),{dialog=""}, { plan,now ->
        vm.setPlan(plan,if(now) vm.today else tomorrow){dialog="";vm.toast(if(now) "今日生效" else "明日生效")}
    },false) else if(dialog.isNotEmpty()) AlertDialog(onDismissRequest={dialog=""},title={Text(dialog)},text={
        Text(if(dialog=="重置模拟盘") "模拟记录将恢复为初始示例。个人盘保持不变。" else
            "将用所选备份替换当前${if(vm.demo) "模拟" else "个人"}盘的全部记录与计划。请先确认已备份。")
    },confirmButton={TextButton(onClick={
        if(dialog=="重置模拟盘") vm.load(true,true) else uri?.let(vm::restore)
        dialog=""
    }){Text("确认替换")}},dismissButton={TextButton(onClick={dialog=""}){Text("取消")}})
}

@Composable fun PlanDialog(initial:Plan,allowToday:Boolean,dismiss:()->Unit,save:(Plan,Boolean)->Unit,first:Boolean) {
    val presets=listOf(Plan("减脂",listOf(1600.0,95.0,160.0,45.0),listOf(1850.0,120.0,215.0,65.0)),
        Plan(),Plan("增肌",listOf(2150.0,110.0,260.0,60.0),listOf(2500.0,140.0,320.0,80.0)))
    var mode by remember { mutableStateOf(initial.mode) }
    fun fields(p:Plan)=(p.low+p.high).map { it.toString().removeSuffix(".0") }+p.ratios.map { it.toString() }
    var fields by remember { mutableStateOf(fields(initial)) }
    var now by remember { mutableStateOf(first) }
    val nums=fields.take(8).map { it.toDoubleOrNull()?:0.0 }
    val ratios=fields.drop(8).map { it.toIntOrNull()?:-1 }
    val valid=(0..3).all { nums[it] in 0.1..nums[it+4] && nums[it+4]<=100000 && ratios[it] in 0..100 } && ratios.sum()==100
    @Composable fun field(i:Int,modifier:Modifier,label:String) {
        OutlinedTextField(fields[i],{ v-> if(v.length<=8 && v.all { it.isDigit() || it=='.' })
            fields=fields.toMutableList().apply { set(i,v) } },singleLine=true,label={Text(label,fontSize=11.sp)},
            keyboardOptions=KeyboardOptions(keyboardType=if(i>=8) KeyboardType.Number else KeyboardType.Decimal),modifier=modifier)
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(if(first) "确认个人盘目标" else "个人目标")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Tabs(presets.map { it.mode },presets.indexOfFirst { it.mode==mode }) {
                mode=presets[it].mode; fields=fields(presets[it])
            }
            Note("切换模式会载入一组示例值，请按个人计划修改。",Modifier.padding(vertical=7.dp))
            metrics.indices.forEach { i->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(metrics[i],fontSize=13.sp,modifier=Modifier.width(44.dp))
                    field(i,Modifier.weight(1f),"下限 "+unitOf(i))
                    field(i+4,Modifier.weight(1f),"上限 "+unitOf(i))
                }
            }
            Note("各餐占比合计需为 100%",Modifier.padding(top=10.dp))
            repeat(2){r->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                repeat(2){c->val i=2*r+c;field(8+i,Modifier.weight(1f),slots[i]+" %")}
            }}
            if(first) Note("确认后开始记录。可随时在「我的」调整。")
            else if(allowToday) Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(now,{now=it});Text("从今天开始",fontSize=13.sp)
            } else Note("今天已有记录，新计划从明天开始。")
            if(!valid) Text("请检查上下限和餐次占比。",fontSize=12.sp,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=valid,onClick={
        save(Plan(mode,nums.take(4),nums.drop(4),ratios),now)
    }){Text(if(first) "确认并开始" else if(now) "今日生效" else "明日生效")}},dismissButton={TextButton(onClick=dismiss){Text(if(first) "返回模拟盘" else "取消")}})
}

@Composable private fun IdentityDialog(vm:MarketModel,close:()->Unit) {
    var fields by remember {mutableStateOf(listOf(vm.nickname,vm.age,vm.height,vm.targetWeight))}
    val valid= (fields[1].isEmpty() || (fields[1].toIntOrNull()?:0) in 1..130) &&
        (fields[2].isEmpty() || (fields[2].toDoubleOrNull()?:0.0) in 20.0..300.0) &&
        (fields[3].isEmpty() || (fields[3].toDoubleOrNull()?:0.0) in 0.1..1500.0)
    AlertDialog(onDismissRequest=close,title={Text("个人资料")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            listOf("昵称","年龄（岁）","身高（cm）","目标体重（kg）").forEachIndexed {i,name->
                OutlinedTextField(fields[i],{v->fields=fields.toMutableList().apply {set(i,v.take(if(i==0) 20 else 6))}},
                    label={Text(name)},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=when(i) {
                        0->KeyboardType.Text;1->KeyboardType.Number;else->KeyboardType.Decimal}))
            }
            Note(if(valid) "均为选填，不会自动修改饮食计划。每日体重在「行情」记录。" else "请核对年龄、身高和目标体重。")
        }
    },confirmButton={TextButton(enabled=valid,onClick={
        vm.nickname=fields[0].trim();vm.age=fields[1];vm.height=fields[2];vm.targetWeight=fields[3]
        vm.settings();close()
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

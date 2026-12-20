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
        PageTitle("我的","食盘  0.2.0")
        Column(Modifier.fillMaxWidth().background(panel,RoundedCornerShape(12.dp)).padding(16.dp)) {
            Text(if(vm.demo) "演示盘" else "个人盘",color=accent,fontWeight=FontWeight.Bold,fontSize=20.sp)
            Note(if(vm.demo) "这里有 ${vm.days.size} 天模拟记录。切换到个人盘开始记录自己的饮食。" else
                "记录仅存本机，与演示盘独立。请根据个人情况确认目标区间。",Modifier.padding(vertical=8.dp))
            Button(onClick={vm.load(!vm.demo);go()},enabled=!vm.busy,shape=RoundedCornerShape(9.dp),modifier=Modifier.fillMaxWidth()) {
                Text(if(vm.demo) "切换到个人盘" else "切换到演示盘")
            }
            if(vm.demo) TextButton(onClick={dialog="重置演示盘"},modifier=Modifier.align(Alignment.CenterHorizontally)) {Text("重置演示数据")}
        }
        Head("个人计划  ·  ${today.plan.mode}","设置目标 ›"){dialog="计划"}
        metrics.indices.forEach { i->
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                Text(metrics[i],fontSize=14.sp,modifier=Modifier.weight(1f))
                Text("${today.plan.low[i].fmt(0)} – ${today.plan.high[i].fmt(0)} ${unitOf(i)}",fontFamily=mono,fontSize=14.sp)
            }
        }
        Note(slots.indices.joinToString("   "){"${slots[it]} ${today.plan.ratios[it]}%"},Modifier.padding(vertical=8.dp))
        if(next!=today.plan) Text("明日启用新计划 · ${next.mode}",color=accent,fontSize=13.sp)
        Note("初始数值为演示参数。指数只衡量计划匹配度。",Modifier.padding(bottom=12.dp))
        Line()
        Head("看盘偏好")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("浅色模式",fontSize=14.sp,modifier=Modifier.weight(1f))
            Switch(vm.light,{vm.light=it;vm.settings()})
        }
        Row(Modifier.padding(vertical=8.dp)) {
            Text("红涨",color=up,fontSize=14.sp,fontWeight=FontWeight.Bold)
            Note("  更接近目标       ")
            Text("绿跌",color=down,fontSize=14.sp,fontWeight=FontWeight.Bold)
            Note("  偏离目标")
        }
        Head("AI 识别服务")
        Note("留空时使用本机词库，照片仅展示固定示例。请填写自己的 HTTPS 识别服务地址，密钥保留在服务端。")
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
    if(dialog=="计划") PlanDialog(next,today.meals.isEmpty(),{dialog=""}, { plan,now ->
        vm.setPlan(plan,if(now) vm.today else tomorrow){dialog="";vm.toast(if(now) "今日生效" else "明日生效")}
    },false) else if(dialog.isNotEmpty()) AlertDialog(onDismissRequest={dialog=""},title={Text(dialog)},text={
        Text(if(dialog=="重置演示盘") "演示记录将恢复为初始示例。个人盘保持不变。" else
            "将用所选备份替换当前${if(vm.demo) "演示" else "个人"}盘的全部记录与计划。请先确认已备份。")
    },confirmButton={TextButton(onClick={
        if(dialog=="重置演示盘") vm.load(true,true) else uri?.let(vm::restore)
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
    }){Text(if(first) "确认并开始" else if(now) "今日生效" else "明日生效")}},dismissButton={TextButton(onClick=dismiss){Text(if(first) "返回演示盘" else "取消")}})
}

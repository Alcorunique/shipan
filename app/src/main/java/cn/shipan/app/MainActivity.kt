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

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

class MainActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm:MarketModel=viewModel()
            val view=LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window,view).apply {
                    isAppearanceLightStatusBars=false
                    isAppearanceLightNavigationBars=vm.light
                }
            }
            FoodTheme(vm) { Root(vm) }
        }
    }
}

val ink @Composable get() = MaterialTheme.colorScheme.onSurface
val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val panel @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val surfaceBg @Composable get() = MaterialTheme.colorScheme.background
val grid @Composable get() = MaterialTheme.colorScheme.outlineVariant
val accent @Composable get() = MaterialTheme.colorScheme.primary
val up @Composable get() = MaterialTheme.colorScheme.secondary
val down @Composable get() = MaterialTheme.colorScheme.tertiary
val mono=FontFamily.Monospace
fun Double?.fmt(d:Int=1):String = if(this==null) "—" else String.format(Locale.US,"%.${d}f",this)
fun Double.signed()=(if(this>0) "+" else "")+fmt()
fun Double?.price()=this?.let { (it*POINTS_PER_UNIT).fmt(2) } ?: "—"
fun Double?.pointDelta()=this?.let { (if(it>0) "+" else "")+it.price() } ?: "—"
fun Double?.pctText()=this?.let { (if(it>0) "+" else "")+it.fmt(2)+"%" } ?: "—"
val terminalRed=Color(0xffe63331)
fun unitOf(i:Int)=when(i){0->"kcal";4->"kg";else->"g"}
@Composable fun tint(d:Double?)=when {d==null || abs(d)<0.0001 -> muted; d>0->up;else->down}

@Composable private fun FoodTheme(vm:MarketModel,content:@Composable ()->Unit) {
    val red=if(vm.light) Color(0xffe02a28) else Color(0xffff5047)
    val green=if(vm.light) Color(0xff00964c) else Color(0xff30b554)
    val scheme=if(vm.light) lightColorScheme(
        primary=Color(0xffdf2827),background=Color.White,surface=Color.White,
        onSurface=Color(0xff1a1a1a),onSurfaceVariant=Color(0xff686b70),
        surfaceVariant=Color(0xfff5f6f8),outlineVariant=Color(0xffe4e5e8),
        surfaceContainerHigh=Color.White,surfaceContainerHighest=Color(0xfff4f5f7),
        secondaryContainer=Color(0xffffedeb),onSecondaryContainer=Color(0xffbc1f21)
    ) else darkColorScheme(
        primary=Color(0xffff6461),onPrimary=Color(0xff1a1112),
        background=Color(0xff111111),surface=Color(0xff1e1e1e),onSurface=Color(0xfff3f4f7),
        onSurfaceVariant=Color(0xffa4a4a4),surfaceVariant=Color(0xff212121),
        outlineVariant=Color(0xff303030),outline=Color(0xff687180),
        surfaceContainerHigh=Color(0xff212121),surfaceContainerHighest=Color(0xff292929))
    MaterialTheme(colorScheme=scheme.copy(secondary=red,
        tertiary=green),content=content)
}

@Composable fun Tabs(items:List<String>,selected:Int,onSelect:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(panel).padding(3.dp)) {
        items.forEachIndexed { i,label ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(6.dp))
                .background(if(i==selected) accent.copy(alpha=.14f) else Color.Transparent)
                .clickable { onSelect(i) }.heightIn(min=32.dp), contentAlignment=Alignment.Center) {
                Text(label,color=if(i==selected) accent else muted,fontSize=13.sp,
                    fontWeight=if(i==selected) FontWeight.Bold else FontWeight.Normal,maxLines=1)
            }
        }
    }
}

@Composable fun Head(title:String, action:String="",onAction:()->Unit={}) {
    Row(Modifier.fillMaxWidth().heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(3.dp,15.dp).background(accent,RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(8.dp))
        Text(title,fontSize=16.sp,fontWeight=FontWeight.Bold,color=ink,modifier=Modifier.weight(1f))
        if(action.isNotEmpty()) Text(action,fontSize=13.sp,color=accent,
            modifier=Modifier.clickable(onClick=onAction).padding(vertical=12.dp))
    }
}
@Composable fun Note(text:String,modifier:Modifier=Modifier) {
    Text(text,color=muted,fontSize=12.sp,lineHeight=18.sp,modifier=modifier)
}
@Composable fun Line()=HorizontalDivider(color=grid,thickness=0.7.dp)
@Composable fun PageTitle(text:String,sub:String="") {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp), verticalAlignment=Alignment.CenterVertically) {
        Text(text,color=ink,fontSize=23.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
        if(sub.isNotBlank()) Note(sub)
    }
}

@Composable private fun NavGlyph(index:Int,color:Color) {
    Canvas(Modifier.size(24.dp)) {
        val s=size.width/24
        fun p(x:Int,y:Int)=Offset(x*s,y*s)
        fun line(x:Int,y:Int,a:Int,b:Int)=drawLine(color,p(x,y),p(a,b),1.8f*s,StrokeCap.Round)
        val border=Stroke(1.7f*s)
        when(index) {
            0 -> {
                drawArc(color,0f,180f,false,p(2,3),Size(20*s,17*s),style=border)
                line(2,12,22,12); line(8,22,16,22)
                line(6,7,6,9); line(12,4,12,9); line(18,2,18,9)
            }
            1 -> { line(3,20,21,20);line(3,4,3,20);line(6,14,11,9);line(11,9,15,12);line(15,12,21,5) }
            2 -> { line(5,12,19,12);line(12,5,12,19) }
            3 -> { drawCircle(color,9*s,style=border); line(12,6,12,12);line(12,12,16,14) }
            4 -> {
                drawCircle(color,4*s,p(12,7),style=border)
                drawArc(color,180f,180f,false,p(4,14),Size(16*s,13*s),style=border)
            }
        }
    }
}

@Composable private fun BottomNav(active:Int,go:(Int)->Unit) {
    Line()
    val plus=MaterialTheme.colorScheme.onPrimary
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        listOf("大盘","行情","记一餐","复盘","我的").forEachIndexed { i,s ->
            val col=if(i==active || i==2) accent else muted
            Column(Modifier.weight(1f).clickable { go(i) }.padding(vertical=5.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp,32.dp).background(if(i==2) accent else Color.Transparent,CircleShape),
                    contentAlignment=Alignment.Center) { NavGlyph(i,if(i==2) plus else col) }
                Text(s,fontSize=11.sp,color=col,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable private fun Root(vm:MarketModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var edit by rememberSaveable { mutableIntStateOf(-2) }
    var date by rememberSaveable { mutableStateOf(vm.selected.toString()) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(edit) { while(edit == -2) { vm.refreshDate(); delay(30000) } }
    fun open(slot:Int?) { date=vm.selected.toString();edit=slot ?: -1 }
    BackHandler(enabled=edit == -2 && tab!=0) { tab=0 }
    Surface(Modifier.fillMaxSize(),color=surfaceBg,contentColor=ink) {
        Box(Modifier.fillMaxSize().background(if(vm.light) terminalRed else surfaceBg)
            .statusBarsPadding().background(surfaceBg).navigationBarsPadding().displayCutoutPadding()) {
            if(vm.failure || vm.switching) {
                if(!vm.busy) Button(onClick={vm.load()},modifier=Modifier.align(Alignment.Center)) { Text("重新读取账本") }
            } else if(!vm.demo && vm.plans.isEmpty() && vm.days.none { it.meals.isNotEmpty() }) {
                PlanDialog(Plan(),true,{vm.load(true)},{plan,_->vm.setPlan(plan,vm.today){}},first=true)
            } else if(edit != -2) {
                val d=vm.day(LocalDate.parse(date))
                BackHandler { if(!vm.busy) edit=-2 }
                val idea=if(edit==4) nextIdea(d,vm.days) else null
                Editor(d,vm.days,idea?.slot ?: edit.takeIf { it in 0..3 },vm,idea,{ meal ->
                    val old=d.meals.indexOfFirst { it.slot==meal.slot }
                    val meals=d.meals.toMutableList().apply { if(old<0) add(meal) else set(old,meal) }
                    vm.save(d.copy(meals=meals)) {
                        vm.selected=d.date;edit=-2;tab=0;vm.toast("已记录${slots[meal.slot]}")
                    }
                },{slot->
                    vm.save(d.copy(meals=d.meals.filterNot { it.slot==slot },closed=false)) {
                        edit=-2;vm.toast("已删除餐次")
                    }
                },{if(!vm.busy) edit=-2})
            } else {
                Column(Modifier.fillMaxSize().imePadding()) {
                    Box(Modifier.weight(1f)) {
                        when(tab) {
                            0 -> Dashboard(vm,::open,{metric=it;tab=1},{tab=4})
                            1 -> Quotes(vm,metric,{metric=it}) {vm.marketIndex=it;vm.selected=vm.today;tab=0}
                            3 -> Review(vm,{tab=0},::open)
                            4 -> Profile(vm,{tab=0})
                        }
                    }
                    BottomNav(tab) {
                        if(it==2) { vm.selected=vm.today;open(null) }
                        else { if(it==0 && tab==0) vm.selected=vm.today; tab=it }
                    }
                }
            }
            if(vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

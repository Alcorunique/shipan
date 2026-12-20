package cn.shipan.app

import java.time.LocalDate
import kotlin.math.abs

internal fun Body.complete()=age.toIntOrNull()?.let {it in 1..130}==true &&
    height.toDoubleOrNull()?.let {it in 20.0..300.0}==true &&
    weight.toDoubleOrNull()?.let {it in .1..1500.0}==true &&
    sex in sexNames.indices && activity in activityNames.indices

internal fun validGoal(target:String)=target.isBlank() || target.toDoubleOrNull()?.let {it in .1..1500.0}==true

internal fun goalBaseline(old:String,previous:String,target:String,current:String)=when {
    target.isBlank() -> ""
    old.isBlank() || previous.toDoubleOrNull()!=target.toDoubleOrNull() -> current
    else -> old
}

internal data class BodyStats(val cm:Double,val kg:Double,val start:Double?,val target:Double?) {
    private val factor=cm*cm/10000
    val bmi=kg/factor
    // WS/T 428-2013, general adult reference. Use unrounded values at the boundaries.
    val low=18.5*factor
    val high=24.0*factor
    val band=when {
        kg<low -> "低于参考范围"
        kg>=high -> "高于参考范围"
        else -> "在参考范围内"
    }
    val goalOutside=target!=null && (target<low || target>=high)
    val progress:Double? get() {
        if(start==null || target==null || start==target || goalOutside) return null
        val fraction=(kg-start)/(target-start)
        return if(fraction<=0.0) 0.0 else fraction.coerceAtMost(1.0)
    }
    val goalText:String get() {
        if(target==null) return "未设个人目标体重"
        val gap=kg-target
        val distance=when {
            gap==0.0 -> "当前与目标一致"
            abs(gap)<.1 -> "与目标相差不足 0.1 kg"
            else -> (if(gap>0) "高于目标 " else "低于目标 ")+abs(gap).fmt()+" kg"
        }
        return when {
            goalOutside -> "$distance，目标超出成人参考范围，请先核对"
            start==target -> "维持目标 · $distance"
            progress==null -> distance
            else -> "目标进度 ${(progress!!*100).fmt(1)}% · $distance"
        }
    }
    fun summary()=buildString {
        appendLine("一般成人，身高 ${cm.fmt(2)} cm，当前体重 ${kg.fmt(2)} kg。")
        appendLine("BMI ${bmi.fmt(2)}，$band。中国成人参考 18.5 ≤ BMI < 24，体重区间约 ${low.fmt()} 至不足 ${high.fmt()} kg。")
        if(start!=null && target!=null) appendLine("起始 ${start.fmt(2)} kg，个人目标 ${target.fmt(2)} kg。")
        append(goalText)
    }
}

internal fun Body.stats(initial:String,target:String):BodyStats? {
    if(!complete() || age.toInt() !in 18..100 || height.toDouble() !in 120.0..230.0 ||
        weight.toDouble() !in 30.0..250.0 || !validGoal(target)) return null
    return BodyStats(height.toDouble(),weight.toDouble(),initial.toDoubleOrNull(),target.toDoubleOrNull())
}

// Whitelist numeric aggregates. Never include raw ledger rows, foods or free-form profile fields.
internal fun recentMatches(days:List<Day>,today:LocalDate,simulation:Boolean):String? {
    if(simulation) return null
    val reports=days.filter { !it.seeded && it.closed && it.date in today.minusDays(6)..today }
        .map(::evaluate).filter {it.score!=null}
    if(reports.isEmpty()) return null
    fun mean(metric:Int)=reports.map {weightedMatch(it.parts,metric)!!}.average().fmt()
    return "近 7 天已收盘 ${reports.size} 天。按各日计划，减脂饮食匹配均分 ${mean(4)}，增肌饮食匹配均分 ${mean(5)}，满分 100。"
}

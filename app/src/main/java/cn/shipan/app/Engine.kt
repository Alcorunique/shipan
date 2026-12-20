package cn.shipan.app

import kotlin.math.roundToInt

private fun scoreParts(plan: Plan, totals: List<Double?>, fraction: Double): List<Double>? {
    if (fraction <= 0.0) return null
    return metrics.indices.map { i ->
        val x = totals[i] ?: return null
        val low = plan.low[i] * fraction
        val high = plan.high[i] * fraction
        if (low <= 0.0 || high < low) return null
        val boundary = x.coerceIn(low,high)
        val deviation = kotlin.math.abs(x-boundary) / boundary
        // Energy estimates get a wider, gentler shoulder. Only excess fat has the steeper penalty.
        when {
            deviation < 1e-10 -> 100.0
            i == 0 && deviation <= .20 -> 100.0 - deviation * 30.0
            i == 0 -> (94.0 * (1.0 - deviation) / .80).coerceIn(0.0,94.0)
            deviation <= .10 -> 100.0 - deviation * 50.0
            i == 3 && x > high -> (95.0 - (deviation - .10) * 450.0).coerceIn(0.0,95.0)
            else -> (95.0 * (1.0 - deviation) / .90).coerceIn(0.0,95.0)
        }
    }
}

internal fun indexOfParts(parts: List<Double>) = (parts.average() * 10).roundToInt() / 10.0

// An unweighted snack contributes to the daily totals only.
private fun List<Meal>.intake():List<Double?> = metrics.indices.map { i ->
    var total=0.0
    for(meal in this) if(!meal.skipped) for(food in meal.foods) {
        total += food.values.getOrNull(i) ?: return@map null
    }
    total
}

fun evaluate(day: Day): Report {
    val missing = List<Double?>(metrics.size) { null }
    val meals=day.meals.filter {it.skipped || it.foods.isNotEmpty()}.sortedBy {it.slot}
    if(meals.isEmpty()) return Report(missing,missing,null,emptyList(),null,0.0)
    val plan=day.plan
    val totals=meals.intake()
    val points=meals.mapNotNull { meal ->
        val ratio=day.plan.ratios[meal.slot]/100.0
        val parts=scoreParts(plan,listOf(meal).intake(),ratio) ?: return@mapNotNull null
        Point(meal.slot,indexOfParts(parts),parts)
    }
    val active=if(day.closed) null else meals.lastOrNull {day.plan.ratios[it.slot]>0}
    val fraction=if(day.closed) 1.0 else active?.let {day.plan.ratios[it.slot]/100.0}?:0.0
    val intake=if(day.closed) totals else active?.let {listOf(it).intake()}?:missing
    val parts=scoreParts(plan,intake,fraction)
        ?: return Report(totals,missing,null,points,null,fraction,scored=intake,slot=active?.slot)
    val close=indexOfParts(parts)
    val values=points.map {it.score}+close
    val bar=Bar(day.date,values.first(),values.max(),values.min(),close)
    // Only full-day totals determine the settlement, regardless of meal allocation.
    val precision=if(day.closed && parts.all { it==100.0 }) metrics.indices.minOf { i ->
        val center=(plan.low[i]+plan.high[i])/2
        val deviation=kotlin.math.abs(totals[i]!!/center-1)
        ((.03-deviation)/.02).coerceIn(0.0,1.0)
    } else 0.0
    return Report(totals,parts,close,points,bar,fraction,precision,intake,active?.slot,day.activityBonus)
}

fun indexTitle(metric: Int) = when(metric) {
    STATUS -> "个人状态指数"
    4 -> "减脂指数"
    5 -> "增肌指数"
    else -> metrics[metric] + "指数"
}
fun indexWeights(metric: Int) = when(metric) {
    STATUS -> listOf(.25,.25,.25,.25)
    4 -> listOf(.35,.25,.10,.30)
    5 -> listOf(.20,.45,.15,.20)
    else -> List(4) { if(it == metric) 1.0 else 0.0 }
}
fun weightedMatch(parts:List<Double?>,metric:Int):Double? {
    if(parts.size!=metrics.size || parts.any {it==null}) return null
    return indexWeights(metric).mapIndexed { i,w->w*parts[i]!! }.sum()
}

// Chart reports use 1 unit = 40 displayed points, including cumulative indices.
const val STATUS = -2
const val POINTS_PER_UNIT = 40
const val BASE_POINTS = 3000.0

data class Average(val value: Double, val count: Int)

// Only observations enter the window. A quiet day repeats the previous display,
// even on the day when an older observation expires from the calendar window.
fun movingAverage(samples: List<Double?>, length: Int): List<Average?> {
    require(length > 0)
    var carried: Average? = null
    return samples.mapIndexed { i, value ->
        if (value != null) {
            val window = samples.subList(maxOf(0, i + 1 - length), i + 1).filterNotNull()
            carried = Average(window.average(), window.size)
        }
        carried
    }
}

fun carryForward(samples: List<Double?>): List<Double?> {
    var last: Double? = null
    return samples.map { value -> if (value != null) last = value; last }
}
// Three continuous limits. A good average cannot hide extreme intake.
fun earnedPoints(balance: Double, parts: List<Double?>): Double {
    val energy = parts[0] ?: return 0.0
    val weakest = parts.map { it ?: return 0.0 }.min()
    val overall = (balance - 75.0) * 1.6
    val energyLimit = (energy - 82.0) * (40.0 / 18.0)
    val nutrientLimit = (weakest - 55.0) * (40.0 / 45.0)
    val points = minOf(overall, energyLimit, nutrientLimit).coerceIn(-30.0, 40.0)
    return (points * 100).roundToInt() / 100.0
}

fun Report.gain() = score?.let { earnedPoints(it, parts) }

fun change(now: Double?, base: Double?): Double? =
    if (now == null || base == null || base == 0.0) null else (now - base) / base * 100.0

/** Preview one familiar meal without changing the ledger. */
fun nextIdea(day: Day, history: List<Day>): Meal? {
    if (day.closed) return null
    val slot = slots.indices.firstOrNull { s ->
        day.plan.ratios[s] > 0 && day.meals.none { it.slot == s }
    } ?: return null
    return history.asReversed().asSequence().filter { it.date < day.date }.take(30)
        .flatMap { it.meals.asSequence() }.filter { it.slot == slot && !it.skipped }
        .mapNotNull { meal ->
            evaluate(day.copy(meals = listOf(meal))).score?.let { it to meal }
        }.maxByOrNull { it.first }?.second
}

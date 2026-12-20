package cn.shipan.app

import kotlin.math.roundToInt

private fun scoreParts(plan: Plan, totals: List<Double?>, fraction: Double): List<Double>? {
    if (fraction <= 0.0) return null
    return metrics.indices.map { i ->
        val x = totals[i] ?: return null
        val low = plan.low[i] * fraction
        val high = plan.high[i] * fraction
        if (low <= 0.0 || high < low) return null
        when {
            x < low -> 100.0 * x / low
            x > high -> 100.0 * (2.0 - x / high)
            else -> 100.0
        }.coerceIn(0.0, 100.0)
    }
}

private fun indexOfParts(parts: List<Double>) = (parts.average() * 10).roundToInt() / 10.0

/** Replaying the ordered meal log also recalculates every point after an edit. */
fun evaluate(day: Day): Report {
    val missing = List<Double?>(metrics.size) { null }
    val totals = MutableList<Double?>(metrics.size) { 0.0 }
    val points = mutableListOf<Point>()
    val checked = mutableSetOf<Int>()
    var percent = 0
    for (meal in day.meals) {
        if (!meal.skipped && meal.foods.isEmpty()) continue
        if (checked.add(meal.slot)) percent += day.plan.ratios[meal.slot]
        if (!meal.skipped) {
            for (food in meal.foods) {
                for (i in metrics.indices) {
                    val amount = food.values.getOrNull(i)
                    // An unknown nutrient makes only that running total unknown.
                    totals[i] = if (amount == null) null else totals[i]?.plus(amount)
                }
            }
        }
        val parts = scoreParts(day.plan, totals, percent / 100.0) ?: continue
        points += Point(meal.slot, indexOfParts(parts), parts)
    }
    if (checked.isEmpty()) return Report(missing, missing, null, emptyList(), null, 0.0)

    val fraction = if (day.closed) 1.0 else percent / 100.0
    val parts = scoreParts(day.plan, totals, fraction)
        ?: return Report(totals, missing, null, points, null, fraction)
    val close = indexOfParts(parts)
    val values = points.map { it.score } + close
    val bar = Bar(day.date, values.first(), values.maxOrNull()!!, values.minOrNull()!!, close)
    return Report(totals, parts, close, points, bar, fraction)
}

fun indexTitle(metric: Int) = when(metric) {
    STATUS -> "个人状态指数"
    4 -> "减脂指数"
    5 -> "增肌指数"
    else -> metrics[metric] + "指数"
}
fun indexWeights(metric: Int) = when(metric) {
    STATUS -> listOf(.25,.25,.25,.25)
    4 -> listOf(.50,.25,.10,.15)
    5 -> listOf(.25,.45,.20,.10)
    else -> List(4) { if(it == metric) 1.0 else 0.0 }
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
    val overall = (balance - 80.0) * 2.0
    val energyLimit = if (energy >= 95.0) (energy - 95.0) * 8.0 else (energy - 95.0) * 2.0
    val nutrientLimit = (weakest - 65.0) * 1.2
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
            evaluate(day.copy(meals = day.meals + meal)).score?.let { it to meal }
        }.maxByOrNull { it.first }?.second
}

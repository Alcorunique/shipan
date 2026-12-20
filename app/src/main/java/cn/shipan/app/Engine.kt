package cn.shipan.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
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
    -1 -> "综合指数"
    4 -> "减脂指数"
    5 -> "增肌指数"
    else -> metrics[metric] + "指数"
}
fun indexWeights(metric: Int) = when(metric) {
    STATUS, -1 -> listOf(.25,.25,.25,.25)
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

fun Report.driver(): String {
    if (score == null || parts.any { it == null }) return "待补全"
    val weakest = parts.indices.minBy { parts[it]!! }
    val limit = (parts[weakest]!! - 65.0) * 1.2
    val energy = parts[0]!! - 95.0
    val cap = energy * (if (energy >= 0) 8.0 else 2.0)
    val overall = (score - 80.0) * 2.0
    return when {
        cap < overall && cap <= limit -> metrics[0]
        limit < overall -> metrics[weakest]
        else -> "综合匹配"
    }
}

data class StatusHistory(val openings: Map<LocalDate, Double>, val end: Double) {
    fun opening(date: LocalDate): Double = openings[date] ?: when {
        openings.isEmpty() || date < openings.keys.first() -> BASE_POINTS
        date > openings.keys.last() -> end
        else -> openings.entries.first { it.key > date }.value
    }
}

// Rebuild from settled records, so an edit never pays out the same day twice.
fun statusHistory(days: List<Day>): StatusHistory {
    var balance = BASE_POINTS
    val openings = linkedMapOf<LocalDate, Double>()
    for (d in days.sortedBy { it.date }) {
        openings[d.date] = balance
        if (d.closed) evaluate(d).gain()?.let {
            balance = (balance + it).coerceAtLeast(1000.0)
        }
    }
    return StatusHistory(openings, balance)
}

fun projectedStatus(opening: Double, gain: Double) =
    (opening + gain).coerceAtLeast(1000.0) / POINTS_PER_UNIT

fun reportFor(day: Day, metric: Int, history: StatusHistory? = null): Report {
    val r = evaluate(day)
    if (metric == -1) return r
    if (metric == STATUS) {
        val start = requireNotNull(history).opening(day.date)
        val nodes = r.points.map { it.copy(score = projectedStatus(start, earnedPoints(it.score, it.parts))) }
        val close = r.gain()?.let { projectedStatus(start, it) }
        val bar = close?.let {
            val open = start / POINTS_PER_UNIT
            val prices = nodes.map { it.score } + open + it
            Bar(day.date, open, prices.maxOrNull()!!, prices.minOrNull()!!, it)
        }
        return r.copy(score = close, points = nodes, bar = bar)
    }
    require(metric in 0..5)
    val weights = indexWeights(metric)
    fun combine(values: List<Double?>): Double =
        (weights.indices.sumOf { weights[it] * requireNotNull(values[it]) } * 10).roundToInt() / 10.0
    val nodes = r.points.map { it.copy(score = combine(it.parts)) }
    val close = r.score?.let { combine(r.parts) }
    val bar = close?.let {
        val scores = nodes.map { it.score } + it
        Bar(day.date, scores.first(), scores.maxOrNull()!!, scores.minOrNull()!!, it)
    }
    return r.copy(score = close, points = nodes, bar = bar)
}

/** Weekly and monthly candles use completed daily closes only, including genuine zeros. */
fun aggregate(days: List<Day>, monthly: Boolean, metric: Int = -1): List<Bar> {
    val history = if (metric == STATUS) statusHistory(days) else null
    val closes = days.filter { it.closed }.sortedBy { it.date }.mapNotNull { reportFor(it, metric, history).bar }
    return closes.groupBy {
        if (monthly) it.date.withDayOfMonth(1)
        else it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }.values.map { period ->
        if (metric == STATUS) Bar(period.last().date, period.first().open, period.maxOf { it.high },
            period.minOf { it.low }, period.last().close, period.size)
        else Bar(period.last().date, period.first().close, period.maxOf { it.close },
            period.minOf { it.close }, period.last().close, period.size)
    }
}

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

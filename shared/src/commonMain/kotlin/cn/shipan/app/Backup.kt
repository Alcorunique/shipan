package cn.shipan.app

import kotlinx.serialization.*
import kotlinx.serialization.json.*

internal val codec = Json { encodeDefaults = true; ignoreUnknownKeys = true }
internal fun Plan.checked(): Plan {
    require(mode in listOf("减脂","增肌","维持") && low.size==4 && high.size==4 &&
        low.indices.all { low[it]>0 && low[it]<=high[it] && high[it]<=100000 } &&
        ratios.size==4 && ratios.all { it in 0..100 } && ratios.sum()==100)
    return this
}

internal fun Day.checked(): Day {
    plan.checked()
    require(meals.distinctBy { it.slot }.size==meals.size)
    for (m in meals) {
        require(m.slot in 0..3 && m.skipped == m.foods.isEmpty() && m.foods.size<=500)
        for (f in m.foods) {
            require(f.values.size==4 && f.values.all { it==null || it in 0.0..1e8 })
            require(f.name.isNotBlank() && f.name.length<=256 && f.grams in 0.0..1e7 && f.source.length<=512)
        }
    }
    require(weight==null || weight in 0.1..1500.0)
    require(workouts.size<=100 && workouts.sumOf {it.minutes}<=1440 && workouts.sumOf {it.kcal}<=20000)
    require(!closed || ready())
    return this
}

internal fun decodeDay(text: String) = codec.decodeFromString<Day>(text).checked()

@Serializable
internal data class Backup(val version: Int, val demo: Boolean, val start: LocalDate,
                           val days: List<Day>, val plans: Map<String,Plan>)

internal fun decodeBackup(text: String, demo: Boolean, today: LocalDate): Backup {
    require(text.encodeToByteArray().size <= 16*1024*1024)
    val data = codec.decodeFromString<Backup>(text)
    require(data.version==1 && data.demo==demo && data.start.year>=1900 && data.start<=today)
    require(data.days.distinctBy {it.date}.size==data.days.size)
    data.days.forEach {
        require((demo || !it.seeded) && it.date.year>=1900 && it.date<=today)
        it.checked()
    }
    data.plans.forEach { (date,plan) -> LocalDate.parse(date); plan.checked() }
    return data.copy(days=data.days.sortedBy {it.date})
}

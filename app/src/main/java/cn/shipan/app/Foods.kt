package cn.shipan.app

import java.time.LocalDate
import kotlin.math.roundToInt

// Illustrative cooked portions for the offline prototype, not clinical nutrition data.
private data class Dish(val food: Food, val serving: Int, val aliases: List<String>)

private fun dish(name: String, serving: Int, kcal: Int, protein: Double, carbs: Double,
                 fat: Double, vararg aliases: String) = Dish(
    Food(name, 100.0, listOf(kcal.toDouble(), protein, carbs, fat), "食物库估算"),
    serving, listOf(name) + aliases
)

private val dishes = listOf(
    dish("米饭", 200, 116, 2.6, 25.9, 0.3, "白米饭", "白饭"),
    dish("番茄炒蛋", 180, 112, 6.0, 6.0, 7.1, "西红柿炒鸡蛋", "西红柿炒蛋", "番茄炒鸡蛋"),
    dish("鸡胸肉", 120, 165, 31.0, 0.0, 3.6, "鸡胸"),
    dish("西兰花", 150, 58, 3.5, 6.0, 2.8, "西蓝花"),
    dish("鸡蛋", 50, 144, 13.0, 2.0, 9.5, "水煮蛋", "煮鸡蛋", "白煮蛋"),
    dish("牛奶", 250, 64, 3.2, 4.8, 3.6, "纯牛奶"),
    dish("燕麦片", 40, 378, 13.0, 67.0, 7.0, "麦片", "燕麦"),
    dish("全麦面包", 35, 250, 10.0, 45.0, 3.3, "吐司", "面包", "全麦吐司"),
    dish("豆浆", 250, 34, 3.0, 2.0, 1.6, "无糖豆浆"),
    dish("包子", 90, 223, 8.0, 30.0, 8.0, "肉包"),
    dish("馒头", 100, 223, 7.0, 47.0, 0.8),
    dish("小米粥", 250, 46, 1.4, 8.4, 0.7),
    dish("红薯", 150, 90, 1.5, 20.5, 0.2, "地瓜", "番薯"),
    dish("玉米", 180, 112, 4.0, 22.0, 1.0),
    dish("牛肉", 100, 180, 26.0, 1.0, 8.0, "牛排", "酱牛肉"),
    dish("三文鱼", 120, 208, 20.0, 0.0, 14.0),
    dish("虾仁", 100, 95, 19.0, 1.0, 1.5, "大虾", "虾"),
    dish("豆腐", 150, 85, 8.0, 3.0, 4.5),
    dish("清炒时蔬", 160, 62, 2.0, 5.0, 3.8, "炒青菜", "青菜", "时蔬"),
    dish("红烧肉", 120, 410, 14.0, 7.0, 36.0),
    dish("宫保鸡丁", 180, 192, 14.0, 10.0, 11.0),
    dish("麻婆豆腐", 180, 143, 8.0, 5.0, 10.0),
    dish("鱼香肉丝", 180, 173, 11.0, 12.0, 9.0),
    dish("牛肉面", 450, 114, 6.0, 15.0, 3.3, "牛肉拉面", "牛肉汤面"),
    dish("面条", 220, 115, 4.0, 24.0, 0.5, "挂面"),
    dish("蛋炒饭", 300, 176, 5.0, 25.0, 6.0, "炒饭"),
    dish("水饺", 22, 210, 8.0, 27.0, 8.0, "饺子"),
    dish("酸奶", 180, 77, 3.5, 10.0, 2.5),
    dish("苹果", 180, 53, 0.3, 13.0, 0.2),
    dish("蓝莓", 80, 57, 0.7, 14.5, 0.3),
    dish("香蕉", 120, 93, 1.2, 22.0, 0.3),
    dish("坚果", 25, 600, 18.0, 18.0, 51.0, "杏仁", "核桃"),
    dish("奶茶", 500, 78, 1.5, 12.5, 2.4, "珍珠奶茶"),
    dish("拿铁", 300, 55, 2.8, 5.0, 2.6),
    dish("美式咖啡", 300, 2, 0.2, 0.2, 0.0, "黑咖啡", "美式", "咖啡")
)

val catalog: List<Food> = dishes.map { it.food }
private val byName = dishes.flatMap { dish -> dish.aliases.map { it to dish } }.toMap()
private val names = byName.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
private const val amount = """(\d{1,5}(?:\.\d+)?|[半一二两三四五六七八九十])\s*(千克|公斤|毫升|kg|ml|克|g|斤|两|碗|杯|盒|个|份|盘|根|片|块|袋|瓶|颗|只|勺)"""
private val portion = Regex("""(?:$amount\s*(?:的)?)?($names)""", RegexOption.IGNORE_CASE)
private val afterName = Regex("""^\s*$amount""", RegexOption.IGNORE_CASE)

private fun estimatedGrams(dish: Dish, number: String, unit: String): Double {
    val count = when (number) {
        "" -> 1.0
        "半" -> 0.5
        "两" -> 2.0
        else -> number.toDoubleOrNull() ?: "零一二三四五六七八九十".indexOf(number).toDouble()
    }
    val grams = when (unit.lowercase()) {
        "克", "g", "毫升", "ml" -> 1
        "公斤", "千克", "kg" -> 1000
        "斤" -> 500
        "两" -> 50
        "勺" -> 15
        "盘", "碗", "份" -> if (dish.food.name == "水饺") 220 else dish.serving
        else -> dish.serving
    }
    return count * grams
}

/** Offline dictionary matching. Longest matching dish wins over its ingredients. */
fun parseFoods(text: String): List<Food> {
    val matches = portion.findAll(text).toList()
    return matches.mapIndexedNotNull { index, match ->
        val (number, unit, name) = match.destructured
        val dish = byName.getValue(name)
        // Stop at the next match so "米饭 两个鸡蛋" doesn't apply 两个 twice.
        val next = matches.getOrNull(index + 1)?.range?.first ?: text.length
        val suffix = afterName.find(text.substring(match.range.last + 1, next))
        val grams = if (suffix == null) estimatedGrams(dish, number, unit)
            else estimatedGrams(dish, suffix.groupValues[1], suffix.groupValues[2])
        if (grams <= 0 || grams > 100000) return@mapIndexedNotNull null
        val uncertainty = when (dish.food.name) {
            "奶茶", "拿铁", "酸奶" -> "份量、糖量"
            "番茄炒蛋", "清炒时蔬", "西兰花", "红烧肉", "宫保鸡丁", "麻婆豆腐",
            "鱼香肉丝", "蛋炒饭", "牛肉面" -> "份量、用油"
            else -> "份量"
        }
        dish.food.scaled(grams).copy(source = "本地估算 · " + uncertainty + "待核对")
    }
}

private fun demoMeal(slot: Int, vararg portions: Pair<String, Int>, scale: Double = 1.0): Meal =
    Meal(slot, portions.map { (name, grams) ->
        val portion = (grams * scale).roundToInt().toDouble()
        byName.getValue(name).food.scaled(portion).copy(source = "模拟估算")
    })

/** Backfill only dates preceding the original demo. Never change an existing entry. */
fun extendedDemo(today: LocalDate, existing: List<Day> = demoDays(today)): List<Day> {
    val first = existing.minOfOrNull { it.date } ?: return existing
    val older = (89L downTo 30L).mapNotNull { age ->
        val date = today.minusDays(age)
        if (date >= first) return@mapNotNull null
        val factor = listOf(.86, .92, 1.0, 1.08, 1.18, 1.29, 1.34, 1.12, .94, .82, .76, .93, 1.04)[(age % 13).toInt()]
        val breakfast = if (age % 2 == 0L)
            demoMeal(0,"全麦面包" to 80,"鸡蛋" to 80,"牛奶" to 220,scale=factor)
        else demoMeal(0,"燕麦片" to 50,"酸奶" to 180,"香蕉" to 90,scale=factor)
        val lunch = if (age % 3 == 0L)
            demoMeal(1,"米饭" to 220,"番茄炒蛋" to 160,"鸡胸肉" to 95,scale=factor)
        else demoMeal(1,"牛肉面" to 500,"西兰花" to 150,scale=factor)
        val snack = if (age % 5 <= 1)
            demoMeal(3,"奶茶" to 450,"坚果" to 30)
        else demoMeal(3,"苹果" to 150,"牛奶" to 150)
        val dinner = when (age % 4) {
            0L -> demoMeal(2,"米饭" to 200,"红烧肉" to 160,"清炒时蔬" to 180,scale=factor)
            1L -> demoMeal(2,"面条" to 250,"虾仁" to 120,"豆腐" to 170,scale=factor)
            2L -> demoMeal(2,"水饺" to 250,"清炒时蔬" to 170,scale=factor)
            else -> demoMeal(2,"红薯" to 190,"三文鱼" to 120,"西兰花" to 140,scale=factor)
        }
        Day(date,meals=listOf(breakfast,lunch,snack,dinner),closed=true)
    }
    return older + existing
}

/** Fixed menu rotations and portion sizes make a reset reproducible. */
fun demoDays(today: LocalDate): List<Day> = (29L downTo 0L).map { age ->
    val date = today.minusDays(age)
    val i = age.toInt()
    if (i == 0) return@map Day(date, meals = listOf(
        demoMeal(0, "燕麦片" to 25, "鸡蛋" to 50, "牛奶" to 250),
        demoMeal(1, "米饭" to 230, "番茄炒蛋" to 180, "鸡胸肉" to 95, "西兰花" to 120),
        demoMeal(3, "奶茶" to 500)
    ), weight = 63.8)
    if (i == 11) return@map Day(date)

    val breakfast = when (i) {
        1, 7 -> demoMeal(0, "燕麦片" to 55, "鸡蛋" to 50, "牛奶" to 250, "蓝莓" to 75)
        3 -> demoMeal(0, "全麦面包" to 85, "鸡蛋" to 75, "牛奶" to 200)
        5 -> demoMeal(0, "红薯" to 200, "鸡蛋" to 100, "豆浆" to 250)
        else -> when (i % 4) {
        0 -> demoMeal(0, "燕麦片" to 45, "牛奶" to 250, "香蕉" to 120)
        1 -> demoMeal(0, "全麦面包" to 70, "鸡蛋" to 100, "豆浆" to 250)
        2 -> demoMeal(0, "包子" to 150, "小米粥" to 250)
        else -> demoMeal(0, "红薯" to 180, "鸡蛋" to 50, "酸奶" to 180)
        }
    }
    val lunch = when (i % 5) {
        0 -> demoMeal(1, "牛肉面" to 500, "清炒时蔬" to 150)
        1 -> demoMeal(1, "米饭" to 220, "宫保鸡丁" to 210, "西兰花" to 120)
        2 -> demoMeal(1, "米饭" to 240, "红烧肉" to 135, "清炒时蔬" to 180)
        3 -> demoMeal(1, "蛋炒饭" to 300, "虾仁" to 90, "西兰花" to 100)
        else -> demoMeal(1, "米饭" to 200, "鸡胸肉" to 130, "番茄炒蛋" to 180)
    }
    val scale = listOf(1.2, 1.0, 0.9, 1.05, 0.85, 1.1, 1.0)[i % 7]
    val dinner = when (i) {
        1 -> demoMeal(2, "米饭" to 210, "红烧肉" to 140, "清炒时蔬" to 180)
        3 -> demoMeal(2, "面条" to 220, "清炒时蔬" to 170)
        4 -> demoMeal(2, "米饭" to 100, "清炒时蔬" to 200, "豆腐" to 110)
        5 -> demoMeal(2, "米饭" to 120, "豆腐" to 125)
        7 -> demoMeal(2, "牛肉面" to 480, "红烧肉" to 90)
        8 -> demoMeal(2, "水饺" to 170, "清炒时蔬" to 140)
        10 -> demoMeal(2, "牛肉" to 50, "米饭" to 150, "西兰花" to 100)
        else -> when (i % 3) {
        0 -> demoMeal(2, "米饭" to 190, "三文鱼" to 140, "西兰花" to 150, scale = scale)
        1 -> demoMeal(2, "米饭" to 220, "牛肉" to 120, "豆腐" to 120, "清炒时蔬" to 150, scale = scale)
        else -> demoMeal(2, "水饺" to 260, "清炒时蔬" to 160, scale = scale)
        }
    }
    val snack = when (i % 6) {
        0, 2 -> demoMeal(3, "奶茶" to 350)
        1, 4 -> demoMeal(3, "苹果" to 180)
        3 -> demoMeal(3, "坚果" to 25)
        else -> demoMeal(3, "酸奶" to 180)
    }
    val meals = when (i) {
        6 -> listOf(breakfast)
        18 -> listOf(breakfast, lunch, dinner.copy(foods = dinner.foods.mapIndexed { j, food ->
            if (j == 0) food.copy(values = food.values.dropLast(1) + listOf(null), source = "模拟 · 脂肪待补")
            else food
        }))
        22 -> listOf(Meal(0, emptyList(), skipped = true), lunch, dinner)
        else -> listOf(breakfast, lunch, snack, dinner)
    }
    Day(date, meals = meals, closed = i != 6 && i != 18,
        weight = if (i % 2 == 0) (638 + i / 4 + (i * 3 % 7) - 3) / 10.0 else null)
}

// Deterministic samples for annual reports in the simulation book only.
fun simulationYear(anchor:LocalDate,existing:List<Day> = emptyList()):List<Day> {
    val random=kotlin.random.Random(8502)
    val templates=extendedDemo(anchor).filter {it.closed}
    val first=existing.minOfOrNull {it.date}?:anchor
    val older=(365L downTo 1L).mapNotNull { age->
        val date=anchor.minusDays(age)
        if(date>=first) return@mapNotNull null
        val template=templates.random(random)
        val meals=template.meals.map { meal->meal.copy(foods=meal.foods.map {f->
            f.scaled((f.grams*random.nextDouble(.83,1.16)).roundToInt().toDouble())
        }) }
        Day(date,meals=meals,closed=true,weight=if(age%3==0L) 64+random.nextDouble(-.7,.9) else null,seeded=true)
    }
    val active=existing.ifEmpty {listOf(Day(anchor,meals=listOf(
        demoMeal(0,"燕麦片" to 47,"鸡蛋" to 65,"牛奶" to 250),
        demoMeal(1,"米饭" to 230,"番茄炒蛋" to 175,"鸡胸肉" to 108,"西兰花" to 125),
        demoMeal(3,"苹果" to 140)
    )))}
    return older+active
}

package cn.shipan.app

val metrics = listOf("热量","蛋白质","碳水","脂肪")
val slots = listOf("早餐","午餐","晚餐","加餐")

@kotlinx.serialization.Serializable
data class Plan(
    val mode: String = "维持",
    val low: List<Double> = listOf(1800.0,90.0,210.0,50.0),
    val high: List<Double> = listOf(2100.0,115.0,260.0,70.0),
    val ratios: List<Int> = listOf(25,35,40,0)
)
@kotlinx.serialization.Serializable
data class Food(val name:String, val grams:Double, val values:List<Double?>, val source:String = "手填") {
    fun scaled(g:Double) = copy(grams=g,values=values.map { it?.times(g / grams) })
}
@kotlinx.serialization.Serializable
data class Meal(val slot:Int, val foods:List<Food>, val skipped:Boolean=false)
@kotlinx.serialization.Serializable
data class Day(val date:LocalDate, val plan:Plan = Plan(), val meals:List<Meal> = emptyList(),
               val closed:Boolean=false, val weight:Double?=null, val seeded:Boolean=false, val workouts:List<Workout> = emptyList())
data class Point(val slot:Int, val score:Double, val parts:List<Double>)
data class Bar(val date:LocalDate, val open:Double, val high:Double, val low:Double, val close:Double, val count:Int=1)
data class Report(val totals:List<Double?>, val parts:List<Double?>, val score:Double?,
                  val points:List<Point>, val bar:Bar?, val fraction:Double, val precision:Double=0.0,
                  val scored:List<Double?> = totals, val slot:Int?=null, val activityBonus:Double=0.0)

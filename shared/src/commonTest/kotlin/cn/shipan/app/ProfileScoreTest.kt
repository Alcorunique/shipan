package cn.shipan.app

import kotlin.test.*
import kotlinx.serialization.json.*

class ProfileScoreTest {
    private val today=LocalDate(2026,12,20)
    private val profile=Body("30","175","78",0,1)
    private val plan=Plan(low=List(4){100.0},high=List(4){100.0})
    private fun day(fat:Double)=Day(today,plan,listOf(25,35,40).mapIndexed {i,n->
        val v=n.toDouble()
        Meal(i,listOf(Food("私密名字",1.0,listOf(v,v,v,v*fat/100))))
    },closed=true)

    @Test fun eachRequiredFieldMustBePresent() {
        assertTrue(profile.complete())
        for(b in listOf(profile.copy(age=""),profile.copy(height=""),profile.copy(weight=""),
            profile.copy(activity=-1),profile.copy(sex=-1),profile.copy(weight="NaN"))) {
            assertFalse(b.complete())
            assertNull(b.stats("",""))
        }
        assertTrue(validGoal(""))
        assertFalse(validGoal("0"))
        assertNull(profile.copy(age="17").stats("",""))
    }

    @Test fun bodyInputsChangeTheScoreOfTheSameMeal() {
        val a=profile.suggest("减脂",plan.ratios)!!
        val b=profile.copy(height="155",weight="55",sex=1,activity=0).suggest("减脂",plan.ratios)!!
        val food=Food("餐",100.0,List(4){ (a.high[it]+a.low[it])/8 })
        val d=Day(today,a,listOf(Meal(0,listOf(food))))
        assertEquals(100.0,evaluate(d).score!!,1e-8)
        assertTrue(evaluate(d.copy(plan=b)).score!!<100)
    }

    @Test fun referenceRangeAndPersonalProgressAreIndependent() {
        val stats=profile.copy(weight="74").stats("78","70")!!
        assertEquals(24.1632653,stats.bmi,.00001)
        assertEquals(73.5,stats.high,.0001)
        assertEquals(.5,stats.progress!!,.00001)
        assertEquals("高于参考范围",profile.copy(weight="73.5").stats("","")!!.band)
        assertEquals("在参考范围内",profile.copy(weight="73.49").stats("","")!!.band)
        assertEquals("在参考范围内",profile.copy(height="200",weight="74").stats("","")!!.band)
        assertFalse(profile.stats("78","70")!!.goalText.contains("-0.0"))
        assertEquals(.5,profile.copy(weight="65").stats("60","70")!!.progress!!,.00001)
        assertNull(stats.copy(start=70.0).progress)
        assertNull(stats.copy(target=45.0).progress)
        assertNull(stats.copy(target=null).progress)
        assertEquals(0.0,stats.copy(kg=80.0).progress!!,.00001)
        assertEquals(1.0,stats.copy(kg=65.0).progress!!,.00001)
        assertEquals("78",goalBaseline("78","70","70.0","74"))
        assertEquals("74",goalBaseline("78","70","68","74"))
        assertEquals("",goalBaseline("78","70","","74"))
    }

    @Test fun fatHasSteeperPenaltyOnTheHighSideOnly() {
        for((fat,expected) in listOf(100.0 to 100.0,110.0 to 95.0,120.0 to 50.0,130.0 to 5.0,140.0 to 0.0)) {
            assertEquals(expected,evaluate(day(fat)).parts[3]!!,1e-8)
        }
        assertTrue(evaluate(day(80.0)).parts[3]!!>84)
        assertTrue(evaluate(day(120.0)).parts[3]!!<evaluate(day(80.0)).parts[3]!!)
        val parts=evaluate(day(120.0)).parts
        assertEquals(85.0,weightedMatch(parts,4)!!,.001)
        assertEquals(90.0,weightedMatch(parts,5)!!,.001)
        assertEquals(87.5,weightedMatch(parts,STATUS)!!,.001)
        assertEquals(50.0,weightedMatch(parts,3)!!,.001)
        assertNull(weightedMatch(parts.take(3)+listOf(null),4))
        assertEquals(listOf(.35,.25,.10,.30),indexWeights(4))
        assertEquals(listOf(.20,.45,.15,.20),indexWeights(5))
        for(metric in 4..5) {
            val prices=(101..150).map {evaluate(day(it.toDouble())).project(75.0,metric)!!}
            assertTrue(prices.zipWithNext().all {it.first>=it.second})
            assertTrue(evaluate(day(110.0)).project(75.0,metric)!!>75)
            assertTrue(evaluate(day(120.0)).project(75.0,metric)!!<75)
            assertTrue(evaluate(day(130.0)).project(75.0,metric)!!<73.5)
        }
    }

    @Test fun mealFatDoesNotGetPenalizedAgainOnClosing() {
        val d=day(100.0)
        val adjusted=d.copy(meals=d.meals.mapIndexed { i,m->
            val f=m.foods.first()
            m.copy(foods=listOf(f.copy(values=f.values.take(3)+listOf(15.0,45.0,40.0)[i])))
        })
        assertTrue(evaluate(adjusted).points[1].parts[3]<15)
        for(m in headline+3) assertEquals(evaluate(d).project(75.0,m),evaluate(adjusted).project(75.0,m))
    }

    @Test fun bodyAnalysisIncludesOnlyConfirmedDataAndClosedPersonalDays() {
        val d=day(120.0).copy(weight=67.432)
        val rows=listOf(d,d.copy(date=today.minusDays(7)),d.copy(date=today.minusDays(1),seeded=true),
            d.copy(date=today.minusDays(2),closed=false),d.copy(date=today.plusDays(1)))
        assertNull(recentMatches(rows,today,true))
        val recent=recentMatches(rows,today,false)!!
        assertTrue("已收盘 1 天" in recent && "85.0" in recent && "90.0" in recent)
        assertFalse("67.432" in recent || "私密名字" in recent)
        val summary=profile.stats("78","70")!!.summary()
        assertFalse("匹配均分" in summary)
        val payload=bodyRequest(summary)
        assertEquals(summary,payload.getValue("messages").jsonArray.get(1).jsonObject.getValue("content").jsonPrimitive.content)
        assertFalse(payload.containsKey("response_format"))
    }
}

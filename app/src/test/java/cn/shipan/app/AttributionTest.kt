package cn.shipan.app

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AttributionTest {
    private val date=LocalDate.of(2026,12,20)
    private val plan=Plan(low=List(4){100.0},high=List(4){100.0})
    private val run=Workout(1,30,200,true)
    private fun meal(slot:Int,fat:Double?=null):Meal {
        val n=plan.ratios[slot].toDouble()
        return Meal(slot,listOf(Food("餐",0.0,listOf(n,n,n,fat?:n))))
    }
    private fun moves(day:Day,metric:Int):List<IntradayMove> {
        val market=MarketData(listOf(day),date,date,false)
        return intradayMoves(day,metric,market.intraday(day,metric))
    }
    @Test fun fourWaySplitAndNodeDeltasReconcileForEveryIndex() {
        for(metric in indices) {
            val data=extendedDemo(date).mapIndexed {i,d->d.copy(workouts=if(i%2==0) listOf(run) else emptyList())}
            val market=MarketData(data,date,data.first().date,false)
            for(day in data) {
                val quotes=market.intraday(day,metric)
                val steps=intradayMoves(day,metric,quotes)
                assertEquals(quotes,steps.map { it.quote })
                steps.forEach {step->
                    assertEquals(step.cents,step.impacts.sumOf {it.cents})
                    if(metric in 0..3) assertTrue(step.impacts.filter {it.nutrient!=null && it.nutrient!=metric}.all {it.cents==0L})
                }
                if(steps.isNotEmpty()) {
                    val last=steps.last().quote
                    assertEquals(last.close!!.priceCents()-last.base!!.priceCents(),steps.sumOf {it.cents})
                    if(day.closed) assertEquals(market.at(day.date,metric).close,last.close)
                }
            }
        }
    }
    @Test fun changeInFatAloneIsNotAssignedToOtherNutrients() {
        val day=Day(date,plan,listOf(meal(0),meal(1,45.0)))
        for(metric in headline+3) {
            val lunch=moves(day,metric).last()
            assertEquals("早餐",lunch.previousLabel)
            assertEquals(3,lunch.largest!!.nutrient)
            assertTrue(lunch.cents<0)
            assertEquals(lunch.cents,lunch.largest!!.cents)
            assertEquals(.35,lunch.fraction,1e-9)
            assertEquals(45.0,lunch.intake.last(),0.0)
        }
    }
    @Test fun settlementIncludesSnackButNeverReappliesActivity() {
        val day=Day(date,plan,listOf(meal(0),meal(1),meal(2,35.0),meal(3,5.0)),true,workouts=listOf(run))
        val steps=moves(day,STATUS)
        assertEquals(listOf("早餐","午餐","晚餐","运动","收盘"),steps.map {it.label})
        assertEquals(900L,steps[3].cents)
        assertEquals(30000L,steps.sumOf {it.cents})
        assertEquals(100.0,steps.last().intake.last(),0.0)
        assertTrue(steps.last().impacts.any {it.label=="全天精准达标"})
        assertEquals(steps.last().cents,steps.last().impacts.sumOf {it.cents})
        assertTrue(moves(day,3).none {it.quote.activity})
    }
    @Test fun limitDownAndOnlyOneValidMealAreExplained() {
        val skipped=Day(date,plan,(0..2).map {Meal(it,emptyList(),true)},true)
        val last=moves(skipped,STATUS).last()
        assertEquals(-25500L,last.cents)
        assertEquals(last.cents,last.impacts.sumOf {it.cents})
        val partial=Day(date,plan,listOf(meal(0),Meal(1,listOf(Food("缺失",1.0,listOf(3.0,1.0,null,2.0))))))
        assertEquals("早餐",moves(partial,STATUS).single().label)
        assertTrue(moves(Day(date),STATUS).isEmpty())
    }
    @Test fun simulatedQuotesDoNotInventFoodCauses() {
        val d=Day(date.minusDays(1))
        val market=MarketData(emptyList(),date,date,false)
        val path=intradayMoves(d,STATUS,market.intraday(d,STATUS))
        assertEquals(4,path.size)
        assertTrue(path.all {it.impacts.isEmpty() && it.quote.sample})
        assertEquals(path.last().quote.close!!.priceCents()-path.first().before.priceCents(),path.sumOf {it.cents})
    }
}

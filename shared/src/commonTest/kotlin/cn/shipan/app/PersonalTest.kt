package cn.shipan.app

import kotlin.test.*
import kotlinx.serialization.json.*
import kotlin.math.abs

class PersonalTest {
    private val date=LocalDate(2026,12,20)
    private fun full(scale:Double):Day {
        val ratios=listOf(25,35,40,0)
        val meals=(0..2).map { i ->
            Meal(i,listOf(Food("餐",100.0,List(4){ratios[i]*scale})))
        }
        return Day(date,Plan(low=List(4){100.0},high=List(4){100.0},ratios=ratios),meals,true)
    }
    @Test fun hitLimitUpFromDailyTotalsRegardlessOfMealSplit() {
        for(m in indices) {
            val day=full(1.0)
            val r=marketReport(day,m,75.0)
            assertEquals(3300.0,r.score!!*40,.001)
            assertEquals(r.score,r.bar!!.high,0.0)
            assertTrue(marketReport(day.copy(closed=false),m,75.0).score!!*40 < 3050)
            assertEquals(2700.0,marketReport(full(2.0),m,75.0).score!!*40,.001)
            val shift=day.copy(meals=listOf(day.meals[2],day.meals[1].copy(foods=listOf(Food("午",1.0,List(4){45.0}))),
                day.meals[0].copy(foods=listOf(Food("早",1.0,List(4){15.0})))))
            val parts=evaluate(shift)
            assertEquals(listOf(0,1,2),parts.points.map {it.slot})
            assertTrue(parts.points[0].score<80 && parts.points[1].score<80)
            assertEquals(100.0,parts.points[2].score,0.0)
            assertEquals(100.0,parts.score!!,0.0)
            val market=MarketData(listOf(shift),date,date,false)
            val path=market.intraday(shift,m)
            assertEquals(listOf(0,1,2,null),path.map {it.slot})
            assertEquals(market.at(date,m).close,path.last().close)
            assertEquals(r.score,marketReport(shift,m,75.0).score)
            assertNull(path.last().kcal)
        }
    }
    @Test fun lightDeviationIsRewardedAndSevereDeviationsStillFall() {
        for(scale in listOf(.92,1.08)) {
            val r=evaluate(full(scale))
            assertEquals(96.4,r.score!!,.001)
            assertTrue(r.project(75.0,STATUS)!!>75)
        }
        assertTrue(evaluate(full(1.1)).project(75.0,STATUS)!!>75)
        assertTrue(evaluate(full(.85)).project(75.0,STATUS)!!>75)
        assertTrue(evaluate(full(1.4)).project(75.0,STATUS)!!<75)
        assertEquals(0.0,evaluate(full(0.0)).score!!,0.0)
        for(m in indices) {
            for(i in 0..220) {
                val q=marketReport(full(i/100.0),m,74.99225).bar!!
                assertTrue(listOf(q.low,q.high,q.close).all {abs(change(it,q.open)!!)<=10.000001})
            }
        }
    }
    @Test fun plansUseCurrentWeightHeightAgeSexAndActivity() {
        val b=Body("30","175","70",0,0)
        val ratios=listOf(25,35,40,0)
        assertEquals(2552.67,b.maintenance()!!,.001)
        assertEquals(584.9-7.01*30+5.72*175+11.71*70,b.copy(sex=1).maintenance()!!,.001)
        val normal=b.suggest("维持",ratios)!!
        assertEquals(listOf(2425.0,76.0,338.0,71.0),normal.low)
        assertEquals(ratios,normal.ratios)
        for(other in listOf(b.copy(height="180"),b.copy(weight="75"),b.copy(age="40"),b.copy(sex=1),b.copy(activity=2))) {
            assertNotEquals(normal,other.suggest("维持",ratios))
        }
        assertTrue(b.suggest("减脂",ratios)!!.low[0]<normal.low[0])
        assertTrue(b.suggest("增肌",ratios)!!.low[1]>normal.low[1])
        assertNull(b.copy(weight="50").suggest("减脂",ratios))
        for(invalid in listOf(b.copy(age="18"),b.copy(height=""),b.copy(weight="NaN"),b.copy(activity=-1),b.copy(sex=-1))) {
            assertNull(invalid.suggest("维持",ratios))
        }
    }

    @Test fun unknownBreakfastDoesNotEraseLunchButBlocksClose() {
        val d=full(1.0)
        val mixed=d.copy(meals=listOf(Meal(0,listOf(Food("不详",20.0,listOf(10.0,null,20.0,20.0)))))+d.meals.drop(1))
        assertFalse(mixed.ready())
        assertNull(evaluate(mixed).score)
        assertEquals(listOf(1,2),evaluate(mixed).points.map {it.slot})
        assertEquals(100.0,evaluate(mixed.copy(closed=false)).score!!,.001)
    }
    @Test fun workoutUsesNetEnergyAndNeverChangesTheUnderlyingPlan() {
        assertEquals(228,exerciseEstimate(1,30,70.0))
        assertNull(exerciseEstimate(2,30,null))
        val d=full(1.0)
        val w=Workout(3,20,50,true)
        val active=d.copy(workouts=listOf(w,w.copy(extra=false)))
        assertEquals(50,active.extraKcal)
        assertEquals(100.0,active.plan.low[0],0.0)
        assertEquals(d.plan,active.plan)
        assertEquals(evaluate(d).totals,evaluate(active).totals)
        val base=75.0
        assertEquals(evaluate(d).project(base,STATUS),evaluate(active).project(base,STATUS))
        val surplus=d.copy(meals=d.meals.map {m->m.copy(foods=m.foods.map { f->
            f.copy(values=listOf(f.values[0]!!*1.5)+f.values.drop(1))
        })})
        assertTrue(evaluate(surplus.copy(workouts=listOf(w))).project(base,STATUS)!!>evaluate(surplus).project(base,STATUS)!!)
        assertEquals(active,decodeDay(codec.encodeToString(active)))
        val legacy=JsonObject(codec.encodeToJsonElement(d).jsonObject - "workouts")
        assertEquals(d,decodeDay(legacy.toString()))
        assertTrue(runCatching {decodeDay(codec.encodeToString(active).replace("\"kcal\":${w.kcal}", "\"kcal\":-1"))}.isFailure)
    }
    @Test fun energyHasAWideShoulderAndOnlyLargeDailyErrorsCanCrash() {
        val d=full(1.0)
        fun shifted(scale:Double)=d.copy(meals=d.meals.map { m->
            m.copy(foods=m.foods.map {f-> f.copy(values=listOf(f.values[0]!!*scale)+f.values.drop(1))})
        })
        for(sign in listOf(-1,1)) {
            for((deviation,grade) in listOf(.10 to 97.0,.20 to 94.0)) {
                val r=evaluate(shifted(1+sign*deviation))
                assertEquals(grade,r.parts[0]!!,1e-8)
                for(metric in headline+0) assertTrue(r.project(75.0,metric)!!>75)
            }
            val extreme=shifted(1.0+sign*.9)
            assertTrue(evaluate(extreme).project(75.0,STATUS)!!<70)
            assertEquals(73.875,evaluate(extreme.copy(closed=false)).project(75.0,STATUS)!!,1e-8)
        }
    }

    @Test fun extraActivityCannotLowerAnyIndexAndDoesNotRewriteMeals() {
        val jog=Workout(1,60,415,true)
        for(closed in listOf(false,true)) for(scale in listOf(.01,.5,.9,1.0,1.15,1.5,2.0)) {
            val day=full(scale).copy(closed=closed)
            val original=evaluate(day)
            val active=evaluate(day.copy(workouts=listOf(jog)))
            assertEquals(original.points,active.points)
            assertEquals(original.score,active.score)
            assertEquals(original.parts,active.parts)
            for(metric in indices) {
                val before=original.project(75.0,metric)!!
                val after=active.project(75.0,metric)!!
                val expected=if(metric in headline) minOf(82.5,before+.45) else before
                assertEquals(expected,after,.000251)
                assertTrue(after>=before)
            }
        }
    }

    @Test fun jogPreviewMatchesSavedQuoteAndDoesNotCompoundAtClose() {
        val d=demoDays(date).last()
        val jog=Workout(1,60,415,true)
        val active=d.copy(workouts=listOf(jog))
        val before=MarketData(listOf(d),date,date,false)
        val preview=before.forecast(d,active)
        val saved=MarketData(listOf(active),date,date,false)
        assertEquals(18.0,preview.delta!!*40,.001)
        assertEquals(preview.after,saved.at(date,STATUS).close)
        assertEquals(before.intraday(d,STATUS),saved.intraday(active,STATUS).dropLast(1))
        assertTrue(saved.intraday(active,STATUS).last().activity)
        assertEquals(preview.after,saved.intraday(active,STATUS).last().close)
        val dinner=Meal(2,parseFoods("米饭200克、牛肉100克、西兰花150克"))
        val complete=active.withMeal(dinner)
        val closing=saved.forecast(active,complete)
        val closed=complete.copy(closed=true)
        val after=MarketData(listOf(closed),date,date,false)
        assertEquals(closing.final,after.at(date,STATUS).close)
        assertEquals(closing.final,after.intraday(closed,STATUS).last().close)
        val noRun=evaluate(closed.copy(workouts=emptyList())).project(75.0,STATUS)!!
        assertEquals(18.0,(closing.final!!-noRun)*40,.001)
    }

    @Test fun workoutsCapAtOneHourAndWaitForAValidMeal() {
        val run=Workout(1,30,200,true)
        val blank=Day(date)
        val d=blank.copy(workouts=listOf(run))
        assertEquals(.003,d.activityBonus,0.0)
        assertEquals(.006,d.copy(workouts=List(4){run}).activityBonus,0.0)
        assertEquals(0.0,d.copy(workouts=listOf(run.copy(extra=false),Workout(3,0,100,true))).activityBonus,0.0)
        assertEquals(0.0,MarketData(listOf(blank),date,date,false).forecast(blank,d).delta!!,0.0)
        assertNull(evaluate(d).project(75.0,STATUS))
        assertTrue("不改变饮食目标" in reviewSummary(listOf(d),"当天","分析"))
    }

    @Test fun forecastUsesActualChangeAndPreviousCloseAndMatchesSettlement() {
        val d=full(1.0).copy(closed=false)
        val morning=d.copy(meals=d.meals.take(1))
        val market=MarketData(listOf(morning),date,date,false)
        val lunch=morning.withMeal(d.meals[1])
        val p=market.forecast(morning,lunch)
        assertEquals(0.0,p.delta!!,0.0)
        assertTrue(p.percent!!>0)
        assertNull(p.final)
        val dinner=lunch.withMeal(d.meals[2])
        val projection=MarketData(listOf(lunch),date,date,false).forecast(lunch,dinner)
        assertEquals(10.0,projection.closingPercent!!,.00001)
        val closed=dinner.copy(closed=true)
        assertEquals(MarketData(listOf(closed),date,date,false).at(date,STATUS).close,projection.final)
        val withExercise=closed.copy(workouts=listOf(Workout(3,25,30,true)))
        for(m in indices) {
            val edit=MarketData(listOf(closed),date,date,false).forecast(closed,withExercise,m)
            val saved=MarketData(listOf(withExercise),date,date,false).at(date,m)
            assertEquals(saved.close,edit.after)
            assertEquals(saved.percent,edit.percent)
            assertEquals(edit.final,edit.after)
        }
    }
}

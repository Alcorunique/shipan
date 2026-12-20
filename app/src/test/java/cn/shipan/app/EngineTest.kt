package cn.shipan.app

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    @Test fun noObservationHoldsThePreviousAverageWithoutInflatingTheCount() {
        val samples=listOf(null,50.0,90.0,null,null,null,30.0,null,0.0)
        assertEquals(listOf(null,50.0,90.0,90.0,90.0,90.0,30.0,30.0,0.0),carryForward(samples))
        val short=movingAverage(samples,3)
        assertNull(short.first())
        assertEquals(Average(70.0,2),short[2])
        assertEquals(short[2],short[5])
        assertEquals(Average(30.0,1),short[6])
        assertEquals(Average(15.0,2),short.last())
        assertEquals(Average(42.5,4),movingAverage(samples,30).last())
    }
    @Test fun sevenAndThirtyDayAveragesUseDifferentCalendarWindows() {
        val samples=(1..31).map {it.toDouble()} + listOf(null,null)
        assertEquals(Average(28.0,7),movingAverage(samples,7).last())
        assertEquals(Average(16.5,30),movingAverage(samples,30).last())
        assertEquals(listOf(null,null),movingAverage(listOf(null,null),7))
    }
    @Test fun statusKeepsGrowingPastTheDailyLimit() {
        val days=(0L..399L).map { closed(it,100.0) }
        val history=statusHistory(days.reversed())
        assertEquals(19000.0,history.end,1e-8)
        val result=reportFor(days.last(),STATUS,history)
        assertEquals(19000.0,result.score!!*POINTS_PER_UNIT,1e-8)
        assertEquals(18960.0,result.bar!!.open*POINTS_PER_UNIT,1e-8)
        assertEquals(result.score!!,aggregate(days,true,STATUS).last().close,1e-8)
    }
    @Test fun incompleteDaysDoNotSettleAndEditsReplaceTheOldGain() {
        val preview=closed(1,25.0).copy(closed=false)
        val days=listOf(closed(0,100.0),preview,Day(date.plusDays(2)),closed(4,85.0))
        val history=statusHistory(days)
        assertEquals(3040.0,history.opening(date.plusDays(3)),1e-8)
        assertEquals(3020.0,history.end,1e-8)
        assertEquals(3080.0,reportFor(preview,STATUS,history).score!!*POINTS_PER_UNIT,1e-8)
        assertNull(reportFor(days[2],STATUS,history).bar)
        val revised=days.drop(1)+closed(0,50.0)
        assertEquals(2950.0,statusHistory(revised).end,1e-8)
        assertEquals(3000.0,statusHistory(emptyList()).end,1e-8)
    }
    @Test fun rewardsDistinguishBalanceFromOverOrUnderEating() {
        assertEquals(40.0,earnedPoints(100.0,List(4){100.0}),0.0)
        assertEquals(0.0,earnedPoints(98.8,listOf(95.0,100.0,100.0,100.0)),0.0)
        assertEquals(-30.0,earnedPoints(0.0,List(4){0.0}),0.0)
        assertEquals(1000.0,projectedStatus(1000.0,-30.0)*POINTS_PER_UNIT,0.0)
        assertEquals(2970.0,statusHistory(listOf(closed(0,250.0))).end,0.0)
        fun testGain(kcal:Double,protein:Double=110.0)=evaluate(day(
            Meal(0,listOf(Food("测试",100.0,listOf(kcal,protein,110.0,110.0))))
        ).copy(closed=true)).gain()!!
        assertTrue(testGain(130.0)<0)
        assertTrue(testGain(90.0)<0)
        assertTrue(testGain(110.0,50.0)<0)
        assertTrue(testGain(120.0)>0)
        assertTrue(testGain(125.0)<testGain(121.0))
    }
    @Test fun editsChangeProjectedStatusButCannotAwardPointsBeforeClose() {
        val demo=extendedDemo(date)
        val today=demo.last()
        val tea=today.meals.last().foods.single()
        val edited=today.copy(meals=today.meals.dropLast(1)+Meal(3,listOf(tea.scaled(250.0))))
        val history=statusHistory(demo)
        val editedHistory=statusHistory(demo.dropLast(1)+edited)
        assertEquals(history.end,editedHistory.end,1e-9)
        assertTrue(evaluate(today).gain()!!<0.0)
        assertTrue(evaluate(edited).gain()!!>0.0)
        assertTrue(history.end>BASE_POINTS)
        assertTrue(demo.filter { it.closed }.mapNotNull { evaluate(it).gain() }.distinct().size>15)
    }
    @Test fun simulatedHistoryIsReproducibleAndRespectsExistingEntries() {
        val original=demoDays(date)
        val demo=extendedDemo(date,original)
        assertEquals(90,demo.size)
        assertEquals(original,demo.takeLast(30))
        assertEquals(demo,extendedDemo(date,demo))
        assertEquals(demo,extendedDemo(date))
        assertEquals(90,demo.map { it.date }.distinct().size)
        assertTrue(demo.take(60).all { it.closed && evaluate(it).score!=null })
    }
    @Test fun goalIndicesRewardMatchingAndRecomputeForEachMeal() {
        val pair = day(Meal(0,listOf(Food("早餐",100.0,listOf(25.0,12.5,25.0,25.0)))),
            Meal(1,listOf(Food("午餐",100.0,listOf(35.0,47.5,35.0,35.0)))))
        assertEquals(87.5, reportFor(pair,4).bar!!.open, 0.0001)
        assertEquals(77.5, reportFor(pair,5).bar!!.open, 0.0001)
        for (index in 4..5) {
            assertEquals(100.0, reportFor(pair,index).score!!,0.0001)
            assertEquals(1.0,indexWeights(index).sum(),0.0001)
            assertNull(reportFor(day(),index).score)
        }
    }
    @Test fun sectorCandlesUseTheSelectedSubscoreIncludingWeeklyClose() {
        val days = demoDays(date)
        val d = days.last()
        assertEquals(evaluate(d), reportFor(d,-1))
        for (metric in metrics.indices) {
            val r = reportFor(d,metric)
            val scores = r.points.map { it.score }
            assertEquals(scores.first(),r.bar!!.open,0.0)
            assertEquals(scores.maxOrNull()!!,r.bar.high,0.0)
            assertEquals(scores.minOrNull()!!,r.bar.low,0.0)
            assertEquals(evaluate(d).parts[metric]!!,r.score!!,0.051)
            val prior = days.last { it.closed }
            assertEquals(reportFor(prior,metric).score!!,aggregate(days,false,metric).last().close,0.0)
        }
    }
    private val date = LocalDate.of(2026, 12, 30)
    private val plan = Plan(low = List(4) { 100.0 }, high = List(4) { 120.0 })
    private fun food(value: Double) = Food("测试餐", 100.0, List(4) { value })
    private fun meal(slot: Int, value: Double) = Meal(slot, listOf(food(value)))
    private fun day(vararg meals: Meal) = Day(date, plan, meals.toList())
    private fun closed(offset: Long, value: Double) =
        day(meal(0, value)).copy(date = date.plusDays(offset), closed = true)

    @Test fun suggestionDoesNotChangeHistoryOrUseFutureRecords() {
        val days = demoDays(date)
        val today = days.last()
        val suggestion = nextIdea(today, days)!!
        assertEquals(2, suggestion.slot)
        assertTrue(days.dropLast(1).any { suggestion in it.meals })
        assertNull(nextIdea(today, listOf(today.copy(date = date.plusDays(1), meals = listOf(suggestion)))))
        assertNull(nextIdea(today.copy(closed = true), days))
        assertEquals(demoDays(date), days)
    }

    @Test fun scoreCoversBothSidesOfRangeAndRoundsOnlyTheIndex() {
        val item = Food("测试餐", 100.0, listOf(50.0, 110.0, 150.0, 270.0))
        val report = evaluate(day(Meal(0, listOf(item))).copy(closed = true))
        assertEquals(listOf(50.0, 100.0, 75.0, 0.0), report.parts)
        assertEquals(56.3, report.score!!, 1e-8)
    }

    @Test fun sameSlotDoesNotAdvanceTwiceAndSnackOnlyAddsIntake() {
        val breakfast = Meal(0, listOf(food(10.0), food(15.0)))
        val report = evaluate(day(breakfast, meal(1, 35.0), meal(3, 30.0)))
        assertEquals(0.6, report.fraction, 1e-8)
        assertEquals(listOf(100.0, 100.0, 75.0), report.points.map { it.score })
        assertEquals(Bar(date, 100.0, 100.0, 75.0, 75.0), report.bar)
    }

    @Test fun snackHasNoScoreUntilThereIsAPlannedShare() {
        val snack = day(meal(3, 10.0))
        assertNull(evaluate(snack).score)
        assertEquals(List(4) { 10.0 }, evaluate(snack).totals)
        val customPlan = plan.copy(ratios = listOf(20, 30, 40, 10))
        assertEquals(100.0, evaluate(snack.copy(plan = customPlan)).score!!, 1e-8)
    }

    @Test fun skippedAndMissingAreDistinct() {
        val empty = evaluate(day().copy(closed = true))
        assertNull(empty.bar)
        assertNull(empty.score)
        assertTrue(empty.totals.all { it == null })
        val skipped = evaluate(day(Meal(0, emptyList(), skipped = true)))
        assertEquals(0.25, skipped.fraction, 1e-8)
        assertEquals(Bar(date, 0.0, 0.0, 0.0, 0.0), skipped.bar)
    }

    @Test fun unknownMetricPreservesOtherTotalsAndEarlierPoints() {
        val item = Food("手填", 100.0, listOf(30.0, null, 15.0, 10.0))
        val report = evaluate(day(meal(0, 20.0), Meal(1, listOf(item))).copy(closed = true))
        assertEquals(listOf(50.0, null, 35.0, 30.0), report.totals)
        assertEquals(listOf(0), report.points.map { it.slot })
        assertNull(report.score)
        assertNull(report.bar)
    }

    @Test fun closingAddsFullDayScoreToRangeWithoutAddingAMeal() {
        val report = evaluate(closed(0, 25.0))
        assertEquals(1.0, report.fraction, 1e-8)
        assertEquals(1, report.points.size)
        assertEquals(Bar(date, 100.0, 100.0, 25.0, 25.0), report.bar)
    }

    @Test fun simulationEditsAndDeletionRecomputeInRecordOrder() {
        val original = day(meal(1, 35.0), meal(0, 25.0))
        val edited = original.copy(meals = listOf(meal(1, 14.0), original.meals.last()))
        val simulated = edited.copy(meals = edited.meals + meal(2, 41.0))
        assertEquals(listOf(1, 0), evaluate(edited).points.map { it.slot })
        assertEquals(listOf(40.0, 65.0), evaluate(edited).points.map { it.score })
        assertEquals(80.0, evaluate(simulated).score!!, 1e-8)
        assertEquals(100.0, evaluate(original).score!!, 1e-8)
        assertEquals(evaluate(edited), evaluate(simulated.copy(meals = simulated.meals.dropLast(1))))
        assertEquals(1, evaluate(edited.copy(meals = edited.meals.drop(1))).points.size)
    }

    @Test fun aggregationUsesOnlyValidClosesAndRespectsIsoWeekAcrossNewYear() {
        val days = listOf(
            closed(5, 70.0), closed(0, 80.0), closed(1, 60.0),
            closed(2, 95.0), closed(3, 10.0).copy(closed = false),
            Day(date.plusDays(4), plan, closed = true)
        )
        assertEquals(listOf(
            Bar(date.plusDays(2), 80.0, 95.0, 60.0, 95.0, 3),
            Bar(date.plusDays(5), 70.0, 70.0, 70.0, 70.0)
        ), aggregate(days, monthly = false))
        assertEquals(listOf(
            Bar(date.plusDays(1), 80.0, 80.0, 60.0, 60.0, 2),
            Bar(date.plusDays(5), 95.0, 95.0, 70.0, 70.0, 2)
        ), aggregate(days, monthly = true))
    }

    @Test fun changedPlanOnlyAffectsNewSnapshot() {
        val before = closed(0, 80.0)
        val after = before.copy(date = date.plusDays(1), plan = plan.copy(low = List(4) { 80.0 }))
        assertEquals(100.0, evaluate(after).score!!, 1e-8)
        assertEquals(80.0, evaluate(before).score!!, 1e-8)
    }

    @Test fun percentRequiresANonzeroBaseline() {
        assertNull(change(null, 80.0))
        assertNull(change(84.0, null))
        assertNull(change(84.0, 0.0))
        assertEquals(5.0, change(84.0, 80.0)!!, 1e-8)
        assertEquals(-100.0, change(0.0, 80.0)!!, 1e-8)
    }

    @Test fun textSplitsDishesAndScalesPortions() {
        val items = parseFoods("中午吃了一碗米饭、番茄炒蛋和半杯奶茶")
        assertEquals(listOf("米饭", "番茄炒蛋", "奶茶"), items.map { it.name })
        assertEquals(0.5, items.last().grams / parseFoods("一杯奶茶").single().grams, 1e-8)
        assertEquals(listOf(150.0, 100.0, 250.0),
            parseFoods("米饭150克、两个鸡蛋、250ml牛奶").map { it.grams })
        assertTrue(parseFoods("未识别的菜").isEmpty())
    }

    @Test fun demoIsReproducibleAndComputedFromFoodRecords() {
        val days = demoDays(date)
        assertEquals(days, demoDays(date))
        assertEquals((29L downTo 0L).map { date.minusDays(it) }, days.map { it.date })
        assertTrue(days.any { it.meals.isEmpty() })
        assertTrue(days.any { it.meals.size == 1 })
        assertTrue(days.any { it.meals.isNotEmpty() && evaluate(it).totals.contains(null) })
        val today = days.last()
        assertFalse(today.closed)
        assertTrue(today.meals.sumOf { it.foods.size } in 6..9)
        val bar = evaluate(today).bar!!
        assertTrue(bar.high > bar.low)
        assertTrue(bar.open != bar.close)
    }

    @Test fun changingMilkTeaUpdatesIntradayBarCalorieShareAndDinnerSettlement() {
        val original = demoDays(date).last()
        val tea = original.meals.last().foods.single()
        val edited = original.copy(meals = original.meals.dropLast(1) +
            Meal(3, listOf(tea.scaled(250.0))))
        val before = evaluate(original)
        val after = evaluate(edited)
        assertEquals(Bar(date, 77.0, 94.9, 77.0, 88.9), before.bar)
        assertEquals(Bar(date, 77.0, 98.9, 77.0, 98.9), after.bar)
        assertEquals(0.276, tea.values.first()!! / before.totals.first()!!, 0.0005)
        assertEquals(0.160, tea.scaled(250.0).values.first()!! / after.totals.first()!!, 0.0005)
        val dinner = Meal(2, parseFoods("米饭200克、牛肉100克、西兰花150克"))
        fun settle(day: Day) = evaluate(day.copy(meals = day.meals + dinner, closed = true))
        assertEquals(100.0, settle(original).score!!, 1e-8)
        assertEquals(97.7, settle(edited).score!!, 1e-8)
    }
}

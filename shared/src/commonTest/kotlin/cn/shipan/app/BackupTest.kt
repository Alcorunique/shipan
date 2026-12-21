package cn.shipan.app

import kotlin.test.*

class BackupTest {
    private val date = LocalDate(2026,12,20)
    private val legacy = """
        {"version":1,"demo":false,"start":"2026-12-20",
        "days":[{"date":"2026-12-20","closed":false,
        "plan":{"mode":"维持","low":[1800,90,210,50],"high":[2100,115,260,70],"ratios":[25,35,40,0]},
        "meals":[{"slot":0,"skipped":false,"foods":[{"name":"燕麦","grams":50,"source":"手填","values":[170,null,30,3]}]}]}],
        "plans":{"2026-12-20":{"mode":"维持","low":[1800,90,210,50],"high":[2100,115,260,70],"ratios":[25,35,40,0]}}}
    """.trimIndent()

    @Test fun readAndroidV1WithoutOptionalFields() {
        val book = decodeBackup(legacy,false,date)
        val day = book.days.single()
        assertNull(day.weight)
        assertNull(day.meals.single().foods.single().values[1])
        assertTrue(day.workouts.isEmpty())
        assertEquals(Plan(),book.plans.getValue(date.toString()))
        assertEquals(book,decodeBackup(codec.encodeToString(book),false,date))
    }

    @Test fun rejectWrongBookDuplicateDatesAndInvalidValuesBeforeWriting() {
        val book = decodeBackup(legacy,false,date)
        assertFails { decodeBackup(legacy,true,date) }
        assertFails { decodeBackup(legacy,false,date.minusDays(1)) }
        assertFails { decodeBackup(legacy.replace("170,null","-1,null"),false,date) }
        assertFails { decodeBackup(legacy.replace("25,35","24,35"),false,date) }
        assertFails { decodeBackup(codec.encodeToString(book.copy(days=book.days+book.days)),false,date) }
        assertFails { decodeBackup(codec.encodeToString(book.copy(days=listOf(book.days.single().copy(seeded=true)))),false,date) }
    }

    @Test fun demoYearSurvivesRoundTripWithIdenticalQuotes() {
        val days = simulationYear(date)
        val json = codec.encodeToString(Backup(1,true,date,days,emptyMap()))
        val restored = decodeBackup(json,true,date)
        assertEquals(days,restored.days)
        val before = MarketData(days,date,date,true)
        val after = MarketData(restored.days,date,date,true)
        for (metric in indices) assertEquals(before.daily(metric),after.daily(metric))
    }

    @Test fun calendarPeriodsAndDecimalLabelsArePortable() {
        assertEquals(LocalDate(2024,2,29),LocalDate(2024,1,31).plusMonths(1))
        assertEquals(LocalDate(2025,2,28),LocalDate(2024,2,29).plusYears(1))
        assertEquals(LocalDate(2026,12,14),date.bucket(2))
        assertEquals("12/20",date.stamp())
        assertEquals("-15.74",(-15.74).fmt(2))
        assertEquals("3000.00",3000.0.fmt(2))
    }
}

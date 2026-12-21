package cn.shipan.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.datetime.*
import kotlin.math.abs
import kotlin.math.roundToLong

typealias LocalDate = kotlinx.datetime.LocalDate
internal fun localNow() = kotlin.time.Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
fun LocalDate.plusDays(n: Long) = plus(n, DateTimeUnit.DAY)
fun LocalDate.minusDays(n: Long) = plusDays(-n)
fun LocalDate.plusMonths(n: Long) = plus(n, DateTimeUnit.MONTH)
fun LocalDate.plusYears(n: Long) = plus(n, DateTimeUnit.YEAR)
fun LocalDate.plusWeeks(n: Long) = plusDays(n * 7)
internal fun Int.twoDigits() = toString().padStart(2,'0')
internal val LocalDate.monthIndex get() = month.ordinal + 1
internal fun LocalDate.stamp() = monthIndex.twoDigits()+"/"+day.twoDigits()

fun Double?.fmt(d: Int = 1): String {
    if (this == null || !isFinite()) return "—"
    val scale = when (d) { 0 -> 1; 1 -> 10; 2 -> 100; 3 -> 1000; else -> error("precision") }
    val n = (abs(this) * scale).roundToLong()
    val sign = if (this < 0 && n != 0L) "-" else ""
    return sign + (n / scale) + if (d == 0) "" else "." + (n % scale).toString().padStart(d, '0')
}

// Host operations use strings at the Swift boundary. A null read means I/O failure.
interface Platform {
    val version: String
    fun preference(key: String): String?
    fun setPreference(key: String, value: String)
    fun readRows(book: Int): String?
    fun writeRows(book: Int, rows: String, replace: Boolean): Boolean
    fun notice(message: String)
    fun pickBackup(done: (String) -> Unit)
    fun exportBackup(name: String, data: String)
    fun pickPhoto(camera: Boolean, done: (String) -> Unit)
    fun dictate(done: (String) -> Unit)
    fun hasKey(): Boolean
    fun storeKey(token: String): Boolean
    fun host(url: String): String?
    fun post(url: String, body: String, jpeg: Boolean, authenticated: Boolean, done: (Int, String) -> Unit)
}

@Composable internal expect fun PlatformBack(enabled: Boolean = true, onBack: () -> Unit)
@Composable internal expect fun FullscreenBars()
internal expect fun decodePreview(jpeg: String): ImageBitmap

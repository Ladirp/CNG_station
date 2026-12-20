package cz.cng.stanice.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

/** Daily period of cheap electricity in minutes from midnight; [to] may be 1440 (midnight). */
@Serializable
data class LowHours(val from: Int, val to: Int) {
    override fun toString() = "${clock(from)}–${clock(to)}"
    private fun clock(m: Int) = "${m / 60}:${(m % 60).toString().padStart(2, '0')}"
}

val DEFAULT_LOW_HOURS = listOf(LowHours(0, 5 * 60 + 7), LowHours(12 * 60 + 10, 15 * 60 + 7))

private val range = Regex("""(\d{1,2})[:.](\d{2})\s*[-–]\s*(\d{1,2})[:.](\d{2})""")

/** Reads "12:10-15:07, 24:00-5:07". A period over midnight is split in two. Null when the text makes no sense. */
fun parseLowHours(text: String): List<LowHours>? {
    val parts = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
    return parts.flatMap { p ->
        val (h1, m1, h2, m2) = (range.matchEntire(p) ?: return null).groupValues.drop(1).map { it.toInt() }
        if (h1 > 24 || h2 > 24 || m1 > 59 || m2 > 59) return null
        val from = (h1 * 60 + m1) % 1440
        val to = (h2 * 60 + m2).let { if (it == 0) 1440 else it }
        when {
            to > 1440 || from == to -> return null
            from < to -> listOf(LowHours(from, to))
            else -> listOf(LowHours(from, 1440), LowHours(0, to))
        }
    }.sortedBy { it.from }
}

fun List<LowHours>.isLow(at: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    val t = Instant.ofEpochMilli(at).atZone(zone)
    val minute = t.hour * 60 + t.minute
    return any { minute >= it.from && minute < it.to }
}

/** Part (0 to 1) of the time between [start] and [end] that falls into the low tariff. */
fun List<LowHours>.lowShare(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): Double {
    if (end <= start) return if (isLow(start, zone)) 1.0 else 0.0
    var low = 0L
    var day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    val last = Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
    while (day <= last) {
        for (h in this) {
            // Local clock times, so the change of summer time is respected.
            val from = day.atStartOfDay().plusMinutes(h.from.toLong()).atZone(zone).toInstant().toEpochMilli()
            val to = day.atStartOfDay().plusMinutes(h.to.toLong()).atZone(zone).toInstant().toEpochMilli()
            low += (minOf(to, end) - maxOf(from, start)).coerceAtLeast(0)
        }
        day = day.plusDays(1)
    }
    return low.toDouble() / (end - start)
}

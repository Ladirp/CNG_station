package cz.cng.stanice

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val cs = Locale.forLanguageTag("cs-CZ")
private val dateTime = DateTimeFormatter.ofPattern("d. M. yyyy H:mm", cs)
private val time = DateTimeFormatter.ofPattern("H:mm", cs)

fun Double.fmt(decimals: Int = 2, min: Int = decimals): String = NumberFormat.getNumberInstance(cs).apply {
    maximumFractionDigits = decimals
    minimumFractionDigits = min
}.format(this)

fun Double.kc(decimals: Int = 0) = fmt(decimals) + " Kč"
fun Long.dateTime(): String = dateTime.format(Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()))
fun Long.time(): String = time.format(Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()))

/** Accepts both a decimal comma and a point. */
fun String.num(): Double? = replace(" ", "").replace("\u00A0", "").replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }
fun Double?.edit(): String = this?.let { java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString().replace('.', ',') } ?: ""

/** "1 h 25 min" */
fun Double.duration(): String = Math.round(this * 60).let { m -> if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }

private val input = DateTimeFormatter.ofPattern("d.M.yyyy H:mm", cs)
fun Long.editTime(): String = input.format(Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()))
fun String.parseTime(): Long? = try {
    java.time.LocalDateTime.parse(trim().replace(". ", "."), input).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
} catch (e: java.time.format.DateTimeParseException) {
    null
}

/** Temperature may be negative. */
fun String.temp(): Double? = replace(" ", "").replace(',', '.').toDoubleOrNull()?.takeIf { it in -40.0..60.0 }
fun Double.celsius() = fmt(1, 0) + " °C"

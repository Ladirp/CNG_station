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

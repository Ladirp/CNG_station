package cz.cng.stanice.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Method(val label: String) {
    METER("změřeno plynoměrem"),
    CALIBRATED("z motohodin podle kalibrace"),
    SHARED_METER("plynoměr včetně ostatních spotřebičů"),
    ESTIMATE("odhad podle katalogu kompresoru"),
}

data class Result(
    val m3: Double,
    val kg: Double,
    val method: Method,
    val kwh: Double,
    val gasCost: Double?,
    val electricityCost: Double?,
    /** Part of the electricity taken in the low tariff, 0 to 1. */
    val lowShare: Double,
    val stationCost: Double?,
    val pumpCost: Double?,
) {
    /** Gas and electricity: money really spent on this refuelling. */
    val runningCost: Double? get() = gasCost?.let { it + (electricityCost ?: 0.0) }

    /** Everything including the share of the station itself. */
    val fullCost: Double? get() = runningCost?.let { it + (stationCost ?: 0.0) }
}

data class Calibration(
    val m3PerHour: Double,
    val count: Int,
    val totalHours: Double,
    /** Real hours per hour-meter hour, from calibrations read right at start and stop. 1 until known. */
    val clockFactor: Double = 1.0,
    /** Change of m³/h per °C; null until calibrations from different temperatures exist. */
    val perDegree: Double? = null,
    val meanTemperature: Double = 0.0,
) {
    fun rateAt(temperature: Double?): Double {
        if (perDegree == null || temperature == null) return m3PerHour
        return (m3PerHour + perDegree * (temperature - meanTemperature)).coerceIn(m3PerHour * 0.7, m3PerHour * 1.3)
    }

    /** Real time needed for [kg]. */
    fun hoursFor(kg: Double, kgPerM3: Double) = kg / kgPerM3 / m3PerHour * clockFactor
}

/** Weighted by run time, so long fillings count more than short ones with a rounded hour meter. */
fun calibration(sessions: List<Session>): Calibration? {
    val live = sessions.filter { !it.deleted }
    // Any refuelling read right at the stop tells how long one hour of the meter really takes.
    val timed = live.filter { it.readAtStop && it.hours != null && it.clockHours != null }
    val factor = if (timed.isEmpty()) 1.0 else timed.sumOf { it.clockHours!! } / timed.sumOf { it.hours!! }
    val points = live.filter { it.calibration && it.hours != null && it.gas != null }
    if (points.isEmpty()) return null
    val hours = points.sumOf { it.hours!! }
    // A reading made long after the stop would spoil the ratio, such a value is not trusted.
    // Weighted straight line through (temperature, m³/h) once calibrations cover at least 8 °C.
    val warm = points.filter { it.temperature != null }
    var slope: Double? = null
    var mean = 0.0
    if (warm.size >= 3 && warm.maxOf { it.temperature!! } - warm.minOf { it.temperature!! } >= 8) {
        val w = warm.sumOf { it.hours!! }
        mean = warm.sumOf { it.temperature!! * it.hours!! } / w
        val rate = warm.sumOf { it.gas!! } / w
        val sxx = warm.sumOf { it.hours!! * (it.temperature!! - mean).let { d -> d * d } }
        val sxy = warm.sumOf { it.hours!! * (it.temperature!! - mean) * (it.gas!! / it.hours!! - rate) }
        if (sxx > 0) slope = sxy / sxx
    }
    return Calibration(points.sumOf { it.gas!! } / hours, points.size, hours, factor.takeIf { it in 0.8..1.25 } ?: 1.0, slope, mean)
}

fun AppData.calibration() = calibration(sessions)

fun compute(s: Session, settings: SharedSettings, calibration: Calibration?): Result? {
    val gas = s.gas
    val hours = s.hours
    val (m3, method) = when {
        gas != null && s.calibration -> gas to Method.METER
        hours != null && calibration != null -> hours * calibration.rateAt(s.temperature) to Method.CALIBRATED
        gas != null -> gas to Method.SHARED_METER
        hours != null -> hours * settings.nominalM3PerHour to Method.ESTIMATE
        else -> return null
    }
    val kg = m3 * settings.kgPerM3
    val runHours = hours ?: (m3 / (calibration?.rateAt(s.temperature) ?: settings.nominalM3PerHour))
    // The person starts the compressor, it stops by itself and the last reading may come much later,
    // so the stop is worked out from the start and the hour meter, never from the end photo.
    val runClock = runHours * (calibration?.clockFactor ?: 1.0)
    val kwh = runHours * settings.motorKw
    // The compressor stops by itself when the tank is full, so it runs from the start only as long as its hour meter says.
    val runEnd = (s.startedAt + (runClock * 3_600_000).toLong()).let { if (s.endedAt != null && s.endedAt > s.startedAt) minOf(it, s.endedAt) else it }
    val (high, low) = when {
        settings.electricityPrices.isNotEmpty() -> settings.electricityAt(s.startedAt.toDate().toString())
        s.electricityPrice != null -> s.electricityPrice to s.electricityPriceLow
        else -> settings.electricityPrice to settings.electricityPriceLow
    }
    val share = if (low == null) 0.0 else (s.lowHours ?: settings.lowHours).lowShare(s.startedAt, runEnd)
    return Result(
        m3 = m3,
        kg = kg,
        method = method,
        kwh = kwh,
        // Known price periods beat the price remembered when the refuelling was saved: it may have been written in later.
        gasCost = (if (settings.gasPrices.isNotEmpty()) settings.pricePerM3At(s.startedAt.toDate().toString()) else s.pricePerM3 ?: settings.pricePerM3)?.let { it * m3 },
        electricityCost = high?.let { kwh * (it * (1 - share) + (low ?: it) * share) },
        lowShare = share,
        stationCost = settings.stationCostPerKg?.let { it * kg },
        pumpCost = (s.pumpPrice ?: settings.pumpPrice)?.let { it * kg },
    )
}

fun AppData.compute(s: Session) = compute(s, settings, calibration())

enum class PeriodKind(val label: String) { MONTH("Měsíc"), QUARTER("Čtvrtletí"), YEAR("Rok") }

data class Period(val kind: PeriodKind, val start: LocalDate) {
    val end: LocalDate
        get() = when (kind) {
            PeriodKind.MONTH -> start.plusMonths(1)
            PeriodKind.QUARTER -> start.plusMonths(3)
            PeriodKind.YEAR -> start.plusYears(1)
        }
    val title: String
        get() = when (kind) {
            PeriodKind.MONTH -> "${MONTHS[start.monthValue - 1]} ${start.year}"
            PeriodKind.QUARTER -> "${(start.monthValue - 1) / 3 + 1}. čtvrtletí ${start.year}"
            PeriodKind.YEAR -> "Rok ${start.year}"
        }
    val shortTitle: String
        get() = when (kind) {
            PeriodKind.MONTH -> "${start.monthValue}/${start.year % 100}"
            PeriodKind.QUARTER -> "Q${(start.monthValue - 1) / 3 + 1}/${start.year % 100}"
            PeriodKind.YEAR -> "${start.year}"
        }

    fun shift(n: Long) = when (kind) {
        PeriodKind.MONTH -> copy(start = start.plusMonths(n))
        PeriodKind.QUARTER -> copy(start = start.plusMonths(3 * n))
        PeriodKind.YEAR -> copy(start = start.plusYears(n))
    }

    operator fun contains(d: LocalDate) = d >= start && d < end

    companion object {
        fun of(kind: PeriodKind, d: LocalDate) = Period(
            kind,
            when (kind) {
                PeriodKind.MONTH -> d.withDayOfMonth(1)
                PeriodKind.QUARTER -> LocalDate.of(d.year, (d.monthValue - 1) / 3 * 3 + 1, 1)
                PeriodKind.YEAR -> LocalDate.of(d.year, 1, 1)
            },
        )
    }
}

val MONTHS = listOf(
    "Leden", "Únor", "Březen", "Duben", "Květen", "Červen",
    "Červenec", "Srpen", "Září", "Říjen", "Listopad", "Prosinec",
)

data class Totals(
    val count: Int = 0,
    val m3: Double = 0.0,
    val kg: Double = 0.0,
    val hours: Double = 0.0,
    val kwh: Double = 0.0,
    val lowKwh: Double = 0.0,
    val gasCost: Double = 0.0,
    val electricityCost: Double = 0.0,
    val stationCost: Double = 0.0,
    /** Kilograms with a known gas price; only these enter the price per kilogram and the saving. */
    val pricedKg: Double = 0.0,
    val pumpCost: Double = 0.0,
    val withoutPrice: Int = 0,
) {
    val runningCost get() = gasCost + electricityCost
    val fullCost get() = runningCost + stationCost
    val fullPerKg get() = perKg(fullCost)
    val runningSaving get() = pumpCost - runningCost
    val fullSaving get() = pumpCost - fullCost

    private fun perKg(v: Double) = if (pricedKg > 0) v / pricedKg else null
}

fun Long.toDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

fun AppData.totals(period: Period?, filter: (Session) -> Boolean = { true }): Totals {
    val cal = calibration()
    return finished.filter { (period == null || it.startedAt.toDate() in period) && filter(it) }
        .fold(Totals()) { t, s ->
            val r = compute(s, settings, cal)
            val priced = r?.gasCost != null
            Totals(
                count = t.count + 1,
                m3 = t.m3 + (r?.m3 ?: 0.0),
                kg = t.kg + (r?.kg ?: 0.0),
                hours = t.hours + (s.hours ?: 0.0),
                kwh = t.kwh + (r?.kwh ?: 0.0),
                lowKwh = t.lowKwh + (r?.let { it.kwh * it.lowShare } ?: 0.0),
                gasCost = t.gasCost + (r?.gasCost ?: 0.0),
                electricityCost = t.electricityCost + if (priced) r?.electricityCost ?: 0.0 else 0.0,
                stationCost = t.stationCost + if (priced) r?.stationCost ?: 0.0 else 0.0,
                pricedKg = t.pricedKg + if (priced) r!!.kg else 0.0,
                pumpCost = t.pumpCost + if (priced) r?.pumpCost ?: 0.0 else 0.0,
                withoutPrice = t.withoutPrice + if (r != null && !priced) 1 else 0,
            )
        }
}

/** Average kg / 100 km: gas filled after the first known odometer value up to the last one. */
fun AppData.consumption(vehicleId: String): Double? {
    val cal = calibration()
    val list = finished.filter { it.vehicleId == vehicleId }.sortedBy { it.startedAt }
    val first = list.indexOfFirst { it.odometerKm != null }
    val last = list.indexOfLast { it.odometerKm != null }
    if (first < 0 || last <= first) return null
    val km = list[last].odometerKm!! - list[first].odometerKm!!
    if (km <= 0) return null
    return list.subList(first + 1, last + 1).sumOf { compute(it, settings, cal)?.kg ?: 0.0 } / km * 100
}

data class TemperatureBand(val label: String, val count: Int, val kg: Double, val runHours: Double?, val m3PerHour: Double?)

/** Average refuelling in cold and warm weather. */
fun AppData.byTemperature(): List<TemperatureBand> {
    val cal = calibration()
    val bands = listOf("pod 0 °C" to (-99.0 to 0.0), "0 až 10 °C" to (0.0 to 10.0), "10 až 20 °C" to (10.0 to 20.0), "nad 20 °C" to (20.0 to 99.0))
    return bands.mapNotNull { (label, r) ->
        val list = finished.filter { s -> s.temperature != null && s.temperature >= r.first && s.temperature < r.second && !isGuest(s) }
        if (list.isEmpty()) return@mapNotNull null
        val measured = list.filter { it.calibration && it.gas != null && it.hours != null }
        TemperatureBand(
            label, list.size,
            list.sumOf { compute(it, settings, cal)?.kg ?: 0.0 } / list.size,
            list.mapNotNull { it.hours }.takeIf { it.isNotEmpty() }?.average()?.times(cal?.clockFactor ?: 1.0),
            measured.takeIf { it.isNotEmpty() }?.let { m -> m.sumOf { it.gas!! } / m.sumOf { it.hours!! } },
        )
    }
}

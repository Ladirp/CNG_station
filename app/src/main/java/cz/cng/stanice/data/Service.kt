package cz.cng.stanice.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Regular job on the compressor, due after [hours] of the hour meter or [years], whichever comes first. */
@Serializable
data class ServiceItem(
    val id: String,
    val name: String,
    val hours: Double? = null,
    val years: Double? = null,
    /** Replacing the part ([id] of that job) also counts as this check. */
    val coveredBy: String? = null,
    /** Part numbers for ordering. */
    val parts: String = "",
)

@Serializable
data class ServiceRecord(
    val id: String,
    val itemId: String,
    val at: Long,
    val meter: Double,
    val cost: Double? = null,
    val note: String = "",
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

/**
 * Scheduled maintenance table 7.4 and chapters 7.6 to 7.11 of the manufacturer's manual for Coltri MCH-10-14 CNG.
 * Part numbers: manufacturer's spare parts list LP-CNG1014-0415.
 */
val DEFAULT_SERVICE = listOf(
    ServiceItem("sieve", "Výměna filtru s molekulovým sítem", 250.0, null, parts = "SC000440/SM. Pozor: jen vložka určená pro metan. Vložka na dýchací vzduch by odstranila zápach plynu a únik by nebyl cítit."),
    ServiceItem("oil", "Výměna oleje", 500.0, 1.0, parts = "Coltri CE 750: SC000495 (0,5 l), SC000496 (1 l)"),
    ServiceItem("oil-check", "Kontrola hladiny oleje", 50.0, null, "oil"),
    ServiceItem("belt", "Výměna řemene", 500.0, null, parts = "CINGA71"),
    ServiceItem("belt-check", "Kontrola napnutí a opotřebení řemene", 250.0, null, "belt"),
    ServiceItem("filter", "Výměna vstupního filtru plynu", 4000.0, null, parts = "SC000370"),
    ServiceItem("filter-check", "Kontrola a čištění vstupního filtru plynu", 500.0, null, "filter"),
    ServiceItem("valves3", "Výměna ventilů 3. stupně", 500.0, null, parts = "Výroba do 3/2014: 13-03-0028 a 13-03-0020, novější: hlava 13-03-0022-2/R"),
    ServiceItem("valves12", "Výměna ventilů 1. a 2. stupně", 1000.0, null, parts = "2. stupeň: 13-02-0049/R a 13-02-0044/R. 1. stupeň MCH-10: 13-01-0003/R (do 3/2015) nebo 13-01-0003/N/R, MCH-14: 16-01-0003/R"),
    ServiceItem("valves12-check", "Kontrola ventilů 1. a 2. stupně", 500.0, null, "valves12"),
    ServiceItem("stage3", "Výměna pístních kroužků 3. stupně", 1000.0, null, parts = "Sada pístu do 3/2014: 13-03-0126/R, novější: 13-03-0122/R"),
    ServiceItem("rings12", "Výměna pístních kroužků 1. a 2. stupně", 2000.0, null, parts = "MCH-10: 13-01-0118 a 13-02-0113, MCH-14: 16-01-0118 a 16-02-0113"),
    ServiceItem("hoses", "Výměna vysokotlakých hadic", 1000.0, null),
    ServiceItem("hoses-check", "Kontrola vysokotlakých hadic", 500.0, null, "hoses"),
    ServiceItem("safety", "Výměna pojistného ventilu", 1000.0, null, parts = "6-05-015/1/225 (225 bar)"),
    ServiceItem("bodies", "Výměna těla filtru a odlučovače", 3000.0, 5.0, parts = "Tělo filtru: 13-00-0097/R"),
    ServiceItem("main", "Kontrola hlavních funkcí", 250.0),
    ServiceItem("leaks", "Kontrola těsnosti spojů a hadic", 500.0),
    ServiceItem("general", "Celková kontrola stanice", 500.0),
    ServiceItem("gauges", "Kontrola přístrojů", 1000.0),
    ServiceItem("overhaul", "Celková kontrola kompresorové jednotky", 1000.0),
)

enum class ServiceState { DUE, SOON, OK, UNKNOWN }

data class ServiceStatus(
    val item: ServiceItem,
    val last: ServiceRecord?,
    val state: ServiceState,
    val hoursLeft: Double?,
    val daysLeft: Long?,
    /** 1 = the whole interval is left, 0 or less = due. */
    val left: Double,
)

fun AppData.serviceStatus(today: LocalDate = LocalDate.now()): List<ServiceStatus> {
    val meter = listOfNotNull(lastHours, service.filter { !it.deleted }.maxOfOrNull { it.meter }).maxOrNull()
    return settings.serviceItems.map { item ->
        val last = service.filter { !it.deleted && (it.itemId == item.id || it.itemId == item.coveredBy) }.maxByOrNull { it.at }
        if (last == null) return@map ServiceStatus(item, null, ServiceState.UNKNOWN, null, null, 2.0)
        val hoursLeft = if (item.hours != null && meter != null) HourMeter.toHours(last.meter) + item.hours - HourMeter.toHours(meter) else null
        val due = item.years?.let { Instant.ofEpochMilli(last.at).atZone(ZoneId.systemDefault()).toLocalDate().plusDays((it * 365.25).toLong()) }
        val daysLeft = due?.let { ChronoUnit.DAYS.between(today, it) }
        val state = when {
            (hoursLeft != null && hoursLeft <= 0) || (daysLeft != null && daysLeft <= 0) -> ServiceState.DUE
            // Warn a tenth of the interval ahead, at least 5 and at most 50 hours, or a month.
            (hoursLeft != null && hoursLeft <= (item.hours!! / 10).coerceIn(5.0, 50.0)) || (daysLeft != null && daysLeft <= 30) -> ServiceState.SOON
            else -> ServiceState.OK
        }
        val left = listOfNotNull(hoursLeft?.div(item.hours!!), daysLeft?.div(item.years!! * 365.25)).minOrNull() ?: 1.0
        ServiceStatus(item, last, state, hoursLeft, daysLeft, left)
    }.sortedWith(compareBy({ it.state.ordinal }, { it.left }))
}

data class Payback(val saved: Double, val price: Double, val serviceCost: Double, val perYear: Double?, val paidOn: LocalDate?, val fromRecords: Boolean) {
    val remaining get() = (price - saved).coerceAtLeast(0.0)
}

/** How much of the purchase price the home filling has already saved against the pump. Guests are left out, they pay for theirs. */
fun AppData.payback(today: LocalDate = LocalDate.now()): Payback? {
    val price = settings.purchasePrice?.takeIf { it > 0 } ?: return null
    val t = totals(null) { !isGuest(it) }
    val spent = service.filter { !it.deleted }.sumOf { it.cost ?: 0.0 }
    val saved = t.runningSaving + (settings.savedBefore ?: 0.0) - spent
    val first = finished.lastOrNull()?.startedAt?.toDate()
    val days = first?.let { ChronoUnit.DAYS.between(it, today) } ?: 0
    // A pace from a few days would be misleading, until then the expected yearly amount is used.
    val fromRecords = days >= 60 && t.count >= 5
    val perYear = if (fromRecords) {
        t.runningSaving / days * 365.25 - (settings.serviceYearly ?: 0.0)
    } else {
        val perKg = if (t.pricedKg > 0) t.runningSaving / t.pricedKg else null
        if (perKg != null && settings.yearlyKg != null) perKg * settings.yearlyKg - (settings.serviceYearly ?: 0.0) else null
    }
    val paidOn = perYear?.takeIf { it > 0 && saved < price }?.let { today.plusDays(((price - saved) / it * 365.25).toLong().coerceAtMost(36_500)) }
    return Payback(saved, price, spent, perYear, paidOn, fromRecords)
}

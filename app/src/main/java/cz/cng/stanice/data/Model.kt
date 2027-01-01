package cz.cng.stanice.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** A price valid from [from] (yyyy-MM-dd) until the next one. */
@Serializable
data class PricePeriod(val from: String, val price: Double, val low: Double? = null)

@Serializable
data class Person(val id: String, val name: String, val defaultVehicleId: String? = null, val guest: Boolean = false)

@Serializable
data class Vehicle(val id: String, val name: String, val tankKg: Double)

enum class PriceMode { PER_M3, PER_KWH }

/** Settings shared by all phones. The newest [updatedAt] wins when phones are merged. */
@Serializable
data class SharedSettings(
    val updatedAt: Long = 0,
    /** When each setting was last changed on purpose. Phones are merged setting by setting, not as a whole. */
    val changed: Map<String, Long> = emptyMap(),
    val people: List<Person> = listOf(
        Person("alda", "Alda", "caddy"),
        Person("janca", "Janča", "octavia"),
        Person("host", "Host", "host", guest = true),
    ),
    val vehicles: List<Vehicle> = listOf(
        Vehicle("octavia", "Škoda Octavia 3 G-TEC", 15.0),
        Vehicle("caddy", "VW Caddy 2.0 EcoFuel", 26.0),
        Vehicle("host", "Auto hosta", 0.0),
    ),
    val priceMode: PriceMode = PriceMode.PER_KWH,
    val price: Double? = null,
    val kwhPerM3: Double = 10.6,
    val kgPerM3: Double = 0.714,
    /** Catalogue output of the compressor, used only until the first calibration. */
    val nominalM3PerHour: Double = 9.0,
    /** Electric power drawn by the running station. */
    val motorKw: Double = 4.0,
    /** High tariff. */
    val electricityPrice: Double? = null,
    /** Low tariff; null means there is only one price. */
    val electricityPriceLow: Double? = null,
    val lowHours: List<LowHours> = DEFAULT_LOW_HOURS,
    val purchasePrice: Double? = null,
    val lifetimeYears: Double = 15.0,
    /** Expected yearly amount, spreads the purchase price and service over the gas. */
    val yearlyKg: Double? = null,
    val serviceYearly: Double? = null,
    val place: Place? = null,
    /** Saved against the pump before this app was used. */
    val savedBefore: Double? = null,
    val serviceItems: List<ServiceItem> = DEFAULT_SERVICE,
    /** Gas prices by the date they apply from, in the unit of [priceMode]. Empty: [price] applies always. */
    val gasPrices: List<PricePeriod> = emptyList(),
    /** Electricity by date: [PricePeriod.price] is the high tariff, [PricePeriod.low] the low one. */
    val electricityPrices: List<PricePeriod> = emptyList(),
    val pumpName: String = "MOL Mohelnice",
    val pumpPrice: Double? = 48.90,
    val averagePrice: Double? = 49.74,
    /** Date of [averagePrice]; the stored key keeps its first name. */
    @SerialName("pumpPriceDate") val averagePriceDate: String = "20. 12. 2026",
    /** MapaPump station chosen for automatic prices. */
    val pumpStationId: Int? = null,
) {
    /** High and low electricity tariff valid on [date]; without periods the single setting applies. */
    fun electricityAt(date: String): Pair<Double?, Double?> {
        val p = electricityPrices.filter { it.from <= date }.maxByOrNull { it.from } ?: electricityPrices.minByOrNull { it.from }
        return if (p != null) p.price to p.low else electricityPrice to electricityPriceLow
    }

    /** Price per m³ today. */
    val pricePerM3: Double? get() = pricePerM3At(java.time.LocalDate.now().toString())

    /** Price per m³ valid on [date] (yyyy-MM-dd): the newest period that started by then, otherwise [price]. */
    fun pricePerM3At(date: String): Double? {
        // Before the first period the oldest known period is the best guess.
        val p = gasPrices.filter { it.from <= date }.maxByOrNull { it.from }?.price ?: gasPrices.minByOrNull { it.from }?.price ?: price
        return p?.let { if (priceMode == PriceMode.PER_M3) it else it * kwhPerM3 }
    }

    /** Purchase price and service per kilogram, null until the price and yearly amount are known. */
    val stationCostPerKg: Double?
        get() {
            val kg = yearlyKg?.takeIf { it > 0 } ?: return null
            if (purchasePrice == null && serviceYearly == null) return null
            val perYear = (purchasePrice ?: 0.0) / lifetimeYears.coerceAtLeast(1.0) + (serviceYearly ?: 0.0)
            return perYear / kg
        }
}

/** One refuelling. It is still running while [endedAt] is null. */
@Serializable
data class Session(
    val id: String,
    val personId: String,
    val vehicleId: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val hoursStart: Double? = null,
    val hoursEnd: Double? = null,
    val gasStart: Double? = null,
    val gasEnd: Double? = null,
    /** Only the compressor was drawing gas, so the gas meter can be trusted and used for calibration. */
    val calibration: Boolean = false,
    /** The last reading was made right after the compressor stopped, so start to end is the real run time. */
    val readAtStop: Boolean = false,
    /** Prices valid when the refuelling ended, so later price changes do not rewrite history. */
    val pricePerM3: Double? = null,
    val electricityPrice: Double? = null,
    val electricityPriceLow: Double? = null,
    val lowHours: List<LowHours>? = null,
    val pumpPrice: Double? = null,
    val odometerKm: Int? = null,
    /** Outdoor temperature while filling, °C. */
    val temperature: Double? = null,
    /** The time span the temperature belongs to, so it is fetched again when the times are corrected. */
    val temperatureSpan: String? = null,
    /** What a guest paid. Fixed, so a later calibration does not change a settled amount. */
    val paidAmount: Double? = null,
    val note: String = "",
    /** Photo slot (hoursStart, hoursEnd, gasStart, gasEnd) to file name. */
    val photos: Map<String, String> = emptyMap(),
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
) {
    /** Run time; the hour meter counts hundredths of an hour (16526.87 h). */
    val hours: Double? get() = diff(hoursStart, hoursEnd)
    val gas: Double? get() = diff(gasStart, gasEnd)
    /** Clock time between the first and the last reading. */
    val clockHours: Double? get() = endedAt?.let { (it - startedAt) / 3_600_000.0 }?.takeIf { it > 0 }
    /** Start to the compressor's own stop: it runs from the start as long as the hour meter says. */
    fun runSpan(clockFactor: Double, m3PerHour: Double? = null): Pair<Long, Long> {
        // Without the hour meter the run time is estimated from the gas meter.
        val h = hours ?: gas?.let { g -> m3PerHour?.takeIf { it > 0 }?.let { g / it } }
        val run = h?.let { (it * clockFactor * 3_600_000).toLong() }
        val end = when {
            run != null && hours != null && endedAt != null && endedAt > startedAt -> minOf(startedAt + run, endedAt)
            run != null -> startedAt + run
            else -> endedAt ?: startedAt
        }
        return startedAt to maxOf(end, startedAt + 60_000)
    }

    val running: Boolean get() = endedAt == null && !deleted

    private fun diff(a: Double?, b: Double?) = if (a != null && b != null && b > a) b - a else null
}

@Serializable
data class AppData(
    val version: Int = 3,
    val settings: SharedSettings = SharedSettings(),
    val sessions: List<Session> = emptyList(),
    val service: List<ServiceRecord> = emptyList(),
    val pumpHistory: List<PumpPrice> = PUMP_HISTORY_SEED,
) {
    val visible: List<Session> get() = sessions.filter { !it.deleted }
    val finished: List<Session> get() = visible.filter { it.endedAt != null }.sortedByDescending { it.startedAt }
    val runningSessions: List<Session> get() = visible.filter { it.running }.sortedBy { it.startedAt }

    fun person(id: String) = settings.people.find { it.id == id }?.name ?: "Neznámý"
    fun isGuest(s: Session) = settings.people.find { it.id == s.personId }?.guest == true
    fun vehicle(id: String) = settings.vehicles.find { it.id == id }?.name ?: "Neznámé auto"

    val lastHours: Double? get() = visible.flatMap { listOf(it.hoursStart, it.hoursEnd) }.filterNotNull().maxOrNull()
    val lastGas: Double? get() = visible.flatMap { listOf(it.gasStart, it.gasEnd) }.filterNotNull().maxOrNull()
}

/** Older data: the catalogue 10 m³/h was replaced by about 9 m³/h measured on the station. */
fun AppData.migrate(): AppData {
    var d = this
    if (d.version < 2) d = d.copy(version = 2, settings = if (d.settings.nominalM3PerHour == 10.0) d.settings.copy(nominalM3PerHour = 9.0) else d.settings)
    // Version 3 only switched the hour meter from minutes (ver.0.8 to 0.10) back to hundredths, nothing to convert.
    if (d.version < 3) d = d.copy(version = 3)
    return d
}


fun merge(a: AppData, b: AppData): AppData {
    val sessions = (a.sessions + b.sessions)
        .groupBy { it.id }
        .map { (_, versions) -> versions.maxBy { it.updatedAt } }
        .sortedWith(compareBy({ it.startedAt }, { it.id }))
    val settings = mergeSettings(a.settings, b.settings)
    return AppData(
        version = maxOf(a.version, b.version),
        settings = settings,
        sessions = sessions,
        pumpHistory = mergePumpHistory(a.pumpHistory, b.pumpHistory),
        service = (a.service + b.service).groupBy { it.id }.map { (_, v) -> v.maxBy { it.updatedAt } }.sortedWith(compareBy({ it.at }, { it.id })),
    )
}

/** Fields of the settings that are merged one by one; the bookkeeping fields are handled separately. */
private val bookkeeping = setOf("updatedAt", "changed", "people", "vehicles")

/**
 * Takes each setting from the phone that changed it last. A setting nobody has touched yet comes
 * from the phone where it is filled in, so an empty phone never wipes prices entered on the other one.
 */
fun mergeSettings(a: SharedSettings, b: SharedSettings): SharedSettings {
    val ja = json.encodeToJsonElement(SharedSettings.serializer(), a).jsonObject
    val jb = json.encodeToJsonElement(SharedSettings.serializer(), b).jsonObject
    val (newer, older) = if (b.updatedAt > a.updatedAt) jb to ja else ja to jb
    val newerChanged = if (newer === jb) b.changed else a.changed
    val olderChanged = if (newer === jb) a.changed else b.changed
    val fields = (ja.keys + jb.keys).filter { it !in bookkeeping }.associateWith { key ->
        val n = newer[key] ?: JsonNull
        val o = older[key] ?: JsonNull
        val tn = newerChanged[key] ?: 0
        val to = olderChanged[key] ?: 0
        when {
            to > tn -> o
            tn > to -> n
            // Same time: a phone with an older version may have dropped a setting it does not know while keeping
            // its time, so an empty value must never beat a filled one.
            n.isEmptyValue() && !o.isEmptyValue() -> o
            else -> n
        }
    }
    val merged = json.decodeFromJsonElement(SharedSettings.serializer(), JsonObject(newer + fields))
    val newerS = if (newer === jb) b else a
    val olderS = if (newer === jb) a else b
    return merged.copy(
        updatedAt = maxOf(a.updatedAt, b.updatedAt),
        changed = (a.changed.keys + b.changed.keys).associateWith { maxOf(a.changed[it] ?: 0, b.changed[it] ?: 0) },
        // People and cars are only ever added, so one added on the other phone must not get lost.
        people = newerS.people + olderS.people.filter { p -> newerS.people.none { it.id == p.id } },
        vehicles = newerS.vehicles + olderS.vehicles.filter { v -> newerS.vehicles.none { it.id == v.id } },
    )
}

private fun kotlinx.serialization.json.JsonElement.isEmptyValue() =
    this is JsonNull || (this is kotlinx.serialization.json.JsonArray && isEmpty()) || (this is JsonObject && isEmpty())

/** Marks the settings that differ from [before] as changed now. */
fun SharedSettings.changedSince(before: SharedSettings, now: Long): SharedSettings {
    val ja = json.encodeToJsonElement(SharedSettings.serializer(), before).jsonObject
    val jb = json.encodeToJsonElement(SharedSettings.serializer(), this).jsonObject
    val keys = (ja.keys + jb.keys).filter { it !in setOf("updatedAt", "changed") && ja[it] != jb[it] }
    return copy(updatedAt = now, changed = changed + keys.associateWith { now })
}

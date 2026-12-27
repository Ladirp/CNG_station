package cz.cng.stanice.data

import kotlinx.serialization.Serializable

@Serializable
data class Person(val id: String, val name: String, val defaultVehicleId: String? = null, val guest: Boolean = false)

@Serializable
data class Vehicle(val id: String, val name: String, val tankKg: Double)

enum class PriceMode { PER_M3, PER_KWH }

/** Settings shared by all phones. The newest [updatedAt] wins when phones are merged. */
@Serializable
data class SharedSettings(
    val updatedAt: Long = 0,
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
    val nominalM3PerHour: Double = 10.0,
    /** The hour meter shows minutes after the point (16526.30 = 16526 h 30 min). */
    val meterMinutes: Boolean = true,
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
    val pumpName: String = "MOL Mohelnice",
    val pumpPrice: Double? = 48.90,
    val averagePrice: Double? = 49.74,
    val pumpPriceDate: String = "20. 12. 2026",
    /** MapaPump station chosen for automatic prices. */
    val pumpStationId: Int? = null,
) {
    val pricePerM3: Double?
        get() = price?.let { if (priceMode == PriceMode.PER_M3) it else it * kwhPerM3 }

    /** Purchase price and service per kilogram, null until the price and yearly amount are known. */
    val stationCostPerKg: Double?
        get() {
            val kg = yearlyKg?.takeIf { it > 0 } ?: return null
            if (purchasePrice == null && serviceYearly == null) return null
            val perYear = (purchasePrice ?: 0.0) / lifetimeYears.coerceAtLeast(1.0) + (serviceYearly ?: 0.0)
            return perYear / kg
        }
}

/**
 * The compressor's hour meter shows hours and minutes: 16526.30 is 16526 h 30 min, not 16526.3 h.
 * Readings are stored exactly as the display shows them and converted only when calculating,
 * so nothing is converted twice, also when another phone still runs an older version.
 */
object HourMeter {
    /** Shared setting, kept here because sessions need it in their computed values. */
    @Volatile var minutes: Boolean = true

    fun toHours(reading: Double): Double {
        if (!minutes) return reading
        val whole = kotlin.math.floor(reading)
        return whole + Math.round((reading - whole) * 100) / 60.0
    }

    /** True when the part after the point cannot be minutes (60 to 99). */
    fun badMinutes(reading: Double): Boolean {
        if (!minutes) return false
        val whole = kotlin.math.floor(reading)
        return Math.round((reading - whole) * 100) >= 60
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
    /** What a guest paid. Fixed, so a later calibration does not change a settled amount. */
    val paidAmount: Double? = null,
    val note: String = "",
    /** Photo slot (hoursStart, hoursEnd, gasStart, gasEnd) to file name. */
    val photos: Map<String, String> = emptyMap(),
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
) {
    val hours: Double?
        get() = if (hoursStart != null && hoursEnd != null) (HourMeter.toHours(hoursEnd) - HourMeter.toHours(hoursStart)).takeIf { it > 0 } else null
    val gas: Double? get() = diff(gasStart, gasEnd)
    /** Clock time between the first and the last reading. */
    val clockHours: Double? get() = endedAt?.let { (it - startedAt) / 3_600_000.0 }?.takeIf { it > 0 }
    val running: Boolean get() = endedAt == null && !deleted

    private fun diff(a: Double?, b: Double?) = if (a != null && b != null && b > a) b - a else null
}

@Serializable
data class AppData(
    val version: Int = 1,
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

fun merge(a: AppData, b: AppData): AppData {
    val sessions = (a.sessions + b.sessions)
        .groupBy { it.id }
        .map { (_, versions) -> versions.maxBy { it.updatedAt } }
        .sortedWith(compareBy({ it.startedAt }, { it.id }))
    val (newer, older) = if (b.settings.updatedAt > a.settings.updatedAt) b.settings to a.settings else a.settings to b.settings
    return AppData(
        version = maxOf(a.version, b.version),
        // People and cars are only ever added, so one added on the other phone must not get lost.
        settings = newer.copy(
            people = newer.people + older.people.filter { p -> newer.people.none { it.id == p.id } },
            vehicles = newer.vehicles + older.vehicles.filter { v -> newer.vehicles.none { it.id == v.id } },
        ),
        sessions = sessions,
        pumpHistory = mergePumpHistory(a.pumpHistory, b.pumpHistory),
        service = (a.service + b.service).groupBy { it.id }.map { (_, v) -> v.maxBy { it.updatedAt } }.sortedWith(compareBy({ it.at }, { it.id })),
    )
}

package cz.cng.stanice.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val stamp = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

/** Semicolons and decimal commas so Czech Excel opens it directly. */
fun AppData.toCsv(): String {
    val cal = calibration()
    fun n(v: Double?, d: Int = 2) = v?.let { String.format(java.util.Locale.ROOT, "%.${d}f", it).replace('.', ',') } ?: ""
    fun t(v: Long?) = v?.let { stamp.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: ""
    fun q(v: String): String {
        // A leading = + - @ would be run as a formula by Excel.
        val safe = if (v.firstOrNull() in setOf('=', '+', '-', '@')) "'$v" else v
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
    val head = "Začátek;Konec;Kdo;Auto;Motohodiny od;Motohodiny do;Plynoměr od;Plynoměr do;m3;kg;kWh elektřiny;Z toho nízký tarif kWh;" +
        "Plyn Kč;Elektřina Kč;Podíl stanice Kč;Celkem Kč;Kč/kg;Způsob výpočtu;Kalibrační;Teplota °C;Tachometr km;Poznámka"
    val rows = finished.sortedBy { it.startedAt }.map { s ->
        val r = compute(s, settings, cal)
        listOf(
            t(s.startedAt), t(s.endedAt), q(person(s.personId)), q(vehicle(s.vehicleId)),
            n(s.hoursStart), n(s.hoursEnd), n(s.gasStart, 3), n(s.gasEnd, 3),
            n(r?.m3), n(r?.kg), n(r?.kwh), n(r?.let { it.kwh * it.lowShare }), n(r?.gasCost), n(r?.electricityCost), n(r?.stationCost), n(r?.fullCost),
            n(r?.fullCost?.let { it / r.kg }), q(r?.method?.label ?: ""), if (s.calibration) "ano" else "ne",
            n(s.temperature, 1), s.odometerKm?.toString() ?: "", q(s.note),
        ).joinToString(";")
    }
    return "\uFEFF" + (listOf(head) + rows).joinToString("\r\n") + "\r\n"
}

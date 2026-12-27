package cz.cng.stanice.ui

import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.Person
import cz.cng.stanice.data.Vehicle
import cz.cng.stanice.fmt

/** Cars the amount fits into, each with the person who usually drives it. Empty when it fits the chosen one. */
fun AppData.betterCars(vehicleId: String, kg: Double): List<Pair<Vehicle, Person?>> {
    val tank = settings.vehicles.find { it.id == vehicleId }?.tankKg ?: return emptyList()
    if (tank <= 0 || kg <= tank * 1.15) return emptyList()
    return settings.vehicles.filter { it.id != vehicleId && it.tankKg > 0 && kg <= it.tankKg * 1.15 }
        .map { v -> v to settings.people.find { it.defaultVehicleId == v.id && !it.guest } }
}

/** Warns that the amount does not fit and offers to move the refuelling to a car it fits into. */
@Composable
fun TankWarning(data: AppData, vehicleId: String, kg: Double, onMove: (Vehicle, Person?) -> Unit) {
    val tank = data.settings.vehicles.find { it.id == vehicleId }?.tankKg ?: return
    if (tank <= 0 || kg <= tank * 1.15) return
    val better = data.betterCars(vehicleId, kg)
    Notice(
        "${kg.fmt(1)} kg se do ${data.vehicle(vehicleId)} (${tank.fmt(1, 0)} kg) nevejde." +
            if (better.isEmpty()) " Zkontrolujte stavy měřičů." else " Nejspíš šlo o jiné auto:",
        warning = true,
    ) {
        better.forEach { (v, p) -> TextButton({ onMove(v, p) }) { Text("Uložit jako ${v.name}" + (p?.let { ", ${it.name}" } ?: "")) } }
    }
}

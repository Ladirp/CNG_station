package cz.cng.stanice.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.HourMeter
import cz.cng.stanice.data.Session
import cz.cng.stanice.data.Weather
import cz.cng.stanice.data.compute
import cz.cng.stanice.duration
import cz.cng.stanice.edit
import cz.cng.stanice.fmt
import cz.cng.stanice.num
import cz.cng.stanice.parseTime
import cz.cng.stanice.temp
import kotlinx.coroutines.launch
import java.util.UUID

/** An older refuelling written in afterwards, for example from photos or notes. */
@Composable
fun BackfillScreen(data: AppData, defaultPerson: String?, onSave: (Session) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var person by remember { mutableStateOf(data.settings.people.find { it.id == defaultPerson } ?: data.settings.people.first()) }
    var vehicle by remember { mutableStateOf(data.settings.vehicles.find { it.id == person.defaultVehicleId } ?: data.settings.vehicles.first()) }
    var start by remember { mutableStateOf("") }
    var h1 by remember { mutableStateOf("") }
    var h2 by remember { mutableStateOf("") }
    var g1 by remember { mutableStateOf("") }
    var g2 by remember { mutableStateOf("") }
    var temperature by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var calibration by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    val from = start.parseTime()?.takeIf { it <= System.currentTimeMillis() }
    val hs = h1.num()
    val he = h2.num()
    val gs = g1.num()
    val ge = g2.num()
    val run = if (hs != null && he != null) HourMeter.toHours(he) - HourMeter.toHours(hs) else null
    val problem = when {
        from == null -> "Zadejte začátek jako den.měsíc.rok hodina:minuta, třeba 27.9.2026 9:12."
        listOf(h1, h2, g1, g2).any { it.isNotBlank() && it.num() == null } -> "Některé číslo není platné."
        listOfNotNull(hs, he).any { HourMeter.badMinutes(it) } -> "U motohodin musí být za tečkou minuty 00 až 59."
        (hs == null || he == null) && (gs == null || ge == null) -> "Vyplňte motohodiny nebo plynoměr, začátek i konec."
        run != null && run <= 0 -> "Motohodiny na konci musí být vyšší než na začátku."
        gs != null && ge != null && ge <= gs -> "Plynoměr na konci musí ukazovat víc než na začátku."
        calibration && (run == null || gs == null || ge == null) -> "Kalibrace potřebuje motohodiny i plynoměr."
        temperature.isNotBlank() && temperature.temp() == null -> "Teplota není platná."
        else -> null
    }
    Scaffold(topBar = { BackBar("Zapsat starší plnění", onBack) }) { pad ->
        Column(Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Section("Kdo a kdy", icon = Icons.Filled.Person) {
                Choice(data.settings.people, person, { it.name }) { p ->
                    person = p
                    data.settings.vehicles.find { it.id == p.defaultVehicleId }?.let { vehicle = it }
                }
                Choice(data.settings.vehicles, vehicle, { it.name.substringBefore(' ') }) { vehicle = it }
                OutlinedTextField(
                    start, { start = it }, Modifier.fillMaxWidth(), label = { Text("Začátek plnění") }, singleLine = true,
                    supportingText = { Text("Například 27.9.2026 9:12, třeba podle času první fotky.") },
                )
            }
            Section("Měřiče", icon = Icons.Filled.Speed) {
                NumberField("Motohodiny na začátku", h1, { h1 = it }, hint = "Přesně z displeje, za tečkou minuty.")
                NumberField("Motohodiny na konci", h2, { h2 = it })
                run?.takeIf { it > 0 }?.let { Text("Chod ${it.duration()}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                NumberField("Plynoměr na začátku", g1, { g1 = it }, unit = "m³")
                NumberField("Plynoměr na konci", g2, { g2 = it }, unit = "m³")
                if (run != null && run > 0 && gs != null && ge != null && ge > gs) {
                    Text("Výkon ${((ge - gs) / run).fmt(2)} m³/h", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SwitchRow("Kalibrační plnění (na plynoměru byl jen kompresor)", calibration) { calibration = it }
            }
            Section("Doplňky", icon = Icons.Filled.History) {
                OutlinedTextField(
                    temperature, { v -> if (v.all { it.isDigit() || it in ",.-" }) temperature = v }, Modifier.fillMaxWidth(),
                    label = { Text("Venkovní teplota") }, suffix = { Text("°C") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text(if (data.settings.place != null) "Nechte prázdné a doplní se z archivu počasí." else "Nepovinné.") },
                )
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Poznámka") })
                Text(
                    "Ceny plynu a elektřiny se vezmou ze současného nastavení. Kdy se kompresor vypnul, se dopočítá z motohodin.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (problem == null) {
                val preview = Session("náhled", person.id, vehicle.id, from!!, from + 1, hoursStart = hs, hoursEnd = he, gasStart = gs, gasEnd = ge, calibration = calibration)
                data.compute(preview)?.let { r ->
                    Text("Natankováno asi ${r.kg.fmt(1)} kg (${r.m3.fmt(1)} m³)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TankWarning(data, vehicle.id, r.kg) { v, p ->
                        vehicle = v
                        p?.let { person = it }
                    }
                }
            }
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                {
                    saving = true
                    scope.launch {
                        val end = from!! + ((run ?: 0.0) * 3_600_000).toLong().coerceAtLeast(60_000)
                        val place = data.settings.place
                        val t = temperature.temp() ?: place?.let { Weather.temperature(it, from, end) }
                        onSave(
                            Session(
                                UUID.randomUUID().toString(), person.id, vehicle.id, from, end,
                                hoursStart = hs, hoursEnd = he, gasStart = gs, gasEnd = ge, calibration = calibration,
                                temperature = t, note = listOf("Zapsáno zpětně", note.trim()).filter { it.isNotBlank() }.joinToString(". "),
                            ),
                        )
                    }
                },
                Modifier.fillMaxWidth().height(56.dp), enabled = problem == null && !saving,
            ) { Text("Uložit plnění") }
        }
    }
}

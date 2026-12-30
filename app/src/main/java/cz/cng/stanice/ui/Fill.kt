package cz.cng.stanice.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.MeterKind
import cz.cng.stanice.data.Ocr
import cz.cng.stanice.data.Person
import cz.cng.stanice.data.Repo
import cz.cng.stanice.data.Session
import cz.cng.stanice.data.Vehicle
import cz.cng.stanice.data.Weather
import cz.cng.stanice.data.HourMeter
import cz.cng.stanice.duration
import cz.cng.stanice.celsius
import cz.cng.stanice.data.pumpPrice
import cz.cng.stanice.temp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.input.KeyboardType
import cz.cng.stanice.edit
import cz.cng.stanice.fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun <T> Choice(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    // More than four names would not fit into one row.
    if (options.size > 4) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, { Text(label(o)) }) }
        }
        return
    }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(o == selected, { onSelect(o) }, SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(label(o), maxLines = 1)
            }
        }
    }
}

/** Start ([session] null) or end of a refuelling. */
@Composable
fun FillScreen(repo: Repo, data: AppData, session: Session?, defaultPerson: String?, onDone: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ending = session != null
    val end = if (ending) "End" else "Start"
    val word = if (ending) "na konci" else "na začátku"
    // At the start the meters still show what they showed at the end of the last refuelling.
    val hours = remember { MeterState(MeterKind.HOURS, "hours$end", "Motohodiny $word", if (ending) "" else data.lastHours.edit(), prefilled = !ending && data.lastHours != null) }
    val gas = remember { MeterState(MeterKind.GAS, "gas$end", "Plynoměr $word (nepovinné)", if (ending) "" else data.lastGas.edit(), prefilled = !ending && data.lastGas != null) }
    var person by remember {
        mutableStateOf(data.settings.people.find { it.id == (session?.personId ?: defaultPerson) } ?: data.settings.people.first())
    }
    var vehicle by remember {
        mutableStateOf(data.settings.vehicles.find { it.id == (session?.vehicleId ?: person.defaultVehicleId) } ?: data.settings.vehicles.first())
    }
    var calibration by remember { mutableStateOf(session?.calibration ?: false) }
    var atStop by remember { mutableStateOf(false) }
    var odometer by remember { mutableStateOf("") }
    val place = data.settings.place
    // Fetched while the form is open, so saving does not wait for it. Missing ones are filled in later.
    val temperature by androidx.compose.runtime.produceState<Double?>(session?.temperature, ending, place) {
        if (ending && place != null && value == null) value = Weather.temperature(place, session!!.startedAt, System.currentTimeMillis())
    }
    var note by remember { mutableStateOf(session?.note ?: "") }
    var camera by remember { mutableStateOf<MeterState?>(null) }
    var saving by remember { mutableStateOf(false) }
    // Before a new refuelling, fetch what the other phone saved, so the suggested start values are the latest.
    var syncInfo by remember { mutableStateOf<String?>(if (ending) null else "Načítám nejnovější stav z GitHubu…") }
    if (!ending) {
        LaunchedEffect(Unit) {
            syncInfo = repo.syncNow()?.let { "Nepodařilo se ověřit na GitHubu ($it)." } ?: "Stav ověřen na GitHubu."
        }
        LaunchedEffect(data.lastHours, data.lastGas) {
            hours.suggest(data.lastHours.edit())
            gas.suggest(data.lastGas.edit())
        }
    }
    val lastHours = if (ending) session!!.hoursStart ?: data.lastHours else data.lastHours
    val lastGas = if (ending) session!!.gasStart ?: data.lastGas else data.lastGas

    camera?.let { target ->
        CameraScreen(
            target.title.substringBefore(" ("), target.kind, if (target === hours) lastHours else lastGas,
            onShot = shot@{ shot, live ->
                camera = null
                target.shot = shot
                target.candidates = emptyList()
                if (live != null) {
                    // Already read from the live picture and confirmed by the user.
                    target.text = live.edit()
                    target.failed = false
                    return@shot
                }
                target.reading = true
                target.failed = false
                scope.launch {
                    val last = if (target === hours) lastHours else lastGas
                    val found = try {
                        Ocr.read(shot.digits, target.kind, last)
                    } catch (e: Exception) {
                        emptyList()
                    }
                    target.candidates = found
                    target.failed = found.isEmpty()
                    found.firstOrNull()?.let {
                        target.text = it.edit()
                        buzz(context)
                    }
                    target.reading = false
                }
            },
            onClose = { camera = null },
        )
        return
    }

    BackHandler(onBack = onBack)
    val problem = when {
        hours.text.isNotBlank() && hours.value == null -> "Motohodiny nejsou platné číslo."
        gas.text.isNotBlank() && gas.value == null -> "Stav plynoměru není platné číslo."
        hours.value == null && gas.value == null -> "Zadejte motohodiny nebo stav plynoměru."
        hours.value != null && HourMeter.badMinutes(hours.value!!) ->
            "Za tečkou musí být minuty 00 až 59. Pokud displej ukazuje setiny hodiny, přepněte to v Nastavení → Kalibrace."
        ending && hours.value != null && session!!.hoursStart != null && hours.value!! <= session.hoursStart ->
            "Motohodiny musí být vyšší než na začátku (${session.hoursStart.fmt(2, 0)})."
        ending && gas.value != null && session!!.gasStart != null && gas.value!! <= session.gasStart ->
            "Plynoměr musí ukazovat víc než na začátku (${session.gasStart.fmt(3, 0)})."
        ending && !(hours.value != null && session!!.hoursStart != null) && !(gas.value != null && session!!.gasStart != null) ->
            "Vyplňte stejný měřič jako na začátku."
        calibration && (gas.value == null || hours.value == null) -> "Kalibrace potřebuje motohodiny i plynoměr."
        else -> null
    }
    Scaffold(topBar = { BackBar(if (ending) "Ukončit plnění" else "Začít plnění", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!ending) {
                WhoSection(data, person, vehicle, { p ->
                    person = p
                    data.settings.vehicles.find { it.id == p.defaultVehicleId }?.let { vehicle = it }
                }, { vehicle = it })
            }
            syncInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            MeterInput(hours, lastHours) { camera = hours }
            if (!ending && lastHours != null && hours.value != null && hours.value!! != lastHours) {
                Notice(
                    if (hours.value!! < lastHours) "Číslo je nižší než poslední známý stav ${lastHours.fmt(2, 0)} h. Zkontrolujte ho."
                    else "Motohodiny nesedí s koncem posledního plnění (${lastHours.fmt(2, 2)}): kompresor běžel o ${(HourMeter.toHours(hours.value!!) - HourMeter.toHours(lastHours)).duration()} víc. Chybí zápis plnění, nebo plnil někdo jiný.",
                    warning = true,
                )
            }
            MeterInput(gas, lastGas) { camera = gas }
            if (!ending || session!!.gasStart != null) {
                Section {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(calibration, { calibration = it })
                        Column {
                            Text("Kalibrační plnění")
                            Text(
                                "Jen když během plnění neběží kotel ani jiný spotřebič na plyn. Z plynoměru se pak určí výkon kompresoru.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (ending) {
                Section("Doplňky (nepovinné)") {
                    Text(
                        when {
                            place == null -> "Venkovní teplota se doplní sama, až v nastavení zadáte obec."
                            temperature != null -> "Venkovní teplota ${temperature!!.celsius()} (${place.name})"
                            else -> "Venkovní teplota se doplní sama podle obce ${place.name}."
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NumberField("Tachometr auta", odometer, { odometer = it.filter(Char::isDigit).take(7) }, unit = "km", integer = true,
                        hint = "Z tachometru se počítá spotřeba na 100 km.")
                    OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Poznámka") })
                }
            }
            if (ending) {
                Section {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(atStop, { atStop = it })
                        Column {
                            Text("Odečítám hned po vypnutí kompresoru")
                            Text(
                                if (atStop) "Doba plnění se použije pro kalibraci času."
                                else "Nevadí. Kdy se kompresor vypnul, se dopočítá z času startu a motohodin.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = {
                    saving = true
                    scope.launch {
                        val id = session?.id ?: UUID.randomUUID().toString()
                        val photos = withContext(Dispatchers.IO) { storePhotos(repo, id, listOf(hours, gas)) }
                        // The photo says when it happened, the button may be pressed later.
                        val times = listOfNotNull(hours.shot?.takenAt, gas.shot?.takenAt)
                        val now = System.currentTimeMillis()
                        val start = times.minOrNull() ?: now
                        val stop = (times.maxOrNull() ?: now).takeIf { it > (session?.startedAt ?: 0) } ?: now
                        repo.save(
                            if (session == null) {
                                Session(id, person.id, vehicle.id, start, hoursStart = hours.value, gasStart = gas.value, calibration = calibration, photos = photos)
                            } else {
                                session.copy(
                                    endedAt = stop, readAtStop = atStop, hoursEnd = hours.value, gasEnd = gas.value, calibration = calibration,
                                    odometerKm = odometer.toIntOrNull(), temperature = temperature, temperatureSpan = null, note = note.trim(), photos = session.photos + photos,
                                    pricePerM3 = data.settings.pricePerM3, electricityPrice = data.settings.electricityPrice,
                                    electricityPriceLow = data.settings.electricityPriceLow, lowHours = data.settings.lowHours,
                                    pumpPrice = data.pumpPrice,
                                )
                            },
                        )
                        onDone(id)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                enabled = problem == null && !saving && !hours.reading && !gas.reading,
            ) { Text(if (ending) "Uložit a spočítat" else "Spustit plnění") }
        }
    }
}

@Composable
private fun WhoSection(data: AppData, person: Person, vehicle: Vehicle, onPerson: (Person) -> Unit, onVehicle: (Vehicle) -> Unit) {
    Section("Kdo tankuje", icon = Icons.Filled.Person) {
        Choice(data.settings.people, person, { it.name }, onPerson)
        data.settings.vehicles.forEach { v ->
            val on = v == vehicle
            val c = MaterialTheme.colorScheme
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(if (on) c.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .border(1.dp, if (on) c.primary else c.outlineVariant, MaterialTheme.shapes.medium)
                    .selectable(on, role = Role.RadioButton) { onVehicle(v) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Filled.DirectionsCar, null, tint = if (on) c.primary else c.onSurfaceVariant)
                Text(v.name, Modifier.weight(1f))
                if (on) Icon(Icons.Filled.Check, null, tint = c.primary)
            }
        }
    }
}

private fun storePhotos(repo: Repo, id: String, meters: List<MeterState>): Map<String, String> =
    meters.filter { it.shot != null }.associate {
        val name = "${id.take(8)}-${it.slot}-${System.currentTimeMillis()}.jpg"
        savePhoto(repo.photoDir, name, it.shot!!.full)
        it.slot to name
    }

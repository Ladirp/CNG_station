package cz.cng.stanice.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.GitHub
import cz.cng.stanice.data.Method
import cz.cng.stanice.data.Repo
import cz.cng.stanice.data.Result
import cz.cng.stanice.data.Session
import cz.cng.stanice.data.calibration
import cz.cng.stanice.data.compute
import cz.cng.stanice.dateTime
import cz.cng.stanice.celsius
import cz.cng.stanice.duration
import cz.cng.stanice.temp
import cz.cng.stanice.edit
import cz.cng.stanice.editTime
import cz.cng.stanice.parseTime
import cz.cng.stanice.time
import cz.cng.stanice.fmt
import cz.cng.stanice.kc
import cz.cng.stanice.num
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun DetailScreen(repo: Repo?, data: AppData, s: Session, onSave: (Session) -> Unit, onBack: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    val r = data.compute(s)
    Scaffold(topBar = {
        BackBar("${data.person(s.personId)} · ${data.vehicle(s.vehicleId)}", onBack) {
            IconButton({ deleting = true }) { Icon(Icons.Outlined.Delete, "Smazat záznam") }
        }
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (r != null && data.isGuest(s)) GuestCard(data, s, r, onSave)
            if (r != null) TankWarning(data, s.vehicleId, r.kg) { v, p -> onSave(s.copy(vehicleId = v.id, personId = p?.id ?: s.personId)) }
            if (r != null) ResultCard(data, s, r)
            if (r != null) CostDetail(data, r)
            Section("Měřiče", icon = Icons.Filled.Speed) {
                ValueRow("Začátek", s.startedAt.dateTime())
                s.endedAt?.let { ValueRow("Konec", it.dateTime()) }
                ValueRow("Motohodiny (displej)", "${s.hoursStart?.fmt(2, 2) ?: "—"} → ${s.hoursEnd?.fmt(2, 2) ?: "—"}")
                ValueRow("Plynoměr", "${s.gasStart?.fmt(3, 0) ?: "—"} → ${s.gasEnd?.fmt(3, 0) ?: "—"} m³")
                ValueRow("Kalibrační plnění", if (s.calibration) "ano" else "ne")
        if (s.endedAt != null) ValueRow("Odečet hned po vypnutí", if (s.readAtStop) "ano" else "ne")
        s.temperature?.let { ValueRow("Venkovní teplota", it.celsius()) }
                s.odometerKm?.let { ValueRow("Tachometr", "$it km") }
                if (s.note.isNotBlank()) Text(s.note)
                OutlinedButton({ editing = true }, Modifier.fillMaxWidth()) { Text("Opravit hodnoty") }
            }
            if (repo != null) s.photos.toSortedMap().forEach { (slot, name) -> Photo(repo, slot, name) }
        }
    }
    if (editing) EditDialog(data, s, { editing = false }) { onSave(it); editing = false }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Smazat tento záznam?") },
            text = { Text("Zmizí z přehledů ve všech telefonech.") },
            confirmButton = { TextButton({ onSave(s.copy(deleted = true)); onBack() }) { Text("Smazat") } },
            dismissButton = { TextButton({ deleting = false }) { Text("Zrušit") } },
        )
    }
}

@Composable
private fun GuestCard(data: AppData, s: Session, r: Result, onSave: (Session) -> Unit) {
    val context = LocalContext.current
    val set = data.settings
    Section(if (s.paidAmount != null) "Zaplaceno" else "K zaplacení", icon = if (s.paidAmount != null) Icons.Filled.CheckCircle else Icons.Filled.Payments) {
        val full = r.fullCost
        if (full == null) {
            Text("Nejdřív zadejte v nastavení cenu plynu.")
            return@Section
        }
        val amount = s.paidAmount ?: full.roundToInt().toDouble()
        Text(amount.kc(), style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
        Text("${r.kg.fmt(2)} kg CNG, ${(full / r.kg).kc(2)} za kg", color = MaterialTheme.colorScheme.onSurfaceVariant)
        val missing = listOfNotNull(
            "cena elektřiny".takeIf { r.electricityCost == null },
            "podíl stanice".takeIf { set.stationCostPerKg == null },
        )
        if (missing.isNotEmpty()) Notice("V částce není: ${missing.joinToString(", ")}. Doplníte v nastavení.", warning = true)
        if (r.method == Method.ESTIMATE) Notice("Množství je odhad, stanice ještě není zkalibrovaná.", warning = true)
        if (s.paidAmount == null) {
            Button({ onSave(s.copy(paidAmount = amount)) }, Modifier.fillMaxWidth()) { Text("Označit jako zaplacené") }
            OutlinedButton({
                val text = "Tankování CNG ${s.startedAt.dateTime()}: ${r.kg.fmt(2)} kg, k zaplacení ${amount.kc()}."
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Poslat částku"))
            }, Modifier.fillMaxWidth()) { Text("Poslat částku") }
        } else {
            TextButton({ onSave(s.copy(paidAmount = null)) }) { Text("Zrušit označení zaplaceno") }
        }
    }
}

@Composable
private fun ResultCard(data: AppData, s: Session, r: Result) {
    Section("Natankováno", icon = Icons.Filled.LocalGasStation) {
        Text("${r.kg.fmt(2)} kg", style = MaterialTheme.typography.displaySmall)
        ValueRow("Objem plynu", "${r.m3.fmt(2)} m³")
        s.hours?.let { ValueRow("Chod podle motohodin", it.duration()) }
        s.clockHours?.let { ValueRow("Doba mezi odečty", it.duration()) }
        s.hours?.let { h ->
            val stop = s.startedAt + (h * (data.calibration()?.clockFactor ?: 1.0) * 3_600_000).toLong()
            ValueRow("Kompresor se vypnul asi v", stop.time())
        }
        ValueRow("Určení množství", r.method.label)
    }
}

@Composable
private fun CostDetail(data: AppData, r: Result) {
    Section("Náklady", icon = Icons.Filled.Payments) {
        ValueRow("Plyn", r.gasCost?.kc(2) ?: "chybí cena")
        ValueRow("Elektřina (${r.kwh.fmt(1)} kWh)", r.electricityCost?.kc(2) ?: "chybí cena")
        if (r.electricityCost != null) {
            val low = (r.lowShare * 100).roundToInt()
            ValueRow("   v nízkém / vysokém tarifu", "$low % / ${100 - low} %")
        }
        ValueRow("Podíl stanice a servisu", r.stationCost?.kc(2) ?: "není zadán")
        r.fullCost?.let { full ->
            ValueRow("Celkem", full.kc(2), strong = true)
            ValueRow("Cena za 1 kg", (full / r.kg).kc(2), strong = true)
            r.pumpCost?.let { ValueRow("Stejné množství u pumpy ${data.settings.pumpName}", it.kc(2)) }
        }
    }
}

@Composable
private fun Photo(repo: Repo, slot: String, name: String) {
    val label = when (slot) {
        "hoursStart" -> "Motohodiny na začátku"
        "hoursEnd" -> "Motohodiny na konci"
        "gasStart" -> "Plynoměr na začátku"
        else -> "Plynoměr na konci"
    }
    val image by produceState<android.graphics.Bitmap?>(null, name) {
        value = withContext(Dispatchers.IO) {
            // Names come from the shared backup, so only plain file names are accepted.
            if (!Regex("[A-Za-z0-9-]+\\.jpg").matches(name)) return@withContext null
            val file = File(repo.photoDir, name)
            if (!file.exists()) {
                try {
                    repo.token()?.let { GitHub(repo.local.value.dataRepo, it).read("photos/$name") }?.let(file::writeBytes)
                } catch (e: Exception) {
                    return@withContext null
                }
            }
            BitmapFactory.decodeFile(file.path)
        }
    }
    Section(label) {
        image?.let { Image(it.asImageBitmap(), label, Modifier.fillMaxWidth()) }
            ?: Text("Fotka je v druhém telefonu nebo v záloze.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EditDialog(data: AppData, s: Session, onDismiss: () -> Unit, onSave: (Session) -> Unit) {
    var person by remember { mutableStateOf(s.personId) }
    var vehicle by remember { mutableStateOf(s.vehicleId) }
    var h1 by remember { mutableStateOf(s.hoursStart.edit()) }
    var h2 by remember { mutableStateOf(s.hoursEnd.edit()) }
    var g1 by remember { mutableStateOf(s.gasStart.edit()) }
    var g2 by remember { mutableStateOf(s.gasEnd.edit()) }
    var km by remember { mutableStateOf(s.odometerKm?.toString() ?: "") }
    var note by remember { mutableStateOf(s.note) }
    var from by remember { mutableStateOf(s.startedAt.editTime()) }
    var to by remember { mutableStateOf(s.endedAt?.editTime() ?: "") }
    var temp by remember { mutableStateOf(s.temperature.edit()) }
    var cal by remember { mutableStateOf(s.calibration) }
    var atStop by remember { mutableStateOf(s.readAtStop) }
    // Unchanged text keeps the exact time including seconds.
    val start = if (from == s.startedAt.editTime()) s.startedAt else from.parseTime()
    val end = if (to == s.endedAt?.editTime()) s.endedAt else to.parseTime()
    val timesOk = start != null && (s.endedAt == null || (end != null && end >= start))
    val valid = timesOk && (temp.isBlank() || temp.temp() != null) && listOf(h1, h2, g1, g2).all { it.isBlank() || it.num() != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Opravit hodnoty") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(data.settings.people.map { it.id }, person, { data.person(it) }) { person = it }
                Choice(data.settings.vehicles.map { it.id }, vehicle, { data.vehicle(it).substringBefore(' ') }) { vehicle = it }
                OutlinedTextField(from, { from = it }, label = { Text("Začátek") }, singleLine = true, isError = start == null)
                if (s.endedAt != null) {
                    OutlinedTextField(to, { to = it }, label = { Text("Konec") }, singleLine = true, isError = !timesOk,
                        supportingText = { Text("Podle času se určí tarif elektřiny.") })
                }
                NumberField("Motohodiny na začátku", h1, { h1 = it }, unit = "h")
                NumberField("Motohodiny na konci", h2, { h2 = it }, unit = "h")
                NumberField("Plynoměr na začátku", g1, { g1 = it }, unit = "m³")
                NumberField("Plynoměr na konci", g2, { g2 = it }, unit = "m³")
                NumberField("Tachometr", km, { km = it.filter(Char::isDigit).take(7) }, unit = "km", integer = true)
                OutlinedTextField(temp, { temp = it }, label = { Text("Venkovní teplota °C") }, singleLine = true, isError = temp.isNotBlank() && temp.temp() == null)
                OutlinedTextField(note, { note = it }, label = { Text("Poznámka") })
                SwitchRow("Kalibrační plnění (jen kompresor na plynoměru)", cal) { cal = it }
                if (s.endedAt != null) SwitchRow("Odečet hned po vypnutí", atStop) { atStop = it }
            }
        },
        confirmButton = {
            TextButton(
                {
                    onSave(
                        s.copy(
                            personId = person, vehicleId = vehicle, startedAt = start!!, endedAt = if (s.endedAt == null) null else end,
                            hoursStart = h1.num(), hoursEnd = h2.num(), gasStart = g1.num(), gasEnd = g2.num(),
                            odometerKm = km.toIntOrNull(), note = note.trim(), calibration = cal, readAtStop = atStop, temperature = temp.temp(),
                        ),
                    )
                },
                enabled = valid,
            ) { Text("Uložit") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}

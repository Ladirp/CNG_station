package cz.cng.stanice.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.ServiceItem
import cz.cng.stanice.data.ServiceRecord
import cz.cng.stanice.data.ServiceState
import cz.cng.stanice.data.ServiceStatus
import cz.cng.stanice.data.SharedSettings
import cz.cng.stanice.data.serviceStatus
import cz.cng.stanice.edit
import cz.cng.stanice.fmt
import cz.cng.stanice.kc
import cz.cng.stanice.num
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

private val dayFormat = DateTimeFormatter.ofPattern("d.M.yyyy")
private fun Long.day(): String = dayFormat.format(Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()))
private fun String.day(): Long? = try {
    LocalDate.parse(replace(" ", ""), dayFormat).takeIf { it <= LocalDate.now() }?.atTime(12, 0)?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
} catch (e: DateTimeParseException) {
    null
}

private fun days(n: Long) = when {
    n >= 60 -> "${n / 30} měsíců"
    n in 2..4 -> "$n dny"
    n == 1L -> "1 den"
    else -> "$n dní"
}

fun ServiceStatus.text(): String {
    val h = hoursLeft?.let { if (it > 0) "za ${it.fmt(0)} h" else "o ${(-it).fmt(0)} h překročeno" }
    val d = daysLeft?.let { if (it > 0) "za ${days(it)}" else "o ${days(-it)} překročeno" }
    return listOfNotNull(h, d).joinToString(" nebo ").ifEmpty { "Zadejte, kdy se to dělalo naposledy" }
}

@Composable
fun ServiceScreen(data: AppData, onRecord: (List<ServiceRecord>) -> Unit, onSettings: (SharedSettings) -> Unit, onBack: () -> Unit) {
    var open by remember { mutableStateOf<ServiceItem?>(null) }
    var baseline by remember { mutableStateOf(false) }
    val list = data.serviceStatus()
    val unknown = list.filter { it.state == ServiceState.UNKNOWN }
    BackHandler(onBack = onBack)
    Scaffold(topBar = { BackBar("Servis kompresoru", onBack) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Notice("Údržbu má podle výrobce dělat jen servis nebo kvalifikovaná osoba: kompresor vypnutý ze zásuvky, vychladlý a bez tlaku.")
            if (unknown.isNotEmpty()) {
                Section("Začněte tady", icon = Icons.Filled.History) {
                    Text("U ${unknown.size} úkonů ještě není zapsané, kdy se dělaly naposledy. Bez toho je aplikace neumí hlídat.")
                    OutlinedButton({ baseline = true }, Modifier.fillMaxWidth()) { Text("Zapsat všechny najednou") }
                }
            }
            Group("Je čas", list.filter { it.state == ServiceState.DUE }) { open = it }
            Group("Blíží se", list.filter { it.state == ServiceState.SOON }) { open = it }
            Group("V pořádku", list.filter { it.state == ServiceState.OK }) { open = it }
            Group("Chybí poslední provedení", unknown) { open = it }
            val done = data.service.filter { !it.deleted }.sortedByDescending { it.at }.take(20)
            if (done.isNotEmpty()) {
                Section("Provedeno", icon = Icons.Filled.CheckCircle) {
                    done.forEach { r ->
                        ValueRow(data.settings.serviceItems.find { it.id == r.itemId }?.name ?: r.itemId, r.at.day())
                        Text(
                            listOfNotNull("${r.meter.fmt(1, 0)} h", r.cost?.kc(), r.note.ifBlank { null }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton({ onRecord(listOf(r.copy(deleted = true))) }) { Text("Smazat zápis") }
                    }
                }
            }
            Text(
                "Intervaly jsou z návodu výrobce pro Coltri MCH-10-14 CNG, ten je uvádí jako orientační. Čísla dílů jsou z katalogu z dubna 2015, před objednáním je ověřte u prodejce. První výměna oleje u nového kompresoru patří po 50 hodinách.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    open?.let { item ->
        RecordDialog(item.name, data.lastHours, item, { open = null }, { changed ->
            onSettings(data.settings.copy(serviceItems = data.settings.serviceItems.map { if (it.id == changed.id) changed else it }))
        }) { at, meter, cost, note ->
            onRecord(listOf(ServiceRecord(UUID.randomUUID().toString(), item.id, at, meter, cost, note)))
            open = null
        }
    }
    if (baseline) {
        RecordDialog("Zapsat ${unknown.size} úkonů najednou", data.lastHours, null, { baseline = false }, {}) { at, meter, _, note ->
            onRecord(unknown.map { ServiceRecord(UUID.randomUUID().toString(), it.item.id, at, meter, null, note) })
            baseline = false
        }
    }
}

@Composable
private fun Group(title: String, list: List<ServiceStatus>, onOpen: (ServiceItem) -> Unit) {
    if (list.isEmpty()) return
    val warn = list.first().state == ServiceState.DUE || list.first().state == ServiceState.SOON
    Section(title, icon = if (warn) Icons.Filled.Warning else Icons.Filled.Build) {
        list.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().clickable { onOpen(s.item) }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.item.name, style = MaterialTheme.typography.bodyLarge)
                Text(s.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.last != null) {
                    LinearProgressIndicator(
                        { (1 - s.left).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp),
                        color = if (warn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary, drawStopIndicator = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordDialog(
    title: String,
    lastMeter: Double?,
    item: ServiceItem?,
    onClose: () -> Unit,
    onInterval: (ServiceItem) -> Unit,
    onSave: (Long, Double, Double?, String) -> Unit,
) {
    var date by remember { mutableStateOf(System.currentTimeMillis().day()) }
    var meter by remember { mutableStateOf(lastMeter.edit()) }
    var cost by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var intervals by remember { mutableStateOf(false) }
    var hours by remember { mutableStateOf(item?.hours.edit()) }
    var years by remember { mutableStateOf(item?.years.edit()) }
    val at = date.day()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (intervals) {
                    Text("Interval podle vašeho manuálu. Prázdné pole se nehlídá.")
                    NumberField("Po kolika motohodinách", hours, { hours = it }, unit = "h")
                    NumberField("Po kolika letech", years, { years = it }, unit = "let")
                } else {
                    if (!item?.parts.isNullOrBlank()) Notice("Díly: ${item!!.parts}")
                    OutlinedTextField(date, { date = it }, label = { Text("Kdy naposledy provedeno") }, singleLine = true, isError = at == null)
                    NumberField("Stav motohodin při provedení", meter, { meter = it }, unit = "h", hint = "U nové stanice zadejte 0.")
                    if (item != null) NumberField("Cena", cost, { cost = it }, unit = "Kč", hint = "Nepovinné, odečte se z úspory stanice.")
                    OutlinedTextField(note, { note = it }, label = { Text("Poznámka") })
                    if (item != null) TextButton({ intervals = true }) { Text("Změnit interval") }
                }
            }
        },
        confirmButton = {
            if (intervals) {
                TextButton({
                    onInterval(item!!.copy(hours = hours.num()?.takeIf { it > 0 }, years = years.num()?.takeIf { it > 0 }))
                    onClose()
                }, enabled = hours.num() != null || years.num() != null) { Text("Uložit interval") }
            } else {
                TextButton({ onSave(at!!, meter.num()!!, cost.num(), note.trim()) }, enabled = at != null && meter.num() != null) { Text("Zapsat") }
            }
        },
        dismissButton = { TextButton(onClose) { Text("Zrušit") } },
    )
}

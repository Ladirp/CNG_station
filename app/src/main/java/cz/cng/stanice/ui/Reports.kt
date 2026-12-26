package cz.cng.stanice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.Period
import cz.cng.stanice.data.PeriodKind
import cz.cng.stanice.data.consumption
import cz.cng.stanice.data.byTemperature
import cz.cng.stanice.data.totals
import cz.cng.stanice.duration
import cz.cng.stanice.fmt
import cz.cng.stanice.kc
import java.time.LocalDate

@Composable
fun ReportsScreen(data: AppData, onExport: () -> Unit, modifier: Modifier = Modifier, today: LocalDate = LocalDate.now()) {
    var kind by rememberSaveable { mutableStateOf(PeriodKind.MONTH) }
    var offset by rememberSaveable { mutableStateOf(0L) }
    var person by rememberSaveable { mutableStateOf("") }
    val period = Period.of(kind, today).shift(offset)
    val t = data.totals(period) { person.isEmpty() || it.personId == person }
    val people = data.settings.people
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Choice(PeriodKind.entries, kind, { it.label }) { kind = it; offset = 0 }
        Choice(listOf("") + people.map { it.id }, person, { id -> if (id.isEmpty()) "Vše" else data.person(id) }) { person = it }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ offset-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí období") }
            Text(period.title, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            IconButton({ offset++ }, enabled = offset < 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další období") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Natankováno", "${t.kg.fmt(1)} kg", Modifier.weight(1f), Icons.Filled.LocalGasStation)
            Stat("Skutečná cena 1 kg", t.fullPerKg?.kc(2) ?: "—", Modifier.weight(1f), Icons.Filled.Payments)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Objem", "${t.m3.fmt(1)} m³", Modifier.weight(1f), Icons.Filled.Speed)
            Stat("Chod (${t.count}× plnění)", "${t.hours.fmt(1)} h", Modifier.weight(1f), Icons.Filled.Timer)
        }
        Section("Natankované kg", icon = Icons.Filled.BarChart) {
            val shown = if (person.isEmpty()) people.map { it.id } else listOf(person)
            StackedBars(data, (5 downTo 0).map { period.shift(-it.toLong()) }, shown)
        }
        Section("Náklady", icon = Icons.Filled.Payments) {
            ValueRow("Plyn", t.gasCost.kc())
            ValueRow("Elektřina (${t.kwh.fmt(0)} kWh)", t.electricityCost.kc())
            if (t.lowKwh > 0) ValueRow("   z toho v nízkém tarifu", "${t.lowKwh.fmt(0)} kWh")
            ValueRow("Podíl stanice a servisu", t.stationCost.kc())
            ValueRow("Celkem", t.fullCost.kc(), strong = true)
            if (t.pricedKg > 0 && t.pumpCost > 0) {
                ValueRow("Stejné množství u pumpy", t.pumpCost.kc())
                ValueRow(if (t.fullSaving >= 0) "Ušetřeno" else "Dráž než u pumpy o", kotlin.math.abs(t.fullSaving).kc(), strong = true)
            }
            if (t.withoutPrice > 0) Text("Bez ceny plynu, nezapočteno: ${t.withoutPrice}×", style = MaterialTheme.typography.bodySmall)
        }
        if (person.isEmpty()) {
            Section("Kdo kolik tankoval", icon = Icons.Filled.People) {
                people.forEach { p ->
                    val x = data.totals(period) { it.personId == p.id }
                    ValueRow(p.name, "${x.kg.fmt(1)} kg · ${x.fullCost.kc()} · ${x.count}×")
                }
            }
        }
        Section("Podle auta", icon = Icons.Filled.DirectionsCar) {
            data.settings.vehicles.forEach { v ->
                val x = data.totals(period) { it.vehicleId == v.id && (person.isEmpty() || it.personId == person) }
                ValueRow(v.name, "${x.kg.fmt(1)} kg · ${x.fullCost.kc()}")
                data.consumption(v.id)?.let { ValueRow("   průměrná spotřeba CNG", "${it.fmt(2)} kg / 100 km") }
            }
        }
        PumpHistorySection(data)
        val bands = data.byTemperature()
        if (bands.isNotEmpty()) {
            Section("Plnění podle venkovní teploty", icon = Icons.Filled.Thermostat) {
                bands.forEach { b ->
                    ValueRow("${b.label} (${b.count}×)", "${b.kg.fmt(1)} kg" + (b.runHours?.let { " · ${it.duration()}" } ?: ""))
                    b.m3PerHour?.let { Text("   výkon podle kalibrace ${it.fmt(2)} m³/h", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Text("Průměr na jedno plnění, bez hostů.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedButton(onExport, Modifier.fillMaxWidth()) { Text("Exportovat do Excelu (CSV)") }
    }
}

/** Columns split by person. Tapping a column shows its exact values. */
@Composable
private fun StackedBars(data: AppData, periods: List<Period>, personIds: List<String>) {
    val colors = seriesColors()
    val all = data.settings.people.map { it.id }
    val values = remember(data, periods, personIds) { periods.map { p -> personIds.map { id -> data.totals(p) { it.personId == id }.kg } } }
    var selected by remember(periods) { mutableStateOf(periods.lastIndex) }
    val max = values.maxOf { it.sum() }
    if (max <= 0) {
        Text("V zobrazených obdobích není žádné tankování.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val line = MaterialTheme.colorScheme.outlineVariant
    Text(
        "${periods[selected].title}: ${values[selected].sum().fmt(1)} kg",
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
    )
    Row(Modifier.fillMaxWidth().height(170.dp)) {
        periods.forEachIndexed { i, p ->
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable { selected = i }
                    .semantics { contentDescription = "${p.title}: ${values[i].sum().fmt(1)} kg" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.weight(1f).fillMaxWidth()) {
                    val w = 24.dp.toPx().coerceAtMost(size.width * 0.6f)
                    val x = (size.width - w) / 2
                    val gap = 2.dp.toPx()
                    val parts = values[i].withIndex().filter { it.value > 0 }
                    var y = size.height
                    parts.forEachIndexed { n, (k, v) ->
                        val h = (v / max * size.height).toFloat()
                        val top = y - h + if (n < parts.lastIndex) gap else 0f
                        val r = if (n == parts.lastIndex) CornerRadius(4.dp.toPx()) else CornerRadius.Zero
                        val color = colors[all.indexOf(personIds[k]).coerceAtLeast(0) % colors.size]
                        drawPath(
                            Path().apply { addRoundRect(RoundRect(Rect(x, minOf(top, y - 1), x + w, y), topLeft = r, topRight = r)) },
                            if (i == selected) color else color.copy(alpha = 0.6f),
                        )
                        y -= h
                    }
                    drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                }
                Text(
                    p.shortTitle, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (i == selected) FontWeight.Bold else null, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (personIds.size > 1) {
        personIds.forEachIndexed { k, id ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dot(colors[all.indexOf(id).coerceAtLeast(0) % colors.size])
                Text(data.person(id), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("${values[selected][k].fmt(1)} kg", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Dot(color: Color) = Box(Modifier.size(10.dp).background(color, CircleShape))

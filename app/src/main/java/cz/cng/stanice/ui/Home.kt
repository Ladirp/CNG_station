package cz.cng.stanice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.LocalPrefs
import cz.cng.stanice.data.pumpPrice
import cz.cng.stanice.data.pumpPriceDate
import cz.cng.stanice.data.Period
import cz.cng.stanice.data.PeriodKind
import cz.cng.stanice.data.Session
import cz.cng.stanice.data.calibration
import cz.cng.stanice.data.isLow
import cz.cng.stanice.data.lowShare
import cz.cng.stanice.data.MONTHS
import cz.cng.stanice.data.ServiceState
import cz.cng.stanice.data.payback
import cz.cng.stanice.data.serviceStatus
import cz.cng.stanice.data.totals
import cz.cng.stanice.dateTime
import cz.cng.stanice.duration
import cz.cng.stanice.time
import cz.cng.stanice.fmt
import cz.cng.stanice.kc
import java.time.LocalDate
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    data: AppData,
    local: LocalPrefs,
    onStart: () -> Unit,
    onEnd: (Session) -> Unit,
    onOpen: (Session) -> Unit,
    onSettings: () -> Unit,
    onService: () -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    val s = data.settings
    val clock by produceState(now) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // A running refuelling goes first, ending it is the next thing to do.
        data.runningSessions.forEach { RunningCard(data, it, clock, { onEnd(it) }, { onOpen(it) }) }
        CostCard(data, clock)
        if (data.runningSessions.isEmpty()) {
            Button(onStart, Modifier.fillMaxWidth().height(64.dp), shape = MaterialTheme.shapes.large) {
                Icon(Icons.Filled.LocalGasStation, null)
                Text("  Začít plnění", style = MaterialTheme.typography.titleMedium)
            }
        } else {
            OutlinedButton(onStart, Modifier.fillMaxWidth()) { Text("Začít další plnění") }
        }

        val urgent = data.serviceStatus().filter { it.state == ServiceState.DUE || it.state == ServiceState.SOON }
        if (urgent.isNotEmpty()) {
            val due = urgent.count { it.state == ServiceState.DUE }
            val first = urgent.first()
            Notice(
                (if (due > 0) "Servis kompresoru je potřeba" else "Blíží se servis kompresoru") + ": ${first.item.name}, ${first.text()}" +
                    if (urgent.size > 1) " (a další: ${urgent.size - 1})." else ".",
                warning = true,
            ) { TextButton(onService) { Text("Otevřít servis") } }
        }
        if (s.price == null || s.electricityPrice == null) {
            Notice("Zadejte cenu plynu a elektřiny od dodavatele, aby šly spočítat náklady.", warning = true) {
                TextButton(onSettings) { Text("Otevřít nastavení") }
            }
        }
        if (data.calibration() == null && data.finished.isNotEmpty()) {
            Notice("Množství je zatím odhad. Udělejte jedno kalibrační plnění s motohodinami i plynoměrem.")
        }
        if (!local.hasToken) {
            Notice("Data jsou zatím jen v tomto telefonu.", warning = true) {
                TextButton(onSettings) { Text("Zapnout zálohu na GitHub") }
            }
        } else if (local.syncError != null) {
            Notice("Záloha: ${local.syncError}", warning = true)
        }

        MonthCard(data)
        PaybackCard(data)
        ServiceCard(data, onService)
        data.finished.firstOrNull()?.let {
            Section("Poslední tankování", icon = Icons.Filled.History) { SessionRow(data, it) { onOpen(it) } }
        }
    }
}

@Composable
private fun RunningCard(data: AppData, s: Session, now: Long, onEnd: () -> Unit, onOpen: () -> Unit) {
    Section("Probíhá plnění", icon = Icons.Filled.LocalGasStation) {
        Text("${data.person(s.personId)} · ${data.vehicle(s.vehicleId)}", style = MaterialTheme.typography.bodyLarge)
        ValueRow("Začátek", s.startedAt.dateTime())
        s.hoursStart?.let { ValueRow("Motohodiny na začátku", "${it.fmt(2, 0)} h") }
        s.gasStart?.let { ValueRow("Plynoměr na začátku", "${it.fmt(3, 0)} m³") }
        val elapsed = ((now - s.startedAt) / 3_600_000.0).coerceAtLeast(0.0)
        val cal = data.calibration()
        // m³ per real hour.
        val rate = (cal?.m3PerHour ?: data.settings.nominalM3PerHour) / (cal?.clockFactor ?: 1.0)
        val tank = data.settings.vehicles.find { it.id == s.vehicleId }?.tankKg?.takeIf { it > 0 }
        val kg = (elapsed * rate * data.settings.kgPerM3).let { if (tank != null) minOf(it, tank) else it }
        ValueRow("Plní se", elapsed.duration())
        ValueRow("Odhadem natankováno", "${kg.fmt(1)} kg", strong = true)
        if (tank != null) {
            LinearProgressIndicator({ (kg / tank).toFloat() }, Modifier.fillMaxWidth().height(8.dp), drawStopIndicator = {})
            val full = tank / data.settings.kgPerM3 / rate
            val stop = s.startedAt + (full * 3_600_000).toLong()
            val set = data.settings
            val inLow = set.electricityPriceLow == null || set.lowHours.lowShare(s.startedAt, stop) > 0.999
            Text(
                "Z prázdné nádrže (${tank.fmt(1, 0)} kg) se plní asi ${full.duration()}, kompresor by se vypnul nejpozději v ${stop.time()}." +
                    if (inLow) "" else " Část plnění by pak šla ve vysokém tarifu.",
                style = MaterialTheme.typography.bodySmall,
                color = if (inLow) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary,
            )
        }
        Button(onEnd, Modifier.fillMaxWidth().height(56.dp)) { Text("Ukončit plnění") }
        TextButton(onOpen) { Text("Upravit nebo zrušit") }
    }
}

/** What one kilogram really costs now compared with the filling station. */
@Composable
private fun CostCard(data: AppData, now: Long) {
    val s = data.settings
    val gas = s.pricePerM3?.div(s.kgPerM3)
    val rate = data.calibration()?.m3PerHour ?: s.nominalM3PerHour
    val low = s.electricityPriceLow != null && s.lowHours.isLow(now)
    val electricity = (if (low) s.electricityPriceLow else s.electricityPrice)?.let { it * s.motorKw / rate / s.kgPerM3 }
    val station = s.stationCostPerKg
    val soft = Color.White.copy(alpha = 0.78f)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(heroBrush()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Cena 1 kg CNG doma", color = soft, style = MaterialTheme.typography.titleMedium)
        if (gas == null) {
            Text("Zadejte cenu plynu od dodavatele a tady uvidíte skutečnou cenu za kilogram doma.", color = Color.White)
        } else {
        val total = gas + (electricity ?: 0.0) + (station ?: 0.0)
        Text(total.kc(2), color = Color.White, style = MaterialTheme.typography.displayMedium)
        data.pumpPrice?.let { pump ->
            val diff = pump - total
            val text = "O ${kotlin.math.abs(diff).kc(2)} ${if (diff >= 0) "levněji" else "dráž"} než ${s.pumpName}"
            Row(
                Modifier.background(Color.White.copy(alpha = 0.14f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (diff >= 0) Icons.AutoMirrored.Filled.TrendingDown else Icons.AutoMirrored.Filled.TrendingUp, null, Modifier.size(18.dp), tint = Color.White)
                Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
        val parts = listOf(
            Triple("Plyn", gas, Color.White),
            Triple(if (s.electricityPriceLow == null) "Elektřina" else if (low) "Elektřina, teď nízký tarif" else "Elektřina, teď vysoký tarif", electricity, Color(0xFFFFC27D)),
            Triple("Stanice a servis", station, Color(0xFF6FD2F3)),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.filter { (it.second ?: 0.0) > 0 }.forEach { (_, v, color) ->
                Box(Modifier.weight(v!!.toFloat()).fillMaxHeight().background(color, RoundedCornerShape(3.dp)))
            }
        }
        parts.forEach { (name, v, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).background(color.copy(alpha = if (v == null) 0.35f else 1f), CircleShape))
                Text(name, Modifier.weight(1f), color = soft, style = MaterialTheme.typography.bodyMedium)
                Text(v?.kc(2) ?: "není zadáno", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.18f))
        }
        listOf(s.pumpName to data.pumpPrice, "Průměr ČR" to s.averagePrice).forEach { (name, v) ->
            if (v != null) {
                Row {
                    Text(name, Modifier.weight(1f), color = soft, style = MaterialTheme.typography.bodyMedium)
                    Text(v.kc(2), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text("Cena u pumpy k ${data.pumpPriceDate ?: s.averagePriceDate}, průměr ČR k ${s.averagePriceDate}", color = soft, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MonthCard(data: AppData) {
    val period = Period.of(PeriodKind.MONTH, LocalDate.now())
    val t = data.totals(period)
    Section(period.title, icon = Icons.Filled.CalendarMonth) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Natankováno", "${t.kg.fmt(1)} kg", Modifier.weight(1f), Icons.Filled.LocalGasStation)
            Stat("Plyn a elektřina", t.runningCost.kc(), Modifier.weight(1f), Icons.Filled.Payments)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Objem", "${t.m3.fmt(1)} m³", Modifier.weight(1f), Icons.Filled.Speed)
            Stat("Počet plnění", "${t.count}", Modifier.weight(1f), Icons.Filled.Tag)
        }
        if (t.withoutPrice > 0) Text("Bez ceny plynu: ${t.withoutPrice}×", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PaybackCard(data: AppData) {
    val p = data.payback() ?: return
    Section("Návratnost stanice", icon = Icons.Filled.Savings) {
        Text(p.saved.kc(), style = MaterialTheme.typography.displaySmall)
        Text(
            "ušetřeno proti ${data.settings.pumpName} z pořizovací ceny ${p.price.kc()}",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator({ (p.saved / p.price).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(8.dp), drawStopIndicator = {})
        if (p.saved >= p.price) {
            ValueRow("Stanice je zaplacená, navíc jste ušetřili", (p.saved - p.price).kc(), strong = true)
        } else {
            ValueRow("Zbývá", p.remaining.kc())
            p.paidOn?.let { ValueRow("Zaplatí se přibližně", "${MONTHS[it.monthValue - 1].lowercase()} ${it.year}", strong = true) }
        }
        p.perYear?.let { ValueRow("Úspora za rok", it.kc()) }
        if (p.serviceCost > 0) ValueRow("Odečtený servis", p.serviceCost.kc())
        Text(
            when {
                p.perYear == null -> "Odhad se ukáže po prvním tankování s cenou a zadání ročního množství v nastavení."
                p.perYear <= 0 -> "Při současných cenách stanice proti pumpě nešetří."
                p.fromRecords -> "Odhad podle vašeho dosavadního tankování a cen."
                else -> "Odhad podle ročního množství z nastavení. Po dvou měsících se bude počítat ze skutečného tankování."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ServiceCard(data: AppData, onOpen: () -> Unit) {
    val list = data.serviceStatus()
    val next = list.firstOrNull { it.state != ServiceState.UNKNOWN }
    Section("Servis kompresoru", icon = Icons.Filled.Build) {
        if (next == null) {
            Text("Zapište, kdy se dělal poslední servis, a aplikace bude hlídat další.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(next.item.name, style = MaterialTheme.typography.bodyLarge)
            Text(next.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onOpen, Modifier.fillMaxWidth()) { Text("Otevřít servis") }
    }
}

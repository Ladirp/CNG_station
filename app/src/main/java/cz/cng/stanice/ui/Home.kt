package cz.cng.stanice.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.LocalPrefs
import cz.cng.stanice.data.Period
import cz.cng.stanice.data.PeriodKind
import cz.cng.stanice.data.Session
import cz.cng.stanice.data.calibration
import cz.cng.stanice.data.totals
import cz.cng.stanice.dateTime
import cz.cng.stanice.fmt
import cz.cng.stanice.kc
import java.time.LocalDate

@Composable
fun HomeScreen(
    data: AppData,
    local: LocalPrefs,
    onStart: () -> Unit,
    onEnd: (Session) -> Unit,
    onOpen: (Session) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = data.settings
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        data.runningSessions.forEach { RunningCard(data, it, { onEnd(it) }, { onOpen(it) }) }
        if (data.runningSessions.isEmpty()) {
            Button(onStart, Modifier.fillMaxWidth().height(72.dp), shape = MaterialTheme.shapes.large) {
                Icon(Icons.Filled.LocalGasStation, null)
                Text("  Začít plnění", style = MaterialTheme.typography.titleMedium)
            }
        } else {
            OutlinedButton(onStart, Modifier.fillMaxWidth()) { Text("Začít další plnění") }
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

        CostCard(data)
        MonthCard(data)
        PaybackCard(data)
        data.finished.firstOrNull()?.let {
            Section("Poslední tankování") { SessionRow(data, it) { onOpen(it) } }
        }
    }
}

@Composable
private fun RunningCard(data: AppData, s: Session, onEnd: () -> Unit, onOpen: () -> Unit) {
    Section("Probíhá plnění") {
        Text("${data.person(s.personId)} · ${data.vehicle(s.vehicleId)}", style = MaterialTheme.typography.bodyLarge)
        ValueRow("Začátek", s.startedAt.dateTime())
        s.hoursStart?.let { ValueRow("Motohodiny na začátku", "${it.fmt(2, 0)} h") }
        s.gasStart?.let { ValueRow("Plynoměr na začátku", "${it.fmt(3, 0)} m³") }
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onEnd, Modifier.fillMaxWidth().height(56.dp)) { Text("Ukončit plnění") }
        TextButton(onOpen) { Text("Upravit nebo zrušit") }
    }
}

/** What one kilogram really costs now compared with the filling station. */
@Composable
private fun CostCard(data: AppData) {
    val s = data.settings
    val gas = s.pricePerM3?.div(s.kgPerM3)
    val rate = data.calibration()?.m3PerHour ?: s.nominalM3PerHour
    val electricity = s.electricityPrice?.let { it * s.motorKw / rate / s.kgPerM3 }
    Section("Cena 1 kg CNG doma") {
        if (gas == null) {
            Text("Po zadání ceny plynu tu uvidíte skutečnou cenu za kilogram.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val total = gas + (electricity ?: 0.0) + (s.stationCostPerKg ?: 0.0)
            Text(total.kc(2), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            ValueRow("Plyn", gas.kc(2))
            ValueRow("Elektřina", electricity?.kc(2) ?: "chybí cena")
            ValueRow("Podíl stanice a servisu", s.stationCostPerKg?.kc(2) ?: "není zadán")
            s.pumpPrice?.let { pump ->
                ValueRow(s.pumpName, pump.kc(2))
                val diff = pump - total
                ValueRow(if (diff >= 0) "Doma ušetříte na 1 kg" else "Doma je 1 kg dražší o", kotlin.math.abs(diff).kc(2), strong = true)
            }
            s.averagePrice?.let { ValueRow("Průměr ČR", it.kc(2)) }
            Text("Ceny u pump k ${s.pumpPriceDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MonthCard(data: AppData) {
    val period = Period.of(PeriodKind.MONTH, LocalDate.now())
    val t = data.totals(period)
    Section(period.title) {
        Row(Modifier.fillMaxWidth()) {
            Stat("Natankováno", "${t.kg.fmt(1)} kg", Modifier.weight(1f))
            Stat("Plyn a elektřina", t.runningCost.kc(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            Stat("Objem", "${t.m3.fmt(1)} m³", Modifier.weight(1f))
            Stat("Počet plnění", "${t.count}", Modifier.weight(1f))
        }
        if (t.withoutPrice > 0) Text("Bez ceny plynu: ${t.withoutPrice}×", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PaybackCard(data: AppData) {
    val price = data.settings.purchasePrice?.takeIf { it > 0 } ?: return
    // A guest pays for the gas, so only the household's own refuelling saves money.
    val saved = data.totals(null) { !data.isGuest(it) }.runningSaving
    Section("Návratnost stanice") {
        LinearProgressIndicator({ (saved / price).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
        ValueRow("Ušetřeno proti pumpě", saved.kc())
        ValueRow("Pořizovací cena", price.kc())
        Text(
            "Počítá se z tankování zapsaných v aplikaci, po odečtení plynu a elektřiny.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

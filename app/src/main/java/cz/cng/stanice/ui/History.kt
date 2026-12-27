package cz.cng.stanice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.Method
import cz.cng.stanice.data.Period
import cz.cng.stanice.data.PeriodKind
import cz.cng.stanice.data.Session
import cz.cng.stanice.data.compute
import cz.cng.stanice.data.toDate
import cz.cng.stanice.dateTime
import cz.cng.stanice.fmt
import cz.cng.stanice.kc

@Composable
fun SessionRow(data: AppData, s: Session, onClick: () -> Unit) {
    val r = data.compute(s)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Avatar(data.person(s.personId), data.settings.people.indexOfFirst { it.id == s.personId })
        Column(Modifier.weight(1f)) {
            Text(data.person(s.personId), fontWeight = FontWeight.SemiBold)
            Text(data.vehicle(s.vehicleId), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(s.startedAt.dateTime(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                r?.let { (if (it.method == Method.ESTIMATE) "≈ " else "") + "${it.kg.fmt(2)} kg" } ?: "—",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            )
            val cost = if (data.isGuest(s)) s.paidAmount ?: r?.fullCost else r?.runningCost
            Text(cost?.kc() ?: "bez ceny", style = MaterialTheme.typography.bodyMedium)
            if (data.isGuest(s)) {
                Text(if (s.paidAmount != null) "zaplaceno" else "k zaplacení", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun HistoryScreen(data: AppData, onOpen: (Session) -> Unit, modifier: Modifier = Modifier, onBackfill: () -> Unit = {}) {
    val groups = data.finished.groupBy { Period.of(PeriodKind.MONTH, it.startedAt.toDate()) }.toList()
    if (groups.isEmpty()) {
        Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Zatím tu není žádné tankování.", style = MaterialTheme.typography.titleMedium)
            Text("První začnete na úvodní obrazovce.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onBackfill) { Text("Zapsat starší plnění") }
        }
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { OutlinedButton(onBackfill, Modifier.fillMaxWidth()) { Text("Zapsat starší plnění") } }
        items(groups, key = { it.first.start.toString() }) { (period, list) ->
            Section(period.title) {
                list.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SessionRow(data, s) { onOpen(s) }
                }
            }
        }
    }
}

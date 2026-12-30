package cz.cng.stanice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.PumpPrice
import cz.cng.stanice.fmt
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private fun String.czDate() = split('-').let { "${it[2].toInt()}. ${it[1].toInt()}. ${it[0]}" }

/** How the CNG price at the filling station developed; each change is a step of the line. */
@Composable
fun PumpHistorySection(data: AppData) {
    val list = data.pumpHistory
    if (list.isEmpty()) return
    Section("Cena CNG u pumpy ${data.settings.pumpName}", icon = Icons.AutoMirrored.Filled.ShowChart) {
        val last = list.last()
        Text("${last.price.fmt(2)} Kč/kg", style = MaterialTheme.typography.displaySmall)
        Text("k ${last.date.czDate()} · ${last.source}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (list.size >= 2) PumpChart(list)
        // Only the days the price changed, newest first.
        val changes = list.filterIndexed { i, p -> i == 0 || p.price != list[i - 1].price }.reversed()
        Text("Změny ceny", style = MaterialTheme.typography.titleSmall)
        changes.take(12).forEachIndexed { i, p ->
            val before = changes.getOrNull(i + 1)?.price
            val diff = before?.let { p.price - it }
            ValueRow(p.date.czDate(), "${p.price.fmt(2)} Kč" + (diff?.let { " (${if (it > 0) "+" else "−"}${kotlin.math.abs(it).fmt(2)})" } ?: ""))
        }
        Text(
            "Cena se ukládá při každém ručním zadání a při stažení z MapaPump, nejvýš jedna za den.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PumpChart(list: List<PumpPrice>) {
    val c = MaterialTheme.colorScheme
    val line = seriesColors()[0]
    val start = LocalDate.parse(list.first().date)
    val end = maxOf(LocalDate.parse(list.last().date), LocalDate.now())
    val span = ChronoUnit.DAYS.between(start, end).coerceAtLeast(1).toFloat()
    val lo = list.minOf { it.price }
    val hi = list.maxOf { it.price }
    val pad = ((hi - lo) * 0.15).coerceAtLeast(0.5)
    val min = lo - pad
    val max = hi + pad
    Column {
        Row {
            Column(Modifier.height(140.dp).padding(end = 6.dp)) {
                Text(max.fmt(1), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                Text("", Modifier.weight(1f))
                Text(min.fmt(1), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
            Canvas(Modifier.weight(1f).height(140.dp).semantics { contentDescription = list.joinToString { "${it.date.czDate()}: ${it.price.fmt(2)} Kč" } }) {
                fun x(d: String) = ChronoUnit.DAYS.between(start, LocalDate.parse(d)) / span * size.width
                fun y(p: Double) = (size.height - (p - min) / (max - min) * size.height).toFloat()
                drawLine(c.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                val path = Path()
                list.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(x(p.date), y(p.price)) else {
                        path.lineTo(x(p.date), y(list[i - 1].price))
                        path.lineTo(x(p.date), y(p.price))
                    }
                }
                // The last known price is valid until today.
                path.lineTo(size.width, y(list.last().price))
                drawPath(path, line, style = Stroke(2.dp.toPx()))
                list.forEach { drawCircle(line, 3.dp.toPx(), Offset(x(it.date), y(it.price))) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 30.dp)) {
            Text(list.first().date.czDate(), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Text("", Modifier.weight(1f))
            Text("dnes", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
    }
}

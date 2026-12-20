package cz.cng.stanice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.Calibration
import cz.cng.stanice.data.Session
import cz.cng.stanice.fmt

/** Each calibration as a point (temperature, m³/h) with the fitted line, to see whether it really is a line. */
@Composable
fun CalibrationChart(points: List<Session>, cal: Calibration) {
    val data = points.filter { it.temperature != null && it.gas != null && it.hours != null }
        .map { it.temperature!! to it.gas!! / it.hours!! }
    if (data.size < 2) return
    val tMin = minOf(data.minOf { it.first }, -10.0) - 2
    val tMax = maxOf(data.maxOf { it.first }, 25.0) + 2
    val rates = data.map { it.second } + listOf(cal.rateAt(tMin), cal.rateAt(tMax))
    val rMin = rates.min() * 0.97
    val rMax = rates.max() * 1.03
    val c = MaterialTheme.colorScheme
    val point = seriesColors()[0]
    Column {
        Text("Výkon podle teploty (m³/h)", style = MaterialTheme.typography.titleSmall)
        Row {
            Column(Modifier.height(160.dp).padding(end = 6.dp)) {
                Text(rMax.fmt(1), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                Text("", Modifier.weight(1f))
                Text(rMin.fmt(1), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
            Canvas(
                Modifier.weight(1f).height(160.dp).semantics {
                    contentDescription = data.joinToString { "${it.first.fmt(0)} °C: ${it.second.fmt(2)} m³/h" }
                },
            ) {
                fun x(t: Double) = ((t - tMin) / (tMax - tMin) * size.width).toFloat()
                fun y(r: Double) = (size.height - (r - rMin) / (rMax - rMin) * size.height).toFloat()
                drawLine(c.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                if (tMin < 0 && tMax > 0) drawLine(c.outlineVariant, Offset(x(0.0), 0f), Offset(x(0.0), size.height), 1.dp.toPx())
                if (cal.perDegree != null) {
                    drawLine(c.onSurfaceVariant, Offset(x(tMin), y(cal.rateAt(tMin))), Offset(x(tMax), y(cal.rateAt(tMax))), 2.dp.toPx())
                }
                data.forEach { (t, r) ->
                    drawCircle(c.surfaceContainerLow, 6.dp.toPx(), Offset(x(t), y(r)))
                    drawCircle(point, 4.dp.toPx(), Offset(x(t), y(r)))
                    drawCircle(point, 6.dp.toPx(), Offset(x(t), y(r)), style = Stroke(1.dp.toPx()))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 30.dp)) {
            Text("${tMin.fmt(0)} °C", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Text("", Modifier.weight(1f))
            Text("${tMax.fmt(0)} °C", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
        Text(
            if (cal.perDegree == null) "Přímka se ukáže po třech kalibracích s rozdílem teplot aspoň 8 °C."
            else "Body jsou jednotlivé kalibrace, čára je odhad. Když body leží blízko čáry, závislost je opravdu přímková.",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
        )
    }
}

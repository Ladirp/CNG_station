package cz.cng.stanice.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.MeterKind
import cz.cng.stanice.dateTime
import cz.cng.stanice.edit
import cz.cng.stanice.fmt
import cz.cng.stanice.num

/** One meter reading being entered: photo, recognised values and the confirmed number. */
class MeterState(val kind: MeterKind, val slot: String, val title: String, initial: String = "", prefilled: Boolean = false) {
    private var initialText by mutableStateOf(initial)
    private var wasPrefilled by mutableStateOf(prefilled)
    var text by mutableStateOf(initial)
    val prefilled get() = wasPrefilled && shot == null && text == initialText

    /** The user checked the suggested value on the compressor. Typing or a photo counts as checked too. */
    var confirmed by mutableStateOf(false)

    /** New data arrived from the other phone: replace the suggestion unless the user already changed it. */
    fun suggest(value: String) {
        if (value.isEmpty() || shot != null || (text.isNotEmpty() && text != initialText)) return
        initialText = value
        text = value
        wasPrefilled = true
        confirmed = false
    }
    var shot by mutableStateOf<Shot?>(null)
    var candidates by mutableStateOf<List<Double>>(emptyList())
    var reading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val value get() = text.num()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MeterInput(state: MeterState, last: Double?, onPhoto: () -> Unit) {
    Section(state.title, icon = if (state.kind == MeterKind.HOURS) Icons.Filled.Timer else Icons.Filled.Speed) {
        state.shot?.let {
            Image(
                it.digits.asImageBitmap(), "Vyfocené číslice",
                Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop,
            )
        }
        FilledTonalButton(onPhoto, Modifier.fillMaxWidth().height(52.dp), enabled = !state.reading) {
            Icon(Icons.Filled.PhotoCamera, null)
            Text(if (state.shot == null) "  Vyfotit" else "  Vyfotit znovu")
        }
        if (state.reading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Čtu číslice z fotky…")
            }
        }
        NumberField(
            "Stav", state.text, { state.text = it }, unit = state.kind.unit,
            hint = when {
                state.failed -> "Číslice se nepodařilo přečíst, opište je prosím ručně."
                state.prefilled -> "Předvyplněno z konce posledního plnění. Zkontrolujte na kompresoru a potvrďte, nebo opravte či vyfoťte."
                state.shot != null && !state.reading -> "Vyfoceno ${state.shot!!.takenAt.dateTime()}. Zkontrolujte, že číslo souhlasí s fotkou."
                last != null -> "Poslední známý stav: ${last.fmt(3, 0)} ${state.kind.unit}"
                else -> null
            },
        )
        if (state.prefilled) {
            if (state.confirmed) {
                Text("Potvrzeno, souhlasí s displejem.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            } else {
                FilledTonalButton({ state.confirmed = true }, Modifier.fillMaxWidth()) { Text("Souhlasí s displejem") }
            }
        }
        if (state.candidates.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nebo:", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium)
                state.candidates.drop(1).forEach { c -> SuggestionChip({ state.text = c.edit() }, { Text(c.edit()) }) }
            }
        }
    }
}

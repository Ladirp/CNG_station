package cz.cng.stanice.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import cz.cng.stanice.data.Access
import cz.cng.stanice.data.Invitation
import cz.cng.stanice.data.Invite
import cz.cng.stanice.data.Person
import cz.cng.stanice.data.SyncException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Accepts an invitation: the link (or the whole message) and the code told by the other person. */
@Composable
fun JoinScreen(initial: String, join: (Access) -> Unit, onDone: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(initial) }
    var code by remember { mutableStateOf("") }
    var access by remember { mutableStateOf<Access?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val payload = Invite.find(text)
    BackHandler(onBack = { if (!busy) onBack() })
    Scaffold(topBar = { BackBar("Připojit se", { if (!busy) onBack() }) }) { pad ->
        Column(
            Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("Pozvánka", icon = Icons.Filled.Link) {
                if (initial.isEmpty()) {
                    OutlinedTextField(
                        text, { text = it; error = null }, Modifier.fillMaxWidth(), label = { Text("Vložte odkaz nebo celou zprávu") }, maxLines = 4,
                        isError = text.isNotBlank() && payload == null,
                    )
                } else {
                    Text("Pozvánka je načtená.")
                }
                OutlinedTextField(
                    code, { code = it; error = null }, Modifier.fillMaxWidth(), label = { Text("Kód") }, singleLine = true,
                    supportingText = { Text("Osm znaků, které vám řekl ten, kdo vás zve.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                )
                error?.let { Notice(it, warning = true) }
                Button(
                    {
                        busy = true
                        scope.launch {
                            access = withContext(Dispatchers.Default) { Invite.open(payload!!, code) }
                            if (access == null) error = "Kód nesouhlasí s pozvánkou."
                            busy = false
                        }
                    },
                    Modifier.fillMaxWidth().height(52.dp), enabled = !busy && payload != null && Invite.normalize(code).length == 8,
                ) { if (busy) CircularProgressIndicator(Modifier.height(20.dp)) else Text("Pokračovat") }
            }
        }
    }
    access?.let { a ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Připojit telefon k datům?") },
            text = { Text("Tankování a nastavení se budou sdílet přes úložiště ${a.repo}. Záznamy z tohoto telefonu se k nim přidají.") },
            confirmButton = {
                TextButton({
                    access = null
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { join(a) }
                            onDone()
                        } catch (e: SyncException) {
                            error = e.message
                        } catch (e: java.io.IOException) {
                            error = "Nepodařilo se připojit, zkontrolujte internet."
                        }
                        busy = false
                    }
                }) { Text("Připojit") }
            },
            dismissButton = { TextButton({ access = null }) { Text("Zrušit") } },
        )
    }
}

/** First start: whose phone it is. */
@Composable
fun WelcomeScreen(people: List<Person>, connected: Boolean, onPick: (String) -> Unit, onAdd: (String, String) -> Unit, onJoin: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var car by remember { mutableStateOf("") }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxWidth().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("CNG stanice", Modifier.padding(top = 24.dp), style = MaterialTheme.typography.displaySmall)
            if (!connected) {
                Section("Mám pozvánku", icon = Icons.Filled.GroupAdd) {
                    Text("Připojte se k datům, která už někdo vede v jiném telefonu.")
                    FilledTonalButton(onJoin, Modifier.fillMaxWidth()) { Text("Připojit se pozvánkou") }
                }
            }
            Section("Čí je tento telefon?", icon = Icons.Filled.Person) {
                people.filter { !it.guest }.forEach { p -> Button({ onPick(p.id) }, Modifier.fillMaxWidth().height(52.dp)) { Text(p.name) } }
                // Without the shared data a new person would exist only in this phone.
                if (connected && !adding) OutlinedButton({ adding = true }, Modifier.fillMaxWidth()) { Text("Někdo jiný") }
                if (adding) {
                    OutlinedTextField(name, { name = it.take(20) }, Modifier.fillMaxWidth(), label = { Text("Jméno") }, singleLine = true)
                    OutlinedTextField(car, { car = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Auto") }, singleLine = true)
                    Button({ onAdd(name.trim(), car.trim()) }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && car.isNotBlank()) { Text("Přidat a pokračovat") }
                }
            }
        }
    }
}

@Composable
fun InviteDialog(access: Access, onShare: (String) -> Unit, onClose: () -> Unit) {
    val invitation by produceState<Invitation?>(null) { value = withContext(Dispatchers.Default) { Invite.create(access) } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Připojit dalšího uživatele") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("1. Pošlete odkaz.\n2. Kód řekněte osobně nebo telefonem, do zprávy s odkazem ho nepište.")
                invitation?.let { Text(it.code, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary) }
                    ?: CircularProgressIndicator()
                Text("Připojený uvidí všechna tankování a může je měnit.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ invitation?.let { onShare(it.link) } }, enabled = invitation != null) { Text("Poslat odkaz") } },
        dismissButton = { TextButton(onClose) { Text("Hotovo") } },
    )
}

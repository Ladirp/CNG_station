package cz.cng.stanice

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.cng.stanice.data.Access
import cz.cng.stanice.data.Invite
import cz.cng.stanice.data.MapaPump
import cz.cng.stanice.data.Release
import cz.cng.stanice.data.Repo
import cz.cng.stanice.data.SyncWorker
import cz.cng.stanice.data.ThemeMode
import cz.cng.stanice.data.Updater
import cz.cng.stanice.data.toCsv
import cz.cng.stanice.ui.AppTheme
import cz.cng.stanice.ui.BackfillScreen
import cz.cng.stanice.ui.DetailScreen
import cz.cng.stanice.ui.FillScreen
import cz.cng.stanice.ui.HistoryScreen
import cz.cng.stanice.ui.HomeScreen
import cz.cng.stanice.ui.InviteDialog
import cz.cng.stanice.ui.JoinScreen
import cz.cng.stanice.ui.ReportsScreen
import cz.cng.stanice.ui.WelcomeScreen
import cz.cng.stanice.ui.ServiceScreen
import cz.cng.stanice.ui.SettingsActions
import cz.cng.stanice.ui.SettingsScreen
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = Repo.get(this)
        if (savedInstanceState == null) {
            invited = invitation(intent)
            fill = intent.action == FillWidget.ACTION_FILL
        }
        setContent { App(repo, invited, { invited = "" }, fill) { fill = false } }
    }

    private var invited by mutableStateOf("")
    private var fill by mutableStateOf(false)

    private fun invitation(intent: Intent?) = intent?.data?.takeIf { it.scheme == Invite.SCHEME }?.toString() ?: ""

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == FillWidget.ACTION_FILL) fill = true
        invitation(intent).takeIf { it.isNotEmpty() }?.let { invited = it }
    }

    override fun onStart() {
        super.onStart()
        SyncWorker.enqueue(this)
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Domů", Icons.Filled.Home),
    HISTORY("Historie", Icons.Filled.History),
    REPORTS("Přehledy", Icons.Filled.BarChart),
    SETTINGS("Nastavení", Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(repo: Repo, invited: String, onInviteUsed: () -> Unit, fill: Boolean, onFillUsed: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val data by repo.data.collectAsStateWithLifecycle()
    val local by repo.local.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // "" = none, "new" = start of a refuelling, otherwise the id being finished.
    var filling by rememberSaveable { mutableStateOf("") }
    var detail by rememberSaveable { mutableStateOf("") }
    var release by remember { mutableStateOf<Release?>(null) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var inviting by remember { mutableStateOf<Access?>(null) }
    var servicing by rememberSaveable { mutableStateOf(false) }
    var backfill by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }

    LaunchedEffect(fill) {
        // Tapped on the home screen widget: end the running refuelling, or start a new one.
        if (fill && local.personId != null && filling.isEmpty()) {
            detail = ""
            servicing = false
            filling = data.runningSessions.firstOrNull()?.id ?: "new"
        }
        if (fill) onFillUsed()
    }

    LaunchedEffect(Unit) {
        // Offline or GitHub unavailable: the app simply works on.
        release = runCatching { Updater.check() }.getOrNull()
        repo.refreshPumpPrice()
        runCatching { repo.fillTemperatures() }
    }

    val dark = when (local.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val activity = context as ComponentActivity
    LaunchedEffect(dark) {
        // Status bar icons have to follow the theme chosen in the app, not the one of the phone.
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity.enableEdgeToEdge(style, style)
    }
    AppTheme(local.dynamicColor, dark) {
        val session = data.visible.find { it.id == detail }
        val ending = data.visible.find { it.id == filling }
        when {
            joining || invited.isNotEmpty() -> {
                val close = { joining = false; onInviteUsed() }
                JoinScreen(invited, repo::join, close, close)
            }
            local.personId == null -> WelcomeScreen(data.settings.people, local.hasToken, repo::setPerson, repo::addUser) { joining = true }
            filling == "new" || ending != null ->
                FillScreen(repo, data, ending, local.personId, onDone = { id ->
                    if (ending != null) detail = id
                    filling = ""
                }, onBack = { filling = "" })
            backfill -> BackfillScreen(data, local.personId, { s -> repo.save(s); backfill = false; detail = s.id }) { backfill = false }
            servicing -> ServiceScreen(data, repo::saveService, repo::saveSettings) { servicing = false }
            session != null -> DetailScreen(repo, data, session, repo::save) { detail = "" }
            else -> Scaffold(
                topBar = {
                    CenterAlignedTopAppBar(
                        title = { Text(if (tab == Tab.HOME) "CNG stanice" else tab.label) },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Tab.entries.forEach {
                            NavigationBarItem(it == tab, { tab = it }, icon = { Icon(it.icon, null) }, label = { Text(it.label) })
                        }
                    }
                },
                snackbarHost = { SnackbarHost(snack) },
            ) { pad ->
                val m = Modifier.padding(pad)
                BackHandler(tab != Tab.HOME) { tab = Tab.HOME }
                when (tab) {
                    Tab.HOME -> HomeScreen(data, local, { filling = "new" }, { filling = it.id }, { detail = it.id }, { tab = Tab.SETTINGS }, { servicing = true }, m)
                    Tab.HISTORY -> HistoryScreen(data, { detail = it.id }, m) { backfill = true }
                    Tab.REPORTS -> ReportsScreen(data, { shareCsv(context, data.toCsv()) }, m)
                    Tab.SETTINGS -> SettingsScreen(
                        data, local,
                        SettingsActions(
                            save = { repo.saveSettings(it); scope.launch { snack.showSnackbar("Uloženo") } },
                            setPerson = repo::setPerson,
                            setDynamic = repo::setDynamicColor,
                            setTheme = repo::setTheme,
                            setBackup = repo::setBackup,
                            removeToken = repo::removeToken,
                            syncNow = { SyncWorker.enqueue(context); scope.launch { snack.showSnackbar("Zálohuji…") } },
                            checkUpdate = {
                                scope.launch {
                                    try {
                                        release = Updater.check()
                                        if (release == null) snack.showSnackbar("Máte nejnovější verzi")
                                    } catch (e: Exception) {
                                        snack.showSnackbar("Verzi se nepodařilo ověřit, zkontrolujte připojení")
                                    }
                                }
                            },
                            invite = {
                                inviting = repo.access()
                                if (inviting == null) scope.launch { snack.showSnackbar("Nejdřív zapněte zálohu na GitHub, přes ni se data sdílejí") }
                            },
                            join = { joining = true },
                            savePumpPrice = repo::savePumpPrice,
                            setMapaPumpKey = repo::setMapaPumpKey,
                            searchStations = { q -> MapaPump.search(repo.mapaPumpKey() ?: "", q) },
                            refreshPump = { repo.refreshPumpPrice(force = true) },
                            openUrl = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) },
                        ),
                        m,
                    )
                }
            }
        }
        inviting?.let { InviteDialog(it, { link -> invite(context, link) }) { inviting = null } }
        release?.let { UpdateDialog(it) { release = null } }
    }
}

@Composable
private fun UpdateDialog(release: Release, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    fun install(f: File) {
        message = if (Updater.install(context, f)) null else "Povolte instalaci z této aplikace, vraťte se zpět a klepněte znovu na Instalovat."
    }
    AlertDialog(
        onDismissRequest = { if (progress == null) onClose() },
        title = { Text("Nová verze ver.${release.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(release.notes.ifBlank { "Je k dispozici novější verze aplikace." })
                progress?.let { p -> LinearProgressIndicator({ p }) }
                message?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    val ready = file
                    if (ready != null) {
                        install(ready)
                    } else {
                        progress = 0f
                        message = null
                        scope.launch {
                            try {
                                val f = Updater.download(context, release) { progress = it }
                                file = f
                                install(f)
                            } catch (e: Exception) {
                                message = "Stažení se nepovedlo, zkuste to znovu."
                            }
                            progress = null
                        }
                    }
                },
                enabled = progress == null,
            ) { Text(if (file != null) "Instalovat" else "Aktualizovat") }
        },
        dismissButton = { TextButton(onClose, enabled = progress == null) { Text("Později") } },
    )
}

private fun shareCsv(context: Context, csv: String) {
    val dir = File(context.cacheDir, "export").apply { mkdirs() }
    val file = File(dir, "tankovani.csv").apply { writeText(csv) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Exportovat tankování"))
}

private fun invite(context: Context, link: String) {
    val text = "Ahoj, zvu tě do naší aplikace na zápis tankování CNG. Otevři odkaz v telefonu s Androidem, kód ti řeknu zvlášť:\n$link\n\n" +
        "Když se telefon při instalaci zeptá, povol „Instalovat neznámé aplikace“."
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Poslat pozvánku"))
}

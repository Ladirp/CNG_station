package cz.cng.stanice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cz.cng.stanice.BuildConfig
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.LocalPrefs
import cz.cng.stanice.data.Place
import cz.cng.stanice.data.PumpPrice
import cz.cng.stanice.data.PumpStation
import cz.cng.stanice.data.pumpPrice
import cz.cng.stanice.data.pumpPriceDate
import cz.cng.stanice.data.PriceMode
import cz.cng.stanice.data.PricePeriod
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import cz.cng.stanice.data.Weather
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import cz.cng.stanice.data.SharedSettings
import cz.cng.stanice.data.ThemeMode
import cz.cng.stanice.data.calibration
import cz.cng.stanice.data.parseLowHours
import cz.cng.stanice.dateTime
import cz.cng.stanice.duration
import cz.cng.stanice.edit
import cz.cng.stanice.fmt
import cz.cng.stanice.num
import java.time.LocalDate

class SettingsActions(
    val save: (SharedSettings) -> Unit = {},
    val setPerson: (String) -> Unit = {},
    val setDynamic: (Boolean) -> Unit = {},
    val setTheme: (ThemeMode) -> Unit = {},
    val setBackup: (String, String?) -> Unit = { _, _ -> },
    val removeToken: () -> Unit = {},
    val syncNow: () -> Unit = {},
    val checkUpdate: () -> Unit = {},
    val invite: () -> Unit = {},
    val join: () -> Unit = {},
    val openUrl: (String) -> Unit = {},
    val savePumpPrice: (PumpPrice) -> Unit = {},
    val setMapaPumpKey: (String?) -> Unit = {},
    val searchStations: suspend (String) -> List<PumpStation> = { emptyList() },
    val refreshPump: suspend () -> String? = { null },
)

@Composable
fun SettingsScreen(data: AppData, local: LocalPrefs, act: SettingsActions, modifier: Modifier = Modifier) {
    val s = data.settings
    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section("Kdo používá tento telefon", icon = Icons.Filled.Person) {
            Choice(s.people.filter { !it.guest }, s.people.find { it.id == local.personId }, { it.name }) { act.setPerson(it.id) }
        }
        PriceSection(s, act.save)
        StationSection(data, act.save)
        PlaceSection(s, act.save)
        PumpSection(data, local, act)
        CalibrationSection(data, act.save)
        BackupSection(local, act)
        Section("Další uživatelé", icon = Icons.Filled.GroupAdd) {
            Text("Pošlete odkaz a druhý telefon se připojí ke stejným datům i nastavení.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(act.invite, Modifier.fillMaxWidth()) { Text("Připojit dalšího uživatele odkazem") }
            if (!local.hasToken) TextButton(act.join) { Text("Mám pozvánku od někoho jiného") }
        }
        Section("Vzhled", icon = Icons.Filled.Palette) {
            Choice(ThemeMode.entries, local.theme, { it.label }, act.setTheme)
            SwitchRow("Barvy podle telefonu", local.dynamicColor, act.setDynamic)
        }
        Section("Aplikace", icon = Icons.Filled.Info) {
            ValueRow("Verze", "ver." + BuildConfig.VERSION_NAME)
            OutlinedButton(act.checkUpdate, Modifier.fillMaxWidth()) { Text("Zkontrolovat aktualizaci") }
        }
    }
}

/** Blank is allowed and means "not set". */
private fun ok(vararg v: String) = v.all { it.isBlank() || it.num() != null }

@Composable
private fun PriceSection(s: SharedSettings, save: (SharedSettings) -> Unit) {
    var mode by remember(s) { mutableStateOf(s.priceMode) }
    var gas by remember(s) { mutableStateOf(s.price.edit()) }
    var heat by remember(s) { mutableStateOf(s.kwhPerM3.edit()) }
    var el by remember(s) { mutableStateOf(s.electricityPrice.edit()) }
    var elLow by remember(s) { mutableStateOf(s.electricityPriceLow.edit()) }
    var hours by remember(s) { mutableStateOf(s.lowHours.joinToString(", ")) }
    val low = parseLowHours(hours)
    val summary = if (s.price == null || s.electricityPrice == null) "Chybí cena plynu nebo elektřiny"
    else "Plyn ${s.price.fmt(2, 0)} ${if (s.priceMode == PriceMode.PER_KWH) "Kč/kWh" else "Kč/m³"} · elektřina ${s.electricityPrice.fmt(2, 0)}${s.electricityPriceLow?.let { " / " + it.fmt(2, 0) } ?: ""} Kč/kWh"
    var elFrom by remember(s) { mutableStateOf("") }
    var elHigh by remember(s) { mutableStateOf("") }
    var elLowP by remember(s) { mutableStateOf("") }
    val elDate = elFrom.trim().let { runCatching { java.time.LocalDate.parse(it, java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")) }.getOrNull() }
    var periodFrom by remember(s) { mutableStateOf("") }
    var periodPrice by remember(s) { mutableStateOf("") }
    val periodDate = periodFrom.trim().let { runCatching { java.time.LocalDate.parse(it, java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")) }.getOrNull() }
    FoldSection("Ceny od dodavatele", summary, Icons.Filled.Payments, open = s.price == null) {
        Choice(PriceMode.entries, mode, { if (it == PriceMode.PER_KWH) "Plyn v Kč/kWh" else "Plyn v Kč/m³" }) { mode = it }
        NumberField("Cena plynu", gas, { gas = it }, unit = if (mode == PriceMode.PER_KWH) "Kč/kWh" else "Kč/m³",
            hint = "Včetně DPH a distribuce. Pozor, faktura často uvádí cenu za MWh: 1 MWh = 1000 kWh.")
        if (mode == PriceMode.PER_KWH) {
            NumberField("Energie v 1 m³ plynu", heat, { heat = it }, unit = "kWh/m³", hint = "Přepočet z faktury, obvykle kolem 10,6.")
        }
        NumberField("Elektřina, vysoký tarif", el, { el = it }, unit = "Kč/kWh", hint = "Včetně DPH a distribuce.")
        NumberField("Elektřina, nízký tarif", elLow, { elLow = it }, unit = "Kč/kWh", hint = "Nechte prázdné, pokud máte jen jednu cenu.")
        OutlinedTextField(
            hours, { hours = it }, Modifier.fillMaxWidth(), label = { Text("Hodiny nízkého tarifu") }, isError = low == null,
            supportingText = { Text(if (low == null) "Pište například 12:10-15:07, 0:00-5:07" else "Mimo tyto hodiny platí vysoký tarif.") },
        )
        Text(
            "Nová cena platí pro další tankování. Starší záznamy si nechají cenu, za kterou vznikly.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Změny ceny plynu", style = MaterialTheme.typography.titleSmall)
        Text(
            "Když se cena změnila, zadejte novou s datem, od kterého platí. Každé plnění se pak počítá cenou platnou v den plnění, i zpětně zapsané.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        s.gasPrices.sortedBy { it.from }.forEach { p ->
            val d = java.time.LocalDate.parse(p.from)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("od ${d.dayOfMonth}. ${d.monthValue}. ${d.year}", Modifier.weight(1f))
                Text("${p.price.fmt(3, 0)} ${if (s.priceMode == PriceMode.PER_KWH) "Kč/kWh" else "Kč/m³"}")
                TextButton({ save(s.copy(gasPrices = s.gasPrices - p)) }) { Text("Smazat") }
            }
        }
        OutlinedTextField(periodFrom, { periodFrom = it }, Modifier.fillMaxWidth(), label = { Text("Platí od") }, singleLine = true,
            isError = periodFrom.isNotBlank() && periodDate == null, supportingText = { Text("Například 9.10.2026") })
        NumberField("Cena od tohoto dne", periodPrice, { periodPrice = it }, unit = if (mode == PriceMode.PER_KWH) "Kč/kWh" else "Kč/m³")
        OutlinedButton(
            {
                val from = periodDate!!.toString()
                save(s.copy(gasPrices = s.gasPrices.filter { it.from != from } + PricePeriod(from, periodPrice.num()!!)))
            },
            Modifier.fillMaxWidth(), enabled = periodDate != null && periodPrice.num() != null,
        ) { Text("Přidat změnu ceny") }
        Text("Změny ceny elektřiny", style = MaterialTheme.typography.titleSmall)
        s.electricityPrices.sortedBy { it.from }.forEach { p ->
            val d = java.time.LocalDate.parse(p.from)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("od ${d.dayOfMonth}. ${d.monthValue}. ${d.year}", Modifier.weight(1f))
                Text("${p.price.fmt(2, 0)}${p.low?.let { " / " + it.fmt(2, 0) } ?: ""} Kč/kWh")
                TextButton({ save(s.copy(electricityPrices = s.electricityPrices - p)) }) { Text("Smazat") }
            }
        }
        OutlinedTextField(elFrom, { elFrom = it }, Modifier.fillMaxWidth(), label = { Text("Platí od") }, singleLine = true,
            isError = elFrom.isNotBlank() && elDate == null, supportingText = { Text("Například 1.5.2027") })
        NumberField("Vysoký tarif od tohoto dne", elHigh, { elHigh = it }, unit = "Kč/kWh")
        NumberField("Nízký tarif od tohoto dne", elLowP, { elLowP = it }, unit = "Kč/kWh", hint = "Prázdné, pokud je jen jedna cena.")
        OutlinedButton(
            {
                val from = elDate!!.toString()
                save(s.copy(electricityPrices = s.electricityPrices.filter { it.from != from } + PricePeriod(from, elHigh.num()!!, elLowP.num())))
            },
            Modifier.fillMaxWidth(), enabled = elDate != null && elHigh.num() != null && ok(elLowP),
        ) { Text("Přidat změnu ceny elektřiny") }
        Button(
            { save(s.copy(priceMode = mode, price = gas.num(), kwhPerM3 = heat.num()?.takeIf { it > 0 } ?: s.kwhPerM3, electricityPrice = el.num(), electricityPriceLow = elLow.num(), lowHours = low!!)) },
            Modifier.fillMaxWidth(), enabled = ok(gas, heat, el, elLow) && low != null,
        ) { Text("Uložit ceny") }
    }
}

@Composable
private fun StationSection(data: AppData, save: (SharedSettings) -> Unit) {
    val s = data.settings
    var price by remember(s) { mutableStateOf(s.purchasePrice.edit()) }
    var before by remember(s) { mutableStateOf(s.savedBefore.edit()) }
    var years by remember(s) { mutableStateOf(s.lifetimeYears.edit()) }
    var yearly by remember(s) { mutableStateOf(s.yearlyKg.edit()) }
    var service by remember(s) { mutableStateOf(s.serviceYearly.edit()) }
    var kw by remember(s) { mutableStateOf(s.motorKw.edit()) }
    val summary = s.stationCostPerKg?.let { "Podíl na 1 kg: ${it.fmt(2)} Kč" } ?: "Doplňte pořizovací cenu a roční množství"
    FoldSection("Plnicí stanice", summary, Icons.Filled.LocalGasStation) {
        NumberField("Pořizovací cena", price, { price = it }, unit = "Kč")
        NumberField("Ušetřeno před používáním aplikace", before, { before = it }, unit = "Kč", hint = "Nepovinný odhad, započte se do návratnosti.")
        NumberField("Předpokládaná životnost", years, { years = it }, unit = "let")
        NumberField("Kolik ročně natankujete", yearly, { yearly = it }, unit = "kg", hint = "Na tolik kg se rozpočítá pořizovací cena a servis.")
        NumberField("Servis za rok (olej, filtry)", service, { service = it }, unit = "Kč")
        NumberField("Příkon stanice", kw, { kw = it }, unit = "kW", hint = "Motor má podle výrobce u MCH-10 4 kW a u MCH-14 5,5 kW. Přesněji podle elektroměru.")
        s.stationCostPerKg?.let { ValueRow("Podíl stanice na 1 kg", "${it.fmt(2)} Kč", strong = true) }
        Button(
            {
                save(
                    s.copy(
                        purchasePrice = price.num(), savedBefore = before.num(), lifetimeYears = years.num()?.takeIf { it >= 1 } ?: s.lifetimeYears,
                        yearlyKg = yearly.num(), serviceYearly = service.num(), motorKw = kw.num() ?: s.motorKw,
                    ),
                )
            },
            Modifier.fillMaxWidth(), enabled = ok(price, before, years, yearly, service, kw),
        ) { Text("Uložit stanici") }
    }
}

@Composable
private fun PumpSection(data: AppData, local: LocalPrefs, act: SettingsActions) {
    val s = data.settings
    var name by remember(s) { mutableStateOf(s.pumpName) }
    var price by remember(data.pumpPrice) { mutableStateOf(data.pumpPrice.edit()) }
    var avg by remember(s) { mutableStateOf(s.averagePrice.edit()) }
    var key by remember { mutableStateOf("") }
    var query by remember { mutableStateOf(s.pumpName) }
    var found by remember { mutableStateOf<List<PumpStation>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    FoldSection("Srovnání s pumpou", "${s.pumpName}: ${data.pumpPrice?.let { "${it.fmt(2)} Kč/kg k ${data.pumpPriceDate}" } ?: "bez ceny"}", Icons.Filled.Balance) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Čerpací stanice") }, singleLine = true)
        NumberField("Cena CNG dnes", price, { price = it }, unit = "Kč/kg", hint = "Uloží se do historie cen s dnešním datem.")
        NumberField("Průměr ČR", avg, { avg = it }, unit = "Kč/kg", hint = "Naposledy zadáno ${s.averagePriceDate}")
        Button(
            {
                val d = LocalDate.now()
                price.num()?.takeIf { it != data.pumpPrice }?.let { act.savePumpPrice(PumpPrice(d.toString(), it, "ručně")) }
                if (name.trim() != s.pumpName || avg.num() != s.averagePrice) {
                    act.save(s.copy(pumpName = name.trim(), averagePrice = avg.num(), averagePriceDate = "${d.dayOfMonth}. ${d.monthValue}. ${d.year}"))
                }
            },
            Modifier.fillMaxWidth(), enabled = ok(price, avg),
        ) { Text("Uložit srovnání") }

        Text("Automatická cena z MapaPump", style = MaterialTheme.typography.titleSmall)
        if (!local.hasMapaPump) {
            Text(
                "Cenu může aplikace jednou denně stáhnout z MapaPump.cz. Potřebuje váš osobní klíč: zaregistrujte se zdarma, v profilu otevřete „AI asistenti a API“ a vytvořte klíč. Klíč zůstane zašifrovaný jen v tomto telefonu.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton({ act.openUrl("https://mapapump.cz/") }, Modifier.fillMaxWidth()) { Text("Otevřít MapaPump.cz") }
            OutlinedTextField(
                key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Klíč MapaPump") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Button({ act.setMapaPumpKey(key); key = "" }, Modifier.fillMaxWidth(), enabled = key.length >= 10) { Text("Uložit klíč") }
        } else {
            if (s.pumpStationId == null) Text("Najděte stanici, ze které se má cena brát.")
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Hledat stanici") }, singleLine = true)
            OutlinedButton({
                message = "Hledám…"
                scope.launch {
                    message = try {
                        found = act.searchStations(query)
                        if (found.isEmpty()) "Nic jsem nenašel." else null
                    } catch (e: Exception) {
                        e.message ?: "Hledání se nepovedlo."
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = query.trim().length >= 3) { Text("Najít stanici") }
            found.forEach { st ->
                OutlinedButton({ act.save(s.copy(pumpStationId = st.id)); found = emptyList(); message = "Stanice uložena." }, Modifier.fillMaxWidth()) {
                    Text(st.name + (st.price?.let { " · ${it.fmt(2)} Kč/kg" } ?: ""))
                }
            }
            if (s.pumpStationId != null) {
                Button({
                    message = "Stahuji…"
                    scope.launch { message = act.refreshPump() ?: "Cena stažena." }
                }, Modifier.fillMaxWidth()) { Text("Stáhnout cenu teď") }
            }
            message?.let { Text(it) }
            TextButton({ act.setMapaPumpKey(null) }) { Text("Odebrat klíč z tohoto telefonu") }
        }
    }
}

@Composable
private fun CalibrationSection(data: AppData, save: (SharedSettings) -> Unit) {
    val s = data.settings
    var nominal by remember(s) { mutableStateOf(s.nominalM3PerHour.edit()) }
    var density by remember(s) { mutableStateOf(s.kgPerM3.edit()) }
    val cal = data.calibration()
    FoldSection("Kalibrace", cal?.let { "${it.m3PerHour.fmt(2)} m³/h z ${it.count} plnění" } ?: "Zatím odhad podle katalogu", Icons.Filled.Tune) {
        if (cal != null) {
            ValueRow("Skutečný výkon", "${cal.m3PerHour.fmt(2)} m³ za hodinu", strong = true)
            ValueRow("Z kalibračních plnění", "${cal.count}× (${cal.totalHours.duration()})")
            CalibrationChart(data.finished.filter { it.calibration }, cal)
            cal.perDegree?.let { k ->
                ValueRow("Vliv teploty", "${if (k >= 0) "+" else "−"}${kotlin.math.abs(k).fmt(3)} m³/h na 1 °C")
                listOf(-10.0, 0.0, 10.0, 20.0, 30.0).forEach { t -> ValueRow("   při ${t.fmt(0)} °C", "${cal.rateAt(t).fmt(2)} m³/h") }
            } ?: Text(
                "Vliv teploty se spočítá ze tří kalibrací, mezi kterými je rozdíl teplot aspoň 8 °C.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val timed = data.finished.count { it.readAtStop && it.hours != null }
            ValueRow(
                "1 motohodina trvá ve skutečnosti",
                if (timed == 0) "zatím neměřeno" else "${cal.clockFactor.duration()} (z $timed plnění)",
            )
            Text("Jak dlouho trvá natankovat", style = MaterialTheme.typography.titleSmall)
            listOf(1.0, 5.0, 10.0, 15.0, 20.0).forEach { kg ->
                ValueRow("${kg.fmt(0)} kg (${(kg / s.kgPerM3).fmt(1)} m³)", cal.hoursFor(kg, s.kgPerM3).duration())
            }
            Text("Jednotlivá kalibrační plnění", style = MaterialTheme.typography.titleSmall)
            data.finished.filter { it.calibration && it.gas != null && it.hours != null }.take(5).forEach {
                val clock = it.clockHours?.let { c -> ", mezi odečty ${c.duration()}" } ?: ""
                ValueRow("${it.startedAt.dateTime()}", "${it.gas!!.fmt(2)} m³")
                Text("Chod ${it.hours!!.duration()}$clock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Text("Zatím bez kalibrace. Při plnění vyfoťte na začátku i na konci motohodiny a plynoměr, vypněte kotel a ostatní spotřebiče na plyn a zaškrtněte Kalibrační plnění.")
        }
        Text(
            "Každé další kalibrační plnění výsledek zpřesní. Dlouhé plnění je přesnější než krátké.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        NumberField("Výkon podle katalogu", nominal, { nominal = it }, unit = "m³/h", hint = "Používá se jen do první kalibrace. Katalog MCH-10 uvádí 10, vaše stanice podle starších záznamů dává asi 9.")
        NumberField("Hmotnost 1 m³ plynu", density, { density = it }, unit = "kg", hint = "0,714 odpovídá přepočtu 1 kg = 1,4 m³.")
        Button(
            {
                save(
                    s.copy(
                        nominalM3PerHour = nominal.num()?.takeIf { it > 0 } ?: s.nominalM3PerHour,
                        kgPerM3 = density.num()?.takeIf { it in 0.5..1.0 } ?: s.kgPerM3,
                    ),
                )
            },
            Modifier.fillMaxWidth(), enabled = ok(nominal, density),
        ) { Text("Uložit kalibraci") }
    }
}

@Composable
private fun BackupSection(local: LocalPrefs, act: SettingsActions) {
    var repo by remember(local.dataRepo) { mutableStateOf(local.dataRepo) }
    var token by remember(local.hasToken) { mutableStateOf("") }
    val valid = Regex("[A-Za-z0-9-]+/[A-Za-z0-9._-]+").matches(repo)
    val summary = when {
        !local.hasToken -> "Vypnutá, data jsou jen v telefonu"
        local.syncError != null -> "Vyžaduje pozornost"
        local.lastSync > 0 -> "Naposledy ${local.lastSync.dateTime()}"
        else -> "Zapnutá"
    }
    FoldSection("Záloha na GitHub", summary, Icons.Filled.CloudUpload) {
        if (local.hasToken) {
            ValueRow("Poslední záloha", if (local.lastSync > 0) local.lastSync.dateTime() else "zatím neproběhla")
            local.syncError?.let { Notice(it, warning = true) }
            Button(act.syncNow, Modifier.fillMaxWidth()) { Text("Zálohovat teď") }
            TextButton(act.removeToken) { Text("Vypnout zálohu v tomto telefonu") }
        } else {
            Text("Data se ukládají do soukromého úložiště a oba telefony pak vidí stejné záznamy.")
            Text("1. Založte soukromé úložiště CNG_station-data.")
            OutlinedButton({ act.openUrl("https://github.com/new?owner=Ladirp&name=CNG_station-data&visibility=private") }, Modifier.fillMaxWidth()) { Text("Založit úložiště") }
            Text("2. Vytvořte token. Vyberte „Only select repositories“, úložiště CNG_station-data a u Contents právo „Read and write“.")
            OutlinedButton({ act.openUrl("https://github.com/settings/personal-access-tokens/new") }, Modifier.fillMaxWidth()) { Text("Vytvořit token") }
            Text("3. Token vložte sem. Zůstane zašifrovaný jen v tomto telefonu.")
            OutlinedTextField(repo, { repo = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Úložiště") }, singleLine = true, isError = !valid)
            OutlinedTextField(
                token, { token = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Button({ act.setBackup(repo, token) }, Modifier.fillMaxWidth(), enabled = valid && token.length > 20) { Text("Zapnout zálohu") }
        }
    }
}

@Composable
private fun PlaceSection(s: SharedSettings, save: (SharedSettings) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    FoldSection("Poloha stanice", s.place?.let { "${it.label}, teplota se doplňuje sama" } ?: "Pro automatickou venkovní teplotu", Icons.Filled.Thermostat) {
        Text(
            "Stačí obec, adresu nezadávejte. Při plnění se pro ni stáhne teplota z bezplatné služby Open-Meteo, jiná data se neposílají.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Obec") }, singleLine = true)
        Button(
            {
                message = "Hledám…"
                scope.launch {
                    found = try { Weather.findPlace(query) } catch (e: java.io.IOException) { emptyList() }
                    message = if (found.isEmpty()) "Nic jsem nenašel, zkontrolujte název a připojení." else null
                }
            },
            Modifier.fillMaxWidth(), enabled = query.trim().length >= 2,
        ) { Text("Najít") }
        message?.let { Text(it) }
        found.forEach { p -> OutlinedButton({ save(s.copy(place = p)); found = emptyList(); query = "" }, Modifier.fillMaxWidth()) { Text(p.label) } }
        if (s.place != null) TextButton({ save(s.copy(place = null)) }) { Text("Teplotu nedoplňovat") }
    }
}

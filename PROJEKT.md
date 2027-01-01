# CNG stanice

Android aplikace pro záznam a vyhodnocení tankování CNG z domácí plnicí stanice.

**Stažení:** https://github.com/Ladirp/CNG_station/releases/latest

## Stav
ver.0.16: oprava ztráty cen s datem při synchronizaci, čeká na vyzkoušení v telefonu a první kalibraci.

## Jak se počítá
- Motohodiny: displej ukazuje setiny hodiny (16526.87 h). Verze 0.8 až 0.10 je mylně četly jako hodiny:minuty; ukládalo se ale vždy číslo přesně z displeje, takže stačilo opravit výpočet a záznamy zůstaly beze změny. Režim minut byl ve ver.0.13 odstraněn, starší pole `meterMinutes` v zálohách se ignoruje.
- Teplota se nezadává ručně: při ukončení plnění a při startu aplikace se doplní z Open-Meteo pro obec z nastavení, za dobu od startu po vypnutí podle motohodin (`Session.runSpan`). Při změně časů se stáhne znovu.
- Běžné plnění se zadává jen motohodinami. Plynoměr (hýbe se i kvůli kotli) se zadává jen po zapnutí „Kalibrační měření“, na začátku i na konci, prázdný a povinný. Zápis staršího plnění a oprava hodnot plynoměr dál nabízejí.
- Počáteční motohodiny se předvyplní z konce posledního plnění kohokoli a je potřeba je potvrdit tlačítkem (přepsání nebo fotka platí jako potvrzení): před začátkem plnění se nejdřív stáhne stav z GitHubu (`Repo.syncNow`). Nesedí-li motohodiny s posledním koncem, aplikace upozorní (chybí zápis, nebo plnil někdo jiný).
- Každé uložení hned odešle data na GitHub (WorkManager, `ExistingWorkPolicy.REPLACE`, bez signálu se zkouší znovu).
- m³ = plynoměr (kalibrační plnění), jinak motohodiny × výkon z kalibrace; do první kalibrace odhad z katalogu.
- Výkon z kalibrace = součet m³ / součet motohodin všech kalibračních plnění.
- kg = m³ × 0,714 (lze změnit v nastavení).
- Elektřina: vysoký a nízký tarif (výchozí NT 0:00–5:07 a 12:10–15:07). Kompresor běží od času první fotky tak dlouho, kolik ukážou motohodiny, z toho se určí podíl NT.
- Při ukončení se zaškrtne „Odečítám hned po vypnutí“. Takové plnění měří, kolik skutečného času trvá 1 motohodina (počítá se jen, když existuje aspoň jedna kalibrace plynoměrem). Kalibrace plynoměrem je zvlášť: jen kompresor na plynoměru.
- Čas začátku a konce se bere z fotky (z galerie podle EXIF), ne z ťuknutí na tlačítko.
- Teplota: při ukončení plnění se stáhne z Open-Meteo pro obec z nastavení (posílají se jen souřadnice obce), dá se opravit. Ze 3+ kalibrací s rozdílem teplot ≥ 8 °C se spočítá přímka m³/h podle teploty (omezeno na ±30 %).
- Ceny od dodavatele mohou mít datum platnosti (`gasPrices`, `electricityPrices`). Když nějaké jsou, každé plnění se počítá cenou platnou v den plnění, i zpětně zapsané, a mají přednost před cenou uloženou při zápisu. Konkrétní ceny jsou jen v soukromé záloze.
- Cena = plyn + elektřina (hodiny × příkon) + podíl stanice ((pořizovací cena / životnost + servis) / kg za rok).
- Ceny se k tankování uloží při ukončení, pozdější změna ceny historii nemění.
- Účet Host: ukazuje částku k zaplacení, do návratnosti stanice se nepočítá.

## Kde jsou data
1. v telefonu (`cng-data.json` a předchozí verze),
2. v soukromém úložišti `Ladirp/CNG_station-data` (JSON, CSV pro Excel, fotky),
3. na PC ve složce `data-zaloha` po spuštění `Zaloha_dat_na_PC.ps1`.

Toto úložiště je veřejné, data z tankování sem nepatří (`data-zaloha` je v `.gitignore`).

## Servis kompresoru
Úkony a intervaly (`data/Service.kt`) jsou z návodu výrobce pro MCH-10-14 CNG, tabulka 7.4 a kapitoly 7.6 až 7.11 (manualslib.com, manuál 2422382, je i česky). Čísla dílů jsou z katalogu LP-CNG1014-0415, který poslal Alda. Upozornění je v aplikaci na úvodní obrazovce: desetinu intervalu (5 až 50 h) nebo 30 dní předem.

## Návratnost
Úspora = cena u pumpy − plyn − elektřina (bez hostů) + ušetřeno dříve − zapsané náklady servisu. Odhad data zaplacení: do 60 dní a 5 plnění podle ročního množství z nastavení, pak ze skutečnosti.

## Synchronizace nastavení
Nastavení se mezi telefony slučuje po jednotlivých položkách (`mergeSettings`, mapa `changed` s časem úmyslné změny). Položka, kterou nikdo nezměnil, se vezme z telefonu, kde je vyplněná, takže prázdný telefon nepřepíše ceny z druhého. Při shodném čase změny prázdná hodnota (null, prázdný seznam) nikdy nevyhraje nad vyplněnou: starší verze aplikace neznámé pole zahodí, ale čas jeho změny v mapě `changed` nechá (tak 1. 1. 2027 zmizely ceny s datem). Lidé a auta se jen sčítají.

## Cena u pumpy
Historie cen je v `AppData.pumpHistory` (jedna cena za den, sdílí se zálohou). Aktuální cena = poslední záznam. Automaticky z oficiálního REST API MapaPump.cz (`/stations/search`, `/stations/{id}/prices`): potřebuje osobní klíč uživatele (zdarma 100 dotazů měsíčně, nesdílet), aplikace se ptá nejvýš jednou za 20 hodin. Tvar odpovědi API není zdokumentovaný, čtení je tolerantní a bez skutečného klíče neověřené. Čtení HTML (mbenzin, mapapump) provozovatelé nechtějí, proto se nepoužívá.

## Další uživatelé
Nastavení -> Připojit dalšího uživatele odkazem. Odkaz nese přístup k záloze zašifrovaný kódem (PBKDF2 + AES-GCM), kód se předává zvlášť. Stránka pozvánky je `docs/index.html` (GitHub Pages, větev main, složka /docs).

## Čtení číslic
ML Kit v telefonu: živý obraz i fotka, čtyři úpravy kontrastu, kontrola podle posledního stavu. Živé číslo se nabídne, až se shodne ve více snímcích.

## Sestavení
- Kotlin, Jetpack Compose, Gradle 8.14.3, JDK 21 (ne 25), Android SDK v `C:\Android`.
- `gradlew testDebugUnitTest assembleRelease`; náhledy obrazovek vzniknou v `app/build/screens`.
- Push do `main` spustí GitHub Actions a vydá APK pod značkou `Latest&Greatest`. Číslo verze se počítá z počtu commitů v `main` (ver.0.N: N = commity − 5, versionCode = commity + 96), proto historii `main` nikdy nepřepisovat ani neslučovat.
- Podpis: `app/cng-debug.keystore` je v repozitáři, aby šly verze instalovat přes sebe. Vlastní klíč lze dodat přes `SIGNING_*` secrets.

## Zdroje výchozích hodnot (20. 12. 2026)
- Coltri MCH-10: 10 m³/h, motor 4 kW / 400 V (cngcompany.cz). MCH-14: 14 až 16 m³/h podle prodejce.
- CNG MOL Mohelnice 48,90 Kč/kg (mbenzin.cz), průměr ČR za listopad 2026 49,74 Kč/kg (ČSÚ přes cesko.mynexus.cz).
- Nádrže Octavia 15 kg a Caddy 26 kg jsou odhad, slouží jen k upozornění na překlep.

## Deník
- 2026-12-20: založení projektu, první verze (vydaná ještě jako 1.1).
- 2026-12-20: číslování verzí změněno na ver.0.1, 0.2, …
- 2026-12-20: ver.0.2, nový vzhled ve světlém i tmavém režimu a přepínač režimu v nastavení.
- 2026-12-20: ver.0.3, pozvánka odkazem, přidání uživatele, čtení číslic z živého obrazu.
- 2026-12-20: ver.0.4, dva tarify elektřiny, čas z fotek, doba plnění v kalibraci a odhad během plnění.
- 2026-12-20: ver.0.5, venkovní teplota u plnění, kalibrace podle teploty, přehled plnění podle teploty.
- 2026-12-20: ver.0.5, volba „odečet hned po vypnutí“ u každého plnění pro kalibraci času.
- 2026-12-20: sestavení ver.0.5 na GitHubu spadlo, protože Robolectric nestáhl Android. Doplněna cache, druhý pokus testů a číslování verzí podle posledního vydání.
- 2026-12-20: krátké zavibrování po přečtení číslic z fotky nebo živého obrazu.
- 2026-12-21: číslování podle posledního vydání selhalo (vyšlo 0.1 a 0.2 místo 0.5), nahrazeno počtem commitů.
- 2026-12-21: ver.0.6, návratnost s odhadem zaplacení, servis kompresoru, widget Začít/Ukončit plnění.
- 2026-12-26: ver.0.7, cena u pumpy vždy na úvodní obrazovce, historie cen s grafem, stahování z MapaPump s osobním klíčem.
- 2026-12-27: ver.0.8, motohodiny čtené jako hodiny:minuty, upozornění na koncovku 60 až 99. Ověřeno na Aldových plněních z 27. 9. (9,48 m³/h) a 4. 10. (9,03 m³/h).
- 2026-12-27: výchozí výkon 9 m³/h (podle Aldových plnění, data verze 2 převedou dřívějších 10), zápis staršího plnění v Historii, během plnění odhad nejpozdějšího vypnutí a varování, když přesáhne nízký tarif.
- 2026-12-27: ver.0.9, slučování nastavení po položkách, aby ceny vyplněné na jednom telefonu nepřepsal druhý.
- 2026-12-27: ver.0.10, když se množství nevejde do nádrže, aplikace nabídne auto, do kterého se vejde, i s jeho řidičem (před uložením staršího plnění i u hotového záznamu). V „Opravit hodnoty“ jde změnit osobu a auto.
- 2026-12-30: ver.0.11, motohodiny zpět na setiny hodiny, teplota jen automaticky (i zpětně pro starší plnění), počáteční stav předvyplněný z posledního plnění.
- 2026-12-30: ver.0.12, před plněním stažení stavu z GitHubu, upozornění na nesedící motohodiny, odeslání hned po uložení.
- 2026-12-30: ver.0.13, úklid kódu: odstraněn režim motohodin v minutách, zbytky ručního zadávání teploty, nepoužívané funkce a importy. Data a zálohy se čtou beze změny.
- 2027-01-01: ver.0.14, plynoměr jen u kalibračního měření, potvrzení předvyplněných motohodin. Plnění od ver.0.11 prověřena, žádné nemá jako začátek plynoměru starou předvyplněnou hodnotu.
- 2027-01-01: ver.0.15, ceny plynu a elektřiny s datem platnosti.
- 2027-01-01: ver.0.16, ceny s datem zmizely ze zálohy (telefon se starší verzí je zahodil a ver.0.15 při shodném čase dala přednost prázdnému seznamu). Opraveno slučování, ceny v záloze obnoveny s novým časem změny.

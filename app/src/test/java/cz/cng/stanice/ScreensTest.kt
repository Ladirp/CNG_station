package cz.cng.stanice

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import cz.cng.stanice.data.*
import cz.cng.stanice.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

/** Draws every screen with sample data; pictures are saved to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "cs-w400dp-h1500dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val settings = SharedSettings(price = 1.9, electricityPrice = 6.2, purchasePrice = 180_000.0, yearlyKg = 1200.0, serviceYearly = 2000.0)
    private fun s(id: String, p: String, v: String, at: Long, h: Double, len: Double) =
        Session(id, p, v, at, at + 5_000_000, hoursStart = h, hoursEnd = h + len)
    private val data = AppData(settings = settings, sessions = listOf(
        s("1", "alda", "caddy", day(2026, 8, 3), 100.0, 2.8), s("2", "janca", "octavia", day(2026, 9, 9), 103.0, 1.6),
        s("3", "alda", "caddy", day(2026, 10, 12), 105.0, 3.0).copy(calibration = true, gasStart = 12000.0, gasEnd = 12031.2),
        s("4", "janca", "octavia", day(2026, 11, 2), 108.0, 1.9), s("5", "alda", "caddy", day(2026, 11, 20), 110.0, 2.5),
        s("6", "janca", "octavia", day(2026, 12, 4), 113.0, 1.8), s("7", "alda", "caddy", day(2026, 12, 11), 115.0, 2.9),
        s("8", "host", "host", day(2026, 12, 18), 118.0, 1.5),
    ))
    private val local = LocalPrefs(personId = "alda", hasToken = true, lastSync = day(2026, 12, 20))

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { AppTheme(darkTheme = dark) { Surface(color = MaterialTheme.colorScheme.background, content = content) } }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bmp)) }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val today = LocalDate.of(2026, 12, 20)
    private val repo get() = Repo.get(ApplicationProvider.getApplicationContext())

    @Test fun home() = shot("home") { HomeScreen(data, local, {}, {}, {}, {}, {}) }
    private val serviced = data.copy(service = listOf(
        ServiceRecord("a", "oil", day(2026, 2, 1), 20.0, 1800.0), ServiceRecord("b", "belt", day(2025, 11, 1), 15.0), ServiceRecord("c", "hoses-check", day(2026, 12, 1), 75.0),
        ServiceRecord("d", "separator", day(2026, 2, 1), 20.0)))
    @Test fun service() = shot("servis_tmavy", true) { ServiceScreen(serviced, {}, {}, {}) }
    @Test fun widget() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shot("widget") {
            androidx.compose.ui.viewinterop.AndroidView({ android.widget.FrameLayout(it).apply { addView(FillWidget.views(app, data).apply(it, this)) } }, androidx.compose.ui.Modifier.padding(16.dp).height(70.dp))
        }
    }
    @Test fun homeDark() = shot("home_tmavy", true) { HomeScreen(serviced, local, {}, {}, {}, {}, {}) }
    @Test fun homeNoGasPrice() = shot("home_bez_ceny_plynu", true) { HomeScreen(AppData(), LocalPrefs("alda", hasToken = true), {}, {}, {}, {}, {}) }
    @Test fun homeEmpty() = shot("home_prazdny") { HomeScreen(AppData(), LocalPrefs("janca"), {}, {}, {}, {}, {}) }
    @Test fun homeRunningDark() = shot("home_plneni_tmavy", true) {
        HomeScreen(data.copy(sessions = data.sessions + s("9", "janca", "octavia", day(2026, 12, 20), 119.5, 1.0).copy(endedAt = null, hoursEnd = null)), LocalPrefs("janca"), {}, {}, {}, {}, {})
    }
    @Test fun historyDark() = shot("historie_tmavy", true) { HistoryScreen(data, {}) }
    @Test fun reports() = shot("prehledy") { ReportsScreen(data, {}, today = today) }
    @Test fun reportsDark() = shot("prehledy_tmavy", true) { ReportsScreen(data, {}, today = today) }
    @Test fun settings() = shot("nastaveni") { SettingsScreen(data, local, SettingsActions()) }
    @Test fun settingsDark() = shot("nastaveni_tmavy", true) { SettingsScreen(AppData(), LocalPrefs("alda"), SettingsActions()) }
    @Test fun startDark() {
        shot("zacatek_tmavy", true) { FillScreen(repo, data, null, "alda", {}, {}) }
        // The suggested hour meter has to be confirmed; the gas meter appears only for a calibration.
        rule.onNodeWithText("Souhlasí s displejem").assertIsDisplayed()
        rule.onNodeWithText("Kalibrační měření").assertIsDisplayed()
        rule.onNodeWithText("Plynoměr na začátku").assertDoesNotExist()
    }
    @Test fun welcomeDark() = shot("uvitani_tmavy", true) { WelcomeScreen(AppData().settings.people, false, {}, { _, _ -> }, {}) }
    @Test fun join() = shot("pripojeni") { JoinScreen("", {}, {}, {}) }
    @Test fun calibrationChart() = shot("kalibrace_graf", true) {
        fun k(id: String, d: Int, temp: Double, m3: Double) = Session(id, "alda", "caddy", day(2026, 1 + d, 5), day(2026, 1 + d, 5) + 3_960_000,
            hoursStart = d.toDouble(), hoursEnd = d + 1.0, gasStart = 0.0, gasEnd = m3, calibration = true, temperature = temp)
        val pts = listOf(k("a", 0, -6.0, 10.9), k("b", 1, 2.0, 10.4), k("c", 3, 11.0, 10.1), k("d", 5, 19.0, 9.6), k("e", 6, 24.0, 9.5))
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(16.dp)) { CalibrationChart(pts, calibration(pts)!!) }
    }
    @Test fun backfill() = shot("starsi_plneni", true) { BackfillScreen(data, "alda", {}, {}) }
    @Test fun tooMuchForOctavia() = shot("nevejde_se", true) {
        DetailScreen(null, data, Session("x", "janca", "octavia", day(2026, 10, 4), day(2026, 10, 4) + 10_740_000, hoursStart = 16528.37, hoursEnd = 16531.36, gasStart = 7072.96, gasEnd = 7099.91), {}, {})
    }
    @Test fun guest() {
        shot("host") { DetailScreen(null, data, data.sessions.last(), {}, {}) }
        rule.onNodeWithText("K zaplacení").assertIsDisplayed()
    }
    @Test fun guestDark() = shot("host_tmavy", true) { DetailScreen(null, data, data.sessions.last(), {}, {}) }
}

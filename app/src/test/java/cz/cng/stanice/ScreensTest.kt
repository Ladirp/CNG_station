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

    @Test fun home() = shot("home") { HomeScreen(data, local, {}, {}, {}, {}) }
    @Test fun homeEmptyDark() = shot("home_prazdny", true) { HomeScreen(AppData(), LocalPrefs("janca"), {}, {}, {}, {}) }
    @Test fun reports() = shot("prehledy") { ReportsScreen(data, {}, today = LocalDate.of(2026, 12, 20)) }
    @Test fun reportsDark() = shot("prehledy_tmavy", true) { ReportsScreen(data, {}, today = LocalDate.of(2026, 12, 20)) }
    @Test fun settings() = shot("nastaveni") { SettingsScreen(data, LocalPrefs("alda"), SettingsActions()) }
    @Test fun start() = shot("zacatek") { FillScreen(Repo.get(ApplicationProvider.getApplicationContext()), data, null, "alda", {}, {}) }
    @Test fun guest() {
        shot("host") { DetailScreen(null, data, data.sessions.last(), {}, {}) }
        rule.onNodeWithText("K zaplacení").assertIsDisplayed()
    }
}

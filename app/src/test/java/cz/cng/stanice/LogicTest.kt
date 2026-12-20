package cz.cng.stanice

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import cz.cng.stanice.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

class LogicTest {
    private val set = SharedSettings(price = 2.0, electricityPrice = 6.0, purchasePrice = 150_000.0, lifetimeYears = 15.0, yearlyKg = 1000.0)
    private fun s(id: String, at: Long = day(2026, 12, 1), person: String = "alda") = Session(id, person, "caddy", at, at + 1)

    @Test fun calibrationIsWeightedByHours() {
        val c = calibration(listOf(
            s("a").copy(hoursStart = 100.0, hoursEnd = 102.0, gasStart = 10.0, gasEnd = 30.0, calibration = true),
            s("b").copy(hoursStart = 102.0, hoursEnd = 103.0, gasStart = 30.0, gasEnd = 41.0, calibration = true),
            s("c").copy(hoursStart = 103.0, hoursEnd = 104.0, gasStart = 41.0, gasEnd = 99.0),
        ))!!
        assertEquals(31.0 / 3, c.m3PerHour, 1e-9)
        assertEquals(2, c.count)
    }

    @Test fun fullCostOfOneRefuelling() {
        val r = compute(s("a").copy(hoursStart = 10.0, hoursEnd = 12.0), set, Calibration(10.0, 1, 2.0))!!
        assertEquals(20.0, r.m3, 1e-9)
        assertEquals(14.28, r.kg, 1e-9)
        assertEquals(20 * 2.0 * 10.6, r.gasCost!!, 1e-9)
        assertEquals(2 * 4 * 6.0, r.electricityCost!!, 1e-9)
        assertEquals(14.28 * 10, r.stationCost!!, 1e-9)
        assertEquals(424 + 48 + 142.8, r.fullCost!!, 1e-9)
        assertEquals(Method.CALIBRATED, r.method)
    }

    @Test fun sharedMeterDoesNotBeatCalibration() {
        val x = s("a").copy(hoursStart = 1.0, hoursEnd = 2.0, gasStart = 0.0, gasEnd = 50.0)
        assertEquals(Method.CALIBRATED, compute(x, set, Calibration(10.0, 1, 1.0))!!.method)
        assertEquals(Method.SHARED_METER, compute(x, set, null)!!.method)
        assertNull(compute(s("b"), set, null))
    }

    @Test fun periodsAndTotals() {
        val d = AppData(settings = set, sessions = listOf(
            s("a", day(2026, 9, 30)), s("b", day(2026, 10, 1)), s("c", day(2026, 12, 31)), s("d", day(2027, 1, 1)),
        ).map { it.copy(hoursStart = 0.0, hoursEnd = 1.0) })
        assertEquals(2, d.totals(Period.of(PeriodKind.QUARTER, LocalDate.of(2026, 11, 5))).count)
        assertEquals(1, d.totals(Period.of(PeriodKind.MONTH, LocalDate.of(2026, 12, 5))).count)
        assertEquals(3, d.totals(Period.of(PeriodKind.YEAR, LocalDate.of(2026, 1, 5))).count)
        assertEquals("4. čtvrtletí 2026", Period.of(PeriodKind.QUARTER, LocalDate.of(2026, 11, 5)).title)
    }

    @Test fun ocrReadings() {
        fun best(text: String, k: MeterKind, last: Double?) = OcrParser.candidates(listOf(text), k, last).firstOrNull()
        assertEquals(1234.5, best("1234.5", MeterKind.HOURS, null)!!, 0.0)
        assertEquals(1234.5, best("12345", MeterKind.HOURS, 1233.0)!!, 0.0)
        assertEquals(1205.8, best("l2O5,8 h", MeterKind.HOURS, 1200.0)!!, 0.0)
        assertEquals(12345.678, best("12345678", MeterKind.GAS, null)!!, 0.0)
        assertEquals(12345.678, best("1 2 3 4 5 6 7 8", MeterKind.GAS, 12300.0)!!, 0.0)
        assertNull(best("COLTRI COMPRESSORS", MeterKind.HOURS, null))
    }

    @Test fun mergeKeepsNewestAndDeletions() {
        val old = AppData(sessions = listOf(s("a").copy(updatedAt = 1), s("b").copy(updatedAt = 1)))
        val new = AppData(settings = set.copy(updatedAt = 5), sessions = listOf(s("a").copy(updatedAt = 2, deleted = true)))
        val m = merge(old, new)
        assertEquals(m, merge(new, old))
        assertEquals(listOf("b"), m.visible.map { it.id })
        assertEquals(2.0, m.settings.price!!, 0.0)
    }

    @Test fun invitationNeedsTheRightCode() {
        val access = Access("Ladirp/CNG_station-data", "github_pat_" + "x".repeat(82))
        val inv = Invite.create(access)
        val found = Invite.find("Ahoj, otevři odkaz:\n${inv.link}\n\nDíky")!!
        assertFalse(inv.link.contains("github_pat"))
        assertEquals(access, Invite.open(found, inv.code.lowercase().replace("-", " ")))
        assertNull(Invite.open(found, "AAAA-AAAA"))
        assertNull(Invite.open(found.dropLast(3) + "abc", inv.code))
        assertEquals(found, Invite.find("cngstanice://pripojit#p=$found"))
        assertNull(Invite.find("https://github.com/Ladirp"))
    }

    @Test fun newUserSurvivesChangesOnTheOtherPhone() {
        val base = AppData()
        val added = base.copy(settings = base.settings.copy(updatedAt = 5, people = base.settings.people + Person("petr", "Petr", "auto-p")))
        val priced = base.copy(settings = set.copy(updatedAt = 9))
        val m = merge(added, priced)
        assertEquals(m, merge(priced, added))
        assertEquals(listOf("alda", "janca", "host", "petr"), m.settings.people.map { it.id })
        assertEquals(2.0, m.settings.price!!, 0.0)
    }

    @Test fun liveReadingWaitsUntilItRepeats() {
        val c = LiveConsensus()
        assertNull(c.add(1234.5)); assertNull(c.add(null)); assertNull(c.add(1284.5)); assertNull(c.add(1234.5)); assertNull(c.add(1234.5))
        assertEquals(1234.5, c.add(1234.5)!!, 0.0)
        val shaky = LiveConsensus()
        assertTrue((0 until 10).all { shaky.add(if (it % 2 == 0) 1.0 else 2.0) == null })
    }

    @Test fun releaseIsParsed() {
        val r = parseRelease("""{"body":"CNG stanice v1.7\n\nOprava\n\nversionCode: 107\nversionName: 1.7\n","assets":[{"name":"CNG_stanice.apk","browser_download_url":"https://x/a.apk"}]}""")!!
        assertEquals(Release(107, "1.7", "Oprava", "https://x/a.apk"), r)
    }

    @Test fun twoPhonesShareTheBackup() = FakeGitHub().use { srv ->
        var alda = AppData(settings = set.copy(updatedAt = 3), sessions = listOf(s("a").copy(hoursStart = 1.0, hoursEnd = 2.0, updatedAt = 1)))
        var janca = AppData(sessions = listOf(s("j", person = "janca").copy(updatedAt = 2)))
        syncData(srv.client()) { merge(alda, it).also { m -> alda = m } }
        srv.conflictOnce = true
        syncData(srv.client()) { merge(janca, it).also { m -> janca = m } }
        syncData(srv.client()) { merge(alda, it).also { m -> alda = m } }
        assertEquals(alda, janca)
        assertEquals(2, alda.visible.size)
        val puts = srv.puts
        syncData(srv.client()) { merge(alda, it) }
        assertEquals("beze změny se nic nezapisuje", puts, srv.puts)
        assertTrue(String(srv.files["data/tankovani.csv"]!!).contains("Janča"))
    }

    @Test fun publicOrDamagedBackupIsRefused() = FakeGitHub().use { srv ->
        srv.private = false
        assertTrue(assertThrows(SyncException::class.java) { syncData(srv.client()) { it } }.message!!.contains("veřejné"))
        srv.private = true
        srv.files["data/cng-data.json"] = "{rozbité".toByteArray()
        assertThrows(SyncException::class.java) { syncData(srv.client()) { it } }
        assertEquals(0, srv.puts)
    }
}

class FakeGitHub : AutoCloseable {
    val files = HashMap<String, ByteArray>()
    var private = true
    var conflictOnce = false
    var puts = 0
    private fun sha(b: ByteArray) = b.contentHashCode().toString()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val (code, body) = reply(request.method!!, request.path!!.removePrefix("/repos/o/r").removePrefix("/contents/"), request.body.readUtf8())
                return MockResponse().setResponseCode(code).setBody(Buffer().write(body))
            }
        }
        start()
    }

    private fun reply(method: String, path: String, request: String): Pair<Int, ByteArray> = when {
        path.isEmpty() -> 200 to """{"private":$private}""".toByteArray()
        method == "PUT" -> {
            val content = Regex("\"content\":\"([^\"]*)\"").find(request)!!.groupValues[1]
            val given = Regex("\"sha\":\"([^\"]*)\"").find(request)?.groupValues?.get(1)
            if (conflictOnce || given != files[path]?.let(::sha)) {
                conflictOnce = false
                409 to "{}".toByteArray()
            } else {
                puts++
                files[path] = Base64.getDecoder().decode(content)
                200 to "{}".toByteArray()
            }
        }
        path in files -> 200 to files[path]!!
        files.keys.any { it.startsWith("$path/") } -> 200 to files.filterKeys { it.startsWith("$path/") }
            .map { """{"name":"${it.key.substringAfterLast('/')}","sha":"${sha(it.value)}"}""" }.joinToString(",", "[", "]").toByteArray()
        else -> 404 to "{}".toByteArray()
    }

    fun client() = GitHub("o/r", "t", server.url("/").toString().trimEnd('/'))
    override fun close() = server.shutdown()
}

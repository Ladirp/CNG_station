package cz.cng.stanice

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import cz.cng.stanice.data.*
import cz.cng.stanice.ui.betterCars
import org.junit.Assert.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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

    private fun at(d: Int, h: Int, m: Int) = LocalDate.of(2026, 12, d).atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun lowTariffHours() {
        val low = parseLowHours("12:10 - 15:07, 24:00-5:07")!!
        assertEquals(DEFAULT_LOW_HOURS, low)
        assertEquals(listOf(LowHours(1320, 1440), LowHours(0, 120)).sortedBy { it.from }, parseLowHours("22:00-2:00"))
        assertNull(parseLowHours("12-15"))
        assertTrue(low.isLow(at(1, 12, 10))); assertFalse(low.isLow(at(1, 15, 7))); assertTrue(low.isLow(at(1, 4, 59)))
        assertEquals(0.5, low.lowShare(at(1, 11, 40), at(1, 12, 40)), 1e-9)
        // Over midnight: 23:00-01:00 -> one hour of low tariff.
        assertEquals(0.5, low.lowShare(at(1, 23, 0), at(2, 1, 0)), 1e-9)
        assertEquals(0.0, low.lowShare(at(1, 16, 0), at(1, 18, 0)), 1e-9)
    }

    @Test fun electricityFollowsTariffAndHourMeter() {
        val two = set.copy(electricityPrice = 6.0, electricityPriceLow = 3.0)
        // Started 14:07 in low tariff, motor ran 2 h (one in low, one in high), photo at the end taken at 18:00.
        val x = Session("a", "alda", "caddy", at(3, 14, 7), at(3, 18, 7), hoursStart = 10.0, hoursEnd = 12.0)
        val r = compute(x, two, Calibration(10.0, 1, 1.0))!!
        assertEquals(0.5, r.lowShare, 1e-9)
        assertEquals(8 * 4.5, r.electricityCost!!, 1e-9)
        // A finished refuelling keeps its own prices.
        val kept = compute(x.copy(electricityPrice = 10.0, electricityPriceLow = 10.0), two, Calibration(10.0, 1, 1.0))!!
        assertEquals(80.0, kept.electricityCost!!, 1e-9)
        assertEquals(1.0, Calibration(10.0, 1, 1.0).hoursFor(7.14, 0.714), 1e-9)
    }

    @Test fun stopIsWorkedOutFromCalibratedClock() {
        val c = calibration(listOf(
            Session("k", "alda", "caddy", at(5, 10, 0), at(5, 11, 6), hoursStart = 1.0, hoursEnd = 2.0, gasStart = 0.0, gasEnd = 10.0, calibration = true),
            // Read right at the stop although the boiler ran: counts for time, not for the gas rate.
            Session("t", "alda", "caddy", at(6, 10, 0), at(6, 12, 12), hoursStart = 2.0, hoursEnd = 4.0, gasStart = 10.0, gasEnd = 40.0, readAtStop = true),
            // Read hours later: ignored for time.
            Session("l", "alda", "caddy", at(7, 10, 0), at(7, 20, 0), hoursStart = 4.0, hoursEnd = 5.0),
        ))!!
        assertEquals(1.1, c.clockFactor, 1e-9)
        assertEquals(10.0, c.m3PerHour, 1e-9)
        assertEquals(1.1, c.hoursFor(7.14, 0.714), 1e-9)
        // Started 11:10, the meter ran 3 h = 3 h 18 min real, so the stop was 14:28: 12:10-14:28 is low tariff
        // although the reading was done at 20:00.
        val two = set.copy(electricityPrice = 6.0, electricityPriceLow = 3.0)
        val r = compute(Session("a", "alda", "caddy", at(5, 11, 10), at(5, 20, 0), hoursStart = 2.0, hoursEnd = 5.0), two, c)!!
        assertEquals(138.0 / 198.0, r.lowShare, 1e-9)
    }

    @Test fun weatherAnswersAreRead() {
        val places = parsePlaces("""{"results":[{"name":"Mohelnice","latitude":49.77698,"longitude":16.91946,"admin1":"Olomoucký","admin2":"Šumperk"}]}""")
        assertEquals(Place("Mohelnice", "Šumperk, Olomoucký", 49.77698, 16.91946), places.single())
        assertEquals(emptyList<Place>(), parsePlaces("""{"generationtime_ms":0.1}"""))
        val zone = ZoneId.of("Europe/Prague")
        val w = """{"hourly":{"time":["2026-12-18T11:00","2026-12-18T12:00","2026-12-18T13:00","2026-12-18T14:00"],"temperature_2m":[-6.0,-4.0,-2.0,null]}}"""
        fun t(h: Int, m: Int) = LocalDate.of(2026, 12, 18).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        assertEquals(-3.0, averageTemperature(w, t(11, 30), t(13, 30), zone)!!, 1e-9)
        assertEquals(-4.0, averageTemperature(w, t(12, 10), t(12, 40), zone)!!, 1e-9)
    }

    @Test fun calibrationLearnsTemperature() {
        fun k(id: String, temp: Double, m3: Double) =
            Session(id, "alda", "caddy", at(1, 10, 0), at(1, 11, 0), hoursStart = 0.0, hoursEnd = 1.0, gasStart = 0.0, gasEnd = m3, calibration = true, temperature = temp)
        val c = calibration(listOf(k("a", -5.0, 11.0), k("b", 5.0, 10.0), k("c", 15.0, 9.0)))!!
        assertEquals(-0.1, c.perDegree!!, 1e-9)
        assertEquals(10.5, c.rateAt(0.0), 1e-9)
        assertEquals(10.0, c.rateAt(null), 1e-9)
        val r = compute(Session("x", "alda", "caddy", at(2, 10, 0), at(2, 12, 0), hoursStart = 1.0, hoursEnd = 3.0, temperature = -10.0), set, c)!!
        assertEquals(23.0, r.m3, 1e-9)
        // Too close temperatures: no slope.
        assertNull(calibration(listOf(k("a", 1.0, 11.0), k("b", 3.0, 10.0), k("c", 5.0, 9.0)))!!.perDegree)
    }

    @Test fun serviceIsWatchedByHoursAndYears() {
        val items = listOf(ServiceItem("oil", "Olej", 500.0, 1.0), ServiceItem("belt", "Řemen", 500.0, 1.0), ServiceItem("belt-check", "Kontrola", 250.0, null, "belt"), ServiceItem("x", "Nezapsané", 100.0))
        val d = AppData(
            settings = set.copy(serviceItems = items),
            sessions = listOf(s("a").copy(hoursStart = 1000.0, hoursEnd = 1010.0)),
            service = listOf(ServiceRecord("1", "oil", day(2026, 6, 1), 520.0), ServiceRecord("2", "belt", day(2025, 12, 1), 800.0)),
        )
        val st = d.serviceStatus(LocalDate.of(2026, 12, 21)).associateBy { it.item.id }
        assertEquals(ServiceState.SOON, st["oil"]!!.state)
        assertEquals(10.0, st["oil"]!!.hoursLeft!!, 1e-9)
        assertEquals("rok už uplynul", ServiceState.DUE, st["belt"]!!.state)
        assertEquals("výměna platí i jako kontrola", 40.0, st["belt-check"]!!.hoursLeft!!, 1e-9)
        assertEquals(ServiceState.UNKNOWN, st["x"]!!.state)
        assertEquals("belt", d.serviceStatus(LocalDate.of(2026, 12, 21)).first().item.id)
        val other = AppData(settings = d.settings, service = listOf(ServiceRecord("1", "oil", day(2026, 6, 1), 520.0, updatedAt = 9, deleted = true)))
        assertTrue(merge(d, other).service.first { it.id == "1" }.deleted)
        assertEquals(merge(d, other), merge(other, d))
        assertTrue(DEFAULT_SERVICE.all { i -> i.coveredBy == null || DEFAULT_SERVICE.any { it.id == i.coveredBy } })
    }

    @Test fun paybackOfTheStation() {
        // 10 m3 = 7.14 kg: pump 349.15 Kč, gas 212 Kč, electricity 24 Kč.
        val one = 7.14 * 48.9 - 212 - 24
        val x = s("a", day(2026, 12, 1)).copy(hoursStart = 1.0, hoursEnd = 2.0)
        val guest = s("g", day(2026, 12, 2), "host").copy(hoursStart = 2.0, hoursEnd = 9.0)
        val d = AppData(settings = set.copy(savedBefore = 1000.0, nominalM3PerHour = 10.0), sessions = listOf(x, guest), service = listOf(ServiceRecord("1", "oil", day(2026, 12, 3), 2.0, 500.0)))
        val p = d.payback(LocalDate.of(2026, 12, 21))!!
        assertEquals(one + 1000 - 500, p.saved, 1e-6)
        assertFalse(p.fromRecords)
        assertEquals(one / 7.14 * 1000, p.perYear!!, 1e-6)
        assertTrue(p.paidOn!! > LocalDate.of(2030, 1, 1))
        assertNull(d.copy(settings = d.settings.copy(purchasePrice = null)).payback())
    }

    @Test fun pumpPricesAreKeptPerDay() {
        val a = listOf(PumpPrice("2026-12-20", 48.9, "ručně", 1), PumpPrice("2026-12-27", 47.9, "MapaPump", 5))
        val b = listOf(PumpPrice("2026-12-27", 48.5, "ručně", 9), PumpPrice("2026-12-24", 49.9, "MapaPump", 2))
        val m = mergePumpHistory(a, b)
        assertEquals(listOf("2026-12-20", "2026-12-24", "2026-12-27"), m.map { it.date })
        assertEquals(48.5, m.last().price, 0.0)
        assertEquals(m, mergePumpHistory(b, a))
        assertEquals(48.5, AppData(pumpHistory = m).pumpPrice!!, 0.0)
        assertEquals("27. 12. 2026", AppData(pumpHistory = m).pumpPriceDate)
    }

    @Test fun mapaPumpAnswersAreRead() {
        assertEquals(48.9, parseCngPrice("""{"data":{"station":{"id":1142,"name":"MOL"},"prices":{"natural95":{"price":39.1},"cng":{"price":48.9,"age_hours":5}}}}""")!!, 0.0)
        assertEquals(48.9, parseCngPrice("""{"data":{"prices":[{"fuel":"diesel","price":40.9},{"fuel":"CNG","price_czk":"48,90"}]}}""")!!, 0.0)
        assertEquals(48.9, parseCngPrice("""{"data":{"prices":{"cng":48.9}}}""")!!, 0.0)
        assertNull(parseCngPrice("""{"data":{"prices":{"natural95":{"price":39.1}}}}"""))
        val st = parseStations("""{"data":[{"id":1142,"brand":"MOL","city":"Mohelnice","address":"Třebovská","prices":{"cng":{"price":48.9}}},{"id":7,"name":"Orlen"}],"meta":{"request_id":"x"}}""")
        assertEquals(listOf(1142, 7), st.map { it.id })
        assertEquals("MOL, Mohelnice, Třebovská", st[0].name)
        assertEquals(48.9, st[0].price!!, 0.0)
    }

    @Test fun hourMeterCountsHundredths() {
        val s = Session("a", "alda", "caddy", at(1, 9, 12), at(1, 12, 0), hoursStart = 16574.24, hoursEnd = 16576.87, gasStart = 0.0, gasEnd = 25.0)
        assertEquals(2.63, s.hours!!, 1e-9)
        val (from, to) = s.runSpan(1.0)
        assertEquals(at(1, 9, 12), from)
        assertEquals((at(1, 9, 12) + 2.63 * 3_600_000), to.toDouble(), 2.0)
        // A reading made long after the stop does not stretch the span.
        assertEquals(to, s.copy(endedAt = at(1, 20, 0)).runSpan(1.0).second)
        // Written in afterwards with the gas meter only: the run is estimated from the gas.
        val back = Session("b", "janca", "octavia", at(2, 12, 18), at(2, 12, 19), gasStart = 6906.752, gasEnd = 6927.73)
        assertEquals(at(2, 12, 18) + 20.978 / 9.0 * 3_600_000, back.runSpan(1.0, 9.0).second.toDouble(), 2.0)
    }

    @Test fun oldDataGetsTheMeasuredDefault() {
        assertEquals(9.0, AppData(version = 1, settings = SharedSettings(nominalM3PerHour = 10.0)).migrate().settings.nominalM3PerHour, 0.0)
        assertEquals(12.0, AppData(version = 1, settings = SharedSettings(nominalM3PerHour = 12.0)).migrate().settings.nominalM3PerHour, 0.0)
        val v2 = AppData(settings = SharedSettings(nominalM3PerHour = 10.0))
        assertEquals("changed by the user later, kept", 10.0, v2.migrate().settings.nominalM3PerHour, 0.0)
    }

    @Test fun updateFromVersion07KeepsEverything() {
        // What ver.0.7 wrote: no meterMinutes, version 1, the user's own prices.
        val old = """{"version":1,"settings":{"updatedAt":5,"priceMode":"PER_KWH","price":2.35,"kwhPerM3":10.55,"electricityPrice":6.1,
            "electricityPriceLow":3.2,"purchasePrice":185000.0,"nominalM3PerHour":10.0,"pumpName":"MOL Mohelnice"},
            "sessions":[{"id":"s1","personId":"alda","vehicleId":"caddy","startedAt":1,"endedAt":2,"hoursStart":16524.01,"hoursEnd":16526.30,
            "pricePerM3":24.8,"updatedAt":3}],"pumpHistory":[{"date":"2026-12-26","price":48.9,"source":"ručně"}]}"""
        val d = json.decodeFromString<AppData>(old).migrate()
        assertEquals(2.35, d.settings.price!!, 0.0)
        assertEquals(10.55, d.settings.kwhPerM3, 0.0)
        assertEquals(6.1, d.settings.electricityPrice!!, 0.0)
        assertEquals(3.2, d.settings.electricityPriceLow!!, 0.0)
        assertEquals(185000.0, d.settings.purchasePrice!!, 0.0)
        assertEquals(5L, d.settings.updatedAt)
        assertEquals(9.0, d.settings.nominalM3PerHour, 0.0)
        assertEquals("stored readings are not converted", 16526.30, d.sessions.single().hoursEnd!!, 0.0)
        assertEquals(24.8, d.sessions.single().pricePerM3!!, 0.0)
        // A phone that already has newer prices keeps them when the old backup arrives.
        val mine = d.copy(settings = d.settings.copy(price = 2.5, updatedAt = 9))
        assertEquals(2.5, merge(mine, json.decodeFromString<AppData>(old).migrate()).settings.price!!, 0.0)
    }

    @Test fun pricesFromTheOtherPhoneAreNotWiped() {
        val base = SharedSettings()
        // Janča fills in the prices, Alda later changes only the place on his phone.
        val janca = base.copy(price = 2.35, electricityPrice = 6.1).changedSince(base, 100)
        val alda = base.copy(place = Place("Obec", "", 50.0, 15.0)).changedSince(base, 200)
        val m = mergeSettings(alda, janca)
        assertEquals(2.35, m.price!!, 0.0)
        assertEquals(6.1, m.electricityPrice!!, 0.0)
        assertEquals("Obec", m.place!!.name)
        assertEquals(m, mergeSettings(janca, alda))
        // A later change on purpose wins, also clearing a value.
        val cleared = m.copy(electricityPrice = null).changedSince(m, 300)
        assertNull(mergeSettings(cleared, janca).electricityPrice)
        // Untouched settings on an older phone: the filled-in value is kept even if the empty phone is newer.
        val empty = base.copy(updatedAt = 500)
        val filled = base.copy(price = 2.0, updatedAt = 50)
        assertEquals(2.0, mergeSettings(empty, filled).price!!, 0.0)
    }

    @Test fun tooMuchForTheCarOffersAnother() {
        val d = AppData()
        val moved = d.betterCars("octavia", 19.2)
        assertEquals(listOf("caddy"), moved.map { it.first.id })
        assertEquals("alda", moved.single().second!!.id)
        assertTrue(d.betterCars("octavia", 12.0).isEmpty())
        assertTrue("nothing fits, nothing offered", d.betterCars("octavia", 40.0).isEmpty())
        assertTrue("the guest car has no known tank", d.betterCars("host", 40.0).isEmpty())
    }

    @Test fun albasRefuellingsInHundredths() {
        // Alda's refuelling of 4. 10.: the hour meter in hundredths of an hour.
        val oct = Session("b", "alda", "caddy", at(2, 12, 38), at(2, 15, 37), hoursStart = 16528.37, hoursEnd = 16531.36, gasStart = 7072.96, gasEnd = 7099.91, calibration = true)
        assertEquals(2.99, oct.hours!!, 1e-9)
        assertEquals(9.013, calibration(listOf(oct))!!.m3PerHour, 1e-3)
        // An older backup that still says minutes reads the same, the field is simply ignored.
        val old = json.decodeFromString<AppData>("""{"version":2,"settings":{"meterMinutes":true},"sessions":[]}""").migrate()
        assertEquals(3, old.version)
    }

    @Test fun pricesFollowTheRefuellingDate() {
        val s = set.copy(
            price = 9.0, kwhPerM3 = 10.0,
            gasPrices = listOf(PricePeriod("2026-01-01", 2.0), PricePeriod("2026-10-09", 1.0)),
            electricityPrices = listOf(PricePeriod("2026-01-01", 6.0, 3.0), PricePeriod("2027-05-01", 8.0, 4.0)),
        )
        assertEquals(20.0, s.pricePerM3At("2026-10-08")!!, 1e-9)
        assertEquals(10.0, s.pricePerM3At("2026-10-09")!!, 1e-9)
        assertEquals("before the first period the oldest one applies", 20.0, s.pricePerM3At("2025-06-01")!!, 1e-9)
        assertEquals(6.0 to 3.0, s.electricityAt("2027-04-30"))
        assertEquals(8.0 to 4.0, s.electricityAt("2027-05-01"))
        // A refuelling saved with an old price is counted with the price of its day.
        val cal = Calibration(10.0, 1, 1.0)
        val before = Session("a", "alda", "caddy", at(8, 16, 0), at(8, 17, 0), hoursStart = 1.0, hoursEnd = 2.0, pricePerM3 = 99.0)
        val oct = before.copy(startedAt = LocalDate.of(2026, 10, 8).atTime(16, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        assertEquals(10 * 20.0, compute(oct, s, cal)!!.gasCost!!, 1e-9)
        assertEquals(10 * 10.0, compute(oct.copy(startedAt = oct.startedAt + 86_400_000), s, cal)!!.gasCost!!, 1e-9)
        // Without periods nothing changes: the saved price applies.
        assertEquals(10 * 99.0, compute(before, set.copy(price = 9.0), cal)!!.gasCost!!, 1e-9)
    }

    @Test fun anOldPhoneDoesNotWipeDatedPrices() {
        val periods = listOf(PricePeriod("2026-01-01", 2.0), PricePeriod("2026-10-09", 1.5))
        val backup = SharedSettings().copy(gasPrices = periods).changedSince(SharedSettings(), 100)
        // What a phone with ver.0.14 writes: it does not know the field, but keeps its time of change.
        val old = json.encodeToJsonElement(SharedSettings.serializer(), backup).jsonObject.let { JsonObject(it - "gasPrices") }
        val fromOldPhone = json.decodeFromJsonElement(SharedSettings.serializer(), old)
        assertTrue(fromOldPhone.gasPrices.isEmpty())
        assertEquals(100L, fromOldPhone.changed["gasPrices"])
        // The phone that still has them, and one that lost them: the filled list wins both ways.
        assertEquals(periods, mergeSettings(fromOldPhone, backup).gasPrices)
        assertEquals(periods, mergeSettings(backup, fromOldPhone).gasPrices)
        // Deleting on purpose later still works.
        val cleared = backup.copy(gasPrices = emptyList()).changedSince(backup, 200)
        assertTrue(mergeSettings(cleared, backup).gasPrices.isEmpty())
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

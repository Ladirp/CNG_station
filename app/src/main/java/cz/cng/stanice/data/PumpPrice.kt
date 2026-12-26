package cz.cng.stanice.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** CNG price at the filling station on one day. */
@Serializable
data class PumpPrice(val date: String, val price: Double, val source: String, val at: Long = 0)

/** Prices checked by hand while the app was being made. */
val PUMP_HISTORY_SEED = listOf(
    PumpPrice("2026-12-20", 48.90, "ručně podle mbenzin.cz"),
    PumpPrice("2026-12-26", 48.90, "ručně podle mapapump.cz"),
)

/** One price a day: the newest record of that day wins. */
fun mergePumpHistory(a: List<PumpPrice>, b: List<PumpPrice>): List<PumpPrice> =
    (a + b).groupBy { it.date }.map { (_, v) -> v.maxWith(compareBy({ it.at }, { it.source }, { it.price })) }.sortedBy { it.date }

val AppData.pumpPrice: Double? get() = pumpHistory.lastOrNull()?.price ?: settings.pumpPrice
val AppData.pumpPriceDate: String?
    get() = pumpHistory.lastOrNull()?.date?.let { d -> d.split('-').let { "${it[2].toInt()}. ${it[1].toInt()}. ${it[0]}" } }

class PumpStation(val id: Int, val name: String, val price: Double?)

class MapaPumpException(message: String) : Exception(message)

/**
 * Official MapaPump.cz REST API. It needs the user's own key; the free plan allows 100 requests a month,
 * so the app asks at most once a day. The answer format is described only loosely, hence the tolerant reading.
 */
object MapaPump {
    private const val BASE = "https://mapapump.cz/api/v1"

    suspend fun search(key: String, query: String): List<PumpStation> = withContext(Dispatchers.IO) {
        parseStations(get(key, "$BASE/stations/search?query=${URLEncoder.encode(query, "UTF-8")}&fuel=cng&limit=8"))
    }

    suspend fun price(key: String, stationId: Int): Double = withContext(Dispatchers.IO) {
        parseCngPrice(get(key, "$BASE/stations/$stationId/prices"))
            ?: throw MapaPumpException("Stanice teď cenu CNG neuvádí")
    }

    private fun get(key: String, url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "CNG-stanice")
            return when (val code = c.responseCode) {
                200 -> c.inputStream.use { it.readBytes().decodeToString() }
                401, 403 -> throw MapaPumpException("Klíč MapaPump neplatí")
                429 -> throw MapaPumpException("Vyčerpaný limit dotazů MapaPump")
                else -> throw IOException("MapaPump odpověděl chybou $code")
            }
        } finally {
            c.disconnect()
        }
    }
}

private fun JsonElement.walk(): Sequence<Pair<String?, JsonElement>> = sequence {
    when (val e = this@walk) {
        is JsonObject -> e.forEach { (k, v) -> yield(k to v); yieldAll(v.walk()) }
        is JsonArray -> e.forEach { yield(null to it); yieldAll(it.walk()) }
        else -> Unit
    }
}

private fun JsonElement.number(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.replace(',', '.').toDoubleOrNull() }

/** First number that looks like a price of CNG, in Kč per kg. */
private fun JsonElement.cng(): Double? {
    val o = this as? JsonObject
    if (o != null) {
        for (k in listOf("price", "price_czk", "cena", "value", "amount")) o[k]?.number()?.let { return it }
        o.values.firstNotNullOfOrNull { it.number() }?.let { return it }
    }
    return number()
}

fun parseCngPrice(text: String): Double? {
    val root = json.parseToJsonElement(text)
    root.walk().forEach { (k, v) ->
        // {"cng": {"price": 48.9}} or {"cng": 48.9}
        if (k != null && k.contains("cng", ignoreCase = true)) v.cng()?.takeIf { it in 10.0..200.0 }?.let { return it }
        // [{"fuel": "cng", "price": 48.9}]
        if (v is JsonObject && v.values.any { (it as? JsonPrimitive)?.content.equals("cng", ignoreCase = true) }) {
            v.cng()?.takeIf { it in 10.0..200.0 }?.let { return it }
        }
    }
    return null
}

fun parseStations(text: String): List<PumpStation> =
    json.parseToJsonElement(text).walk().mapNotNull { (_, v) ->
        val o = v as? JsonObject ?: return@mapNotNull null
        val id = (o["id"] ?: o["station_id"])?.let { (it as? JsonPrimitive)?.intOrNull } ?: return@mapNotNull null
        val name = listOf("name", "brand", "city", "address", "street").mapNotNull { (o[it] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
            .distinct().joinToString(", ").ifBlank { return@mapNotNull null }
        PumpStation(id, name, parseCngPrice(o.toString()))
    }.distinctBy { it.id }.toList()

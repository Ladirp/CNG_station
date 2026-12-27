package cz.cng.stanice.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Where the station stands; only these coordinates are sent to the weather service. */
@Serializable
data class Place(val name: String, val region: String, val lat: Double, val lon: Double) {
    val label get() = if (region.isBlank()) name else "$name ($region)"
}

/** Outdoor temperature from Open-Meteo: free, no account, nothing but the coordinates is sent. */
object Weather {
    suspend fun findPlace(name: String): List<Place> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        parsePlaces(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=6&language=cs&countryCode=CZ"))
    }

    /** Average temperature while the compressor ran, or null when the service cannot be reached. */
    suspend fun temperature(place: Place, from: Long, to: Long): Double? = withContext(Dispatchers.IO) {
        val zone = ZoneId.of("Europe/Prague")
        val d1 = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val d2 = Instant.ofEpochMilli(maxOf(from, to)).atZone(zone).toLocalDate()
        try {
            // The forecast service keeps about three months, older days come from the archive.
            val old = d1.isBefore(java.time.LocalDate.now(zone).minusDays(80))
            val host = if (old) "https://archive-api.open-meteo.com/v1/archive" else "https://api.open-meteo.com/v1/forecast"
            val text = get(
                "$host?latitude=${"%.2f".format(java.util.Locale.ROOT, place.lat)}" +
                    "&longitude=${"%.2f".format(java.util.Locale.ROOT, place.lon)}&hourly=temperature_2m" +
                    "&start_date=$d1&end_date=$d2&timezone=Europe%2FPrague",
            )
            averageTemperature(text, from, to, zone)
        } catch (e: IOException) {
            null
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.setRequestProperty("User-Agent", "CNG-stanice")
            if (c.responseCode != 200) throw IOException("Chyba ${c.responseCode}")
            return c.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            c.disconnect()
        }
    }
}

fun parsePlaces(text: String): List<Place> =
    (json.parseToJsonElement(text).jsonObject["results"]?.jsonArray ?: emptyList()).map {
        val o = it.jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.content ?: ""
        Place(s("name"), listOf(s("admin2"), s("admin1")).filter(String::isNotBlank).distinct().joinToString(", "),
            o["latitude"]!!.jsonPrimitive.content.toDouble(), o["longitude"]!!.jsonPrimitive.content.toDouble())
    }

/** Mean of the hourly values between [from] and [to]; the nearest hour when the run was shorter. */
fun averageTemperature(text: String, from: Long, to: Long, zone: ZoneId): Double? {
    val hourly = json.parseToJsonElement(text).jsonObject["hourly"] as? JsonObject ?: return null
    val times = hourly["time"]!!.jsonArray.map { LocalDateTime.parse(it.jsonPrimitive.content).atZone(zone).toInstant().toEpochMilli() }
    val values = hourly["temperature_2m"]!!.jsonArray.map { it.jsonPrimitive.doubleOrNull }
    val points = times.zip(values).filter { it.second != null }
    if (points.isEmpty()) return null
    val inside = points.filter { it.first in from..maxOf(from, to) }
    if (inside.isNotEmpty()) return Math.round(inside.sumOf { it.second!! } / inside.size * 10) / 10.0
    return points.minBy { kotlin.math.abs(it.first - from) }.second
}

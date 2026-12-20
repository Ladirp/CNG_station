package cz.cng.stanice.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

class SyncException(message: String) : Exception(message)

class HttpReply(val code: Int, val body: ByteArray) {
    val text get() = String(body)
}

/** The few GitHub calls needed for the data backup. [base] is replaced in tests. */
class GitHub(private val repo: String, private val token: String, private val base: String = "https://api.github.com") {

    fun checkRepo() {
        val r = call("GET", "/repos/$repo")
        when (r.code) {
            200 -> Unit
            401 -> throw SyncException("GitHub token neplatí nebo vypršel")
            404 -> throw SyncException("Úložiště $repo neexistuje nebo k němu token nemá přístup")
            else -> throw SyncException("GitHub odpověděl chybou ${r.code}")
        }
        val private = json.parseToJsonElement(r.text).jsonObject["private"]?.jsonPrimitive?.content == "true"
        if (!private) throw SyncException("Úložiště $repo je veřejné. Data se zálohují jen do soukromého.")
    }

    /** File name to sha. */
    fun list(dir: String): Map<String, String> {
        val r = call("GET", "/repos/$repo/contents/$dir")
        if (r.code == 404) return emptyMap()
        if (r.code != 200) throw SyncException("Zálohu nelze načíst (chyba ${r.code})")
        return json.parseToJsonElement(r.text).jsonArray.associate {
            it.jsonObject["name"]!!.jsonPrimitive.content to it.jsonObject["sha"]!!.jsonPrimitive.content
        }
    }

    fun read(path: String): ByteArray? {
        val r = call("GET", "/repos/$repo/contents/$path", accept = "application/vnd.github.raw+json")
        if (r.code == 404) return null
        if (r.code != 200) throw SyncException("Zálohu nelze načíst (chyba ${r.code})")
        return r.body
    }

    /** Returns false when someone else changed the file meanwhile. */
    fun write(path: String, content: ByteArray, sha: String?, message: String): Boolean {
        val body = JsonObject(
            buildMap {
                put("message", JsonPrimitive(message))
                put("content", JsonPrimitive(Base64.getEncoder().encodeToString(content)))
                if (sha != null) put("sha", JsonPrimitive(sha))
            },
        )
        val r = call("PUT", "/repos/$repo/contents/$path", body.toString().toByteArray())
        return when (r.code) {
            200, 201 -> true
            409, 422 -> false
            403, 404 -> throw SyncException("Token nemá právo zapisovat (Contents: Read and write)")
            else -> throw SyncException("Zálohu nelze uložit (chyba ${r.code})")
        }
    }

    private fun call(method: String, path: String, body: ByteArray? = null, accept: String = "application/vnd.github+json"): HttpReply {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.useCaches = false
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("User-Agent", "CNG-stanice")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val stream = if (code < 400) c.inputStream else c.errorStream
            return HttpReply(code, stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            c.disconnect()
        }
    }
}

/**
 * Two-way sync: reads the backup, merges it with the phone and writes the result back.
 * [mergeLocal] stores the remote data in the phone and returns the merged state.
 */
fun syncData(gh: GitHub, mergeLocal: (AppData) -> AppData) {
    gh.checkRepo()
    repeat(5) {
        val files = gh.list("data")
        val remote = if ("cng-data.json" in files) {
            val raw = gh.read("data/cng-data.json") ?: throw SyncException("Zálohu nelze načíst")
            try {
                json.decodeFromString<AppData>(String(raw))
            } catch (e: Exception) {
                throw SyncException("Soubor se zálohou je poškozený, nepřepisuji ho")
            }
        } else {
            AppData()
        }
        val merged = mergeLocal(remote)
        val same = "cng-data.json" in files && merged == remote
        if (same && "tankovani.csv" in files) return
        val ok = same || gh.write(
            "data/cng-data.json",
            json.encodeToString(AppData.serializer(), merged).toByteArray(),
            files["cng-data.json"],
            "Záloha tankování",
        )
        if (ok && gh.write("data/tankovani.csv", merged.toCsv().toByteArray(), files["tankovani.csv"], "Přehled pro Excel")) return
    }
    throw SyncException("Záloha se nepodařila, zkusím to později")
}

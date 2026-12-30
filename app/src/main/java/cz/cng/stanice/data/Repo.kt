package cz.cng.stanice.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import cz.cng.stanice.FillWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

enum class ThemeMode(val label: String) { SYSTEM("Auto"), LIGHT("Světlý"), DARK("Tmavý") }

/** Values that belong to this phone only and never leave it. */
data class LocalPrefs(
    val personId: String? = null,
    val dataRepo: String = "Ladirp/CNG_station-data",
    val hasToken: Boolean = false,
    val dynamicColor: Boolean = false,
    val hasMapaPump: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val lastSync: Long = 0,
    val syncError: String? = null,
)

/** Single source of truth. Every change is written to the phone before anything else happens. */
class Repo private constructor(private val context: Context) {
    private val file = File(context.filesDir, "cng-data.json")
    private val backup = File(context.filesDir, "cng-data.bak.json")
    private val prefs = context.getSharedPreferences("local", Context.MODE_PRIVATE)
    val photoDir = File(context.filesDir, "photos").apply { mkdirs() }

    private val _data = MutableStateFlow(load().also { HourMeter.minutes = it.settings.meterMinutes })
    val data: StateFlow<AppData> = _data

    private val _local = MutableStateFlow(
        LocalPrefs(
            personId = prefs.getString("person", null),
            dataRepo = prefs.getString("repo", null) ?: LocalPrefs().dataRepo,
            hasToken = prefs.contains("token"),
            dynamicColor = prefs.getBoolean("dynamic", false),
            hasMapaPump = prefs.contains("mapapump"),
            theme = ThemeMode.entries.find { it.name == prefs.getString("theme", null) } ?: ThemeMode.SYSTEM,
            lastSync = prefs.getLong("lastSync", 0),
            syncError = prefs.getString("syncError", null),
        ),
    )
    val local: StateFlow<LocalPrefs> = _local

    private fun load(): AppData {
        for (f in listOf(file, backup)) {
            if (!f.exists()) continue
            try {
                return json.decodeFromString<AppData>(f.readText()).migrate()
            } catch (e: Exception) {
                // Keep the unreadable file for recovery instead of overwriting it.
                f.copyTo(File(context.filesDir, f.name + ".poskozeno-" + System.currentTimeMillis()), overwrite = true)
            }
        }
        return AppData()
    }

    @Synchronized
    private fun write(new: AppData) {
        if (new == _data.value) return
        val tmp = File(context.filesDir, "cng-data.tmp")
        tmp.outputStream().use {
            it.write(json.encodeToString(AppData.serializer(), new).toByteArray())
            it.fd.sync()
        }
        if (file.exists()) file.copyTo(backup, overwrite = true)
        check(tmp.renameTo(file)) { "Data se nepodařilo uložit" }
        HourMeter.minutes = new.settings.meterMinutes
        _data.value = new
        FillWidget.refresh(context, new)
    }

    @Synchronized
    fun save(session: Session) {
        val s = session.copy(updatedAt = System.currentTimeMillis())
        val d = _data.value
        write(d.copy(sessions = d.sessions.filter { it.id != s.id } + s))
        SyncWorker.enqueue(context)
    }

    @Synchronized
    fun saveService(records: List<ServiceRecord>) {
        val now = System.currentTimeMillis()
        val d = _data.value
        val ids = records.map { it.id }.toSet()
        write(d.copy(service = d.service.filter { it.id !in ids } + records.map { it.copy(updatedAt = now) }))
        SyncWorker.enqueue(context)
    }

    @Synchronized
    fun savePumpPrice(price: PumpPrice) {
        val d = _data.value
        write(d.copy(pumpHistory = mergePumpHistory(d.pumpHistory, listOf(price.copy(at = System.currentTimeMillis())))))
        SyncWorker.enqueue(context)
    }

    fun setMapaPumpKey(key: String?) {
        prefs.edit { if (key == null) remove("mapapump") else putString("mapapump", encrypt(key)) }
        _local.value = _local.value.copy(hasMapaPump = key != null)
    }

    fun mapaPumpKey(): String? = prefs.getString("mapapump", null)?.let { runCatching { decrypt(it) }.getOrNull() }

    /** Asks MapaPump at most once a day, so the free 100 requests a month are never used up. */
    suspend fun refreshPumpPrice(force: Boolean = false): String? {
        val key = mapaPumpKey() ?: return null
        val station = _data.value.settings.pumpStationId ?: return "Vyberte stanici"
        val last = prefs.getLong("pumpAsked", 0)
        if (!force && System.currentTimeMillis() - last < 20 * 3_600_000L) return null
        prefs.edit { putLong("pumpAsked", System.currentTimeMillis()) }
        return try {
            val price = MapaPump.price(key, station)
            savePumpPrice(PumpPrice(java.time.LocalDate.now().toString(), price, "MapaPump"))
            null
        } catch (e: MapaPumpException) {
            e.message
        } catch (e: java.io.IOException) {
            "Cenu se nepodařilo stáhnout, zkuste to později"
        }
    }

    /**
     * Fetches the outdoor temperature for refuellings that have none, or whose times were corrected since.
     * A few per run, the rest next time. Returns how many were filled in.
     */
    suspend fun fillTemperatures(limit: Int = 12): Int {
        val d = _data.value
        val place = d.settings.place ?: return 0
        val cal = d.calibration()
        val factor = cal?.clockFactor ?: 1.0
        val rate = cal?.m3PerHour ?: d.settings.nominalM3PerHour
        var done = 0
        for (s in d.finished) {
            if (done >= limit) break
            val (from, to) = s.runSpan(factor, rate)
            val span = "$from-$to"
            if (s.temperature != null && s.temperatureSpan == span) continue
            val t = Weather.temperature(place, from, to) ?: continue
            val now = _data.value.sessions.find { it.id == s.id } ?: continue
            save(now.copy(temperature = t, temperatureSpan = span))
            done++
        }
        return done
    }

    /** Syncs right now and returns an error text, or null when the phone has the newest data. */
    suspend fun syncNow(): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val token = token() ?: return@withContext "Záloha na GitHub není zapnutá"
        try {
            syncData(GitHub(_local.value.dataRepo, token), ::mergeRemote)
            syncResult(null)
            null
        } catch (e: SyncException) {
            syncResult(e.message)
            e.message
        } catch (e: java.io.IOException) {
            SyncWorker.enqueue(context)
            "Bez připojení, stav je jen z tohoto telefonu"
        }
    }

    @Synchronized
    fun saveSettings(settings: SharedSettings) {
        val d = _data.value
        write(d.copy(settings = settings.changedSince(d.settings, System.currentTimeMillis())))
        SyncWorker.enqueue(context)
    }

    /** Merges remote data in and returns the result. */
    @Synchronized
    fun mergeRemote(remote: AppData): AppData {
        val merged = merge(_data.value, remote.migrate())
        write(merged)
        return merged
    }

    fun setPerson(id: String) {
        prefs.edit { putString("person", id) }
        _local.value = _local.value.copy(personId = id)
    }

    fun setDynamicColor(on: Boolean) {
        prefs.edit { putBoolean("dynamic", on) }
        _local.value = _local.value.copy(dynamicColor = on)
    }

    fun setTheme(mode: ThemeMode) {
        prefs.edit { putString("theme", mode.name) }
        _local.value = _local.value.copy(theme = mode)
    }

    fun setBackup(repo: String, token: String?) {
        prefs.edit {
            putString("repo", repo)
            if (token != null) putString("token", encrypt(token))
        }
        _local.value = _local.value.copy(dataRepo = repo, hasToken = prefs.contains("token"), syncError = null)
        SyncWorker.enqueue(context)
    }

    /** Connects this phone to a shared backup. Throws when the backup cannot be read, nothing changes then. */
    fun join(access: Access) {
        syncData(GitHub(access.repo, access.token), ::mergeRemote)
        setBackup(access.repo, access.token)
        syncResult(null)
    }

    fun addUser(name: String, car: String) {
        val id = java.util.UUID.randomUUID().toString().take(8)
        val s = _data.value.settings
        saveSettings(s.copy(people = s.people + Person(id, name, "auto-$id"), vehicles = s.vehicles + Vehicle("auto-$id", car, 0.0)))
        setPerson(id)
    }

    fun access(): Access? = token()?.let { Access(_local.value.dataRepo, it) }

    fun removeToken() {
        prefs.edit { remove("token") }
        _local.value = _local.value.copy(hasToken = false, syncError = null)
    }

    fun token(): String? = prefs.getString("token", null)?.let {
        try {
            decrypt(it)
        } catch (e: Exception) {
            null
        }
    }

    fun syncResult(error: String?) {
        val time = if (error == null) System.currentTimeMillis() else _local.value.lastSync
        prefs.edit { putLong("lastSync", time); putString("syncError", error) }
        _local.value = _local.value.copy(lastSync = time, syncError = error)
    }

    fun uploadedPhotos(): Set<String> = prefs.getStringSet("uploaded", emptySet())!!.toSet()
    fun markUploaded(name: String) = prefs.edit { putStringSet("uploaded", uploadedPhotos() + name) }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("cng-token", null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder("cng-token", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun encrypt(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String {
        val raw = Base64.decode(text, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12))
    }

    companion object {
        @Volatile private var instance: Repo? = null
        fun get(context: Context): Repo = instance ?: synchronized(this) {
            instance ?: Repo(context.applicationContext).also { instance = it }
        }
    }
}

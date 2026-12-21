package de.easybolus.data.juggluco

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class JugglucoRawEntry(
    val receivedAtMillis: Long,
    val action: String,
    val extras: Map<String, String>
)

object JugglucoRawLogStore {

    private const val PREFS_NAME = "easybolus_juggluco_raw_log"
    private const val KEY_ENTRIES = "entries_json"
    private const val MAX_ENTRIES = 20

    private val _entries = MutableStateFlow<List<JugglucoRawEntry>>(emptyList())
    val entries: StateFlow<List<JugglucoRawEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context): List<JugglucoRawEntry> {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    _entries.value = readFromPrefs(context.applicationContext)
                    loaded = true
                }
            }
        }
        return _entries.value
    }

    fun append(context: Context, intent: Intent, receivedAtMillis: Long = System.currentTimeMillis()) {
        val appContext = context.applicationContext
        val extrasMap = linkedMapOf<String, String>()
        val bundle = intent.extras
        if (bundle != null) {
            for (key in bundle.keySet().sorted()) {
                @Suppress("DEPRECATION")
                val raw = bundle.get(key)
                extrasMap[key] = raw?.toString() ?: "null"
            }
        }
        val entry = JugglucoRawEntry(
            receivedAtMillis = receivedAtMillis,
            action = intent.action.orEmpty(),
            extras = extrasMap
        )
        synchronized(this) {
            val current = ensureLoaded(appContext)
            val latest = current.firstOrNull()
            if (latest != null &&
                latest.action == entry.action &&
                latest.extras == entry.extras &&
                kotlin.math.abs(entry.receivedAtMillis - latest.receivedAtMillis) < 2000L
            ) {
                return
            }
            val updated = (listOf(entry) + current).take(MAX_ENTRIES)
            _entries.value = updated
            writeToPrefs(appContext, updated)
        }
    }

    fun clear(context: Context) {
        val appContext = context.applicationContext
        synchronized(this) {
            _entries.value = emptyList()
            loaded = true
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_ENTRIES)
                .apply()
        }
    }

    private fun readFromPrefs(context: Context): List<JugglucoRawEntry> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                val extrasObj = obj.optJSONObject("extras") ?: JSONObject()
                val extrasMap = linkedMapOf<String, String>()
                val keys = extrasObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    extrasMap[k] = extrasObj.optString(k, "")
                }
                JugglucoRawEntry(
                    receivedAtMillis = obj.getLong("receivedAtMillis"),
                    action = obj.optString("action", ""),
                    extras = extrasMap
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeToPrefs(context: Context, list: List<JugglucoRawEntry>) {
        val arr = JSONArray()
        for (entry in list) {
            val extrasObj = JSONObject()
            for ((k, v) in entry.extras) {
                extrasObj.put(k, v)
            }
            arr.put(
                JSONObject().apply {
                    put("receivedAtMillis", entry.receivedAtMillis)
                    put("action", entry.action)
                    put("extras", extrasObj)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENTRIES, arr.toString())
            .apply()
    }
}

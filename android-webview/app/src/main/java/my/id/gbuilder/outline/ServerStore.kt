package my.id.gbuilder.outline

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AuthProvider(
    val id: String,
    val name: String,
    val authUrl: String
)

data class ServerEntry(
    val id: String = UUID.randomUUID().toString(),
    /** Origin https tanpa path, mis. `https://outline.example.id`. */
    val origin: String,
    val host: String,
    val providers: List<AuthProvider> = emptyList(),
    /**
     * Host penyimpanan berkas yang dideklarasikan server lewat CSP
     * `object-src` (mis. `fs.example.id`). Host ini internal untuk WebView.
     */
    val fileHosts: Set<String> = emptySet()
) {
    fun hasProvider(providerId: String): Boolean = providers.any { it.id == providerId }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("origin", origin)
        put("host", host)
        put("providers", JSONArray().apply {
            providers.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id); put("name", p.name); put("authUrl", p.authUrl)
                })
            }
        })
        put("fileHosts", JSONArray(fileHosts.toList()))
    }

    companion object {
        fun fromJson(obj: JSONObject): ServerEntry {
            val providers = mutableListOf<AuthProvider>()
            val arr = obj.optJSONArray("providers") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                providers += AuthProvider(
                    id = p.optString("id"),
                    name = p.optString("name"),
                    authUrl = p.optString("authUrl")
                )
            }
            val fileHosts = mutableSetOf<String>()
            val fh = obj.optJSONArray("fileHosts") ?: JSONArray()
            for (i in 0 until fh.length()) fileHosts += fh.optString(i)
            return ServerEntry(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                origin = obj.optString("origin"),
                host = obj.optString("host"),
                providers = providers,
                fileHosts = fileHosts
            )
        }
    }
}

/**
 * Penyimpanan daftar server + server aktif di SharedPreferences.
 * Yang disimpan hanya URL & metadata provider — tidak ada token/kredensial
 * (sesi login sepenuhnya milik cookie jar WebView). Lihat §6.2.1 rancangan.
 */
class ServerStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun load(): List<ServerEntry> {
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { ServerEntry.fromJson(it) }
            }.filter { it.origin.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    private fun save(servers: List<ServerEntry>) {
        val arr = JSONArray()
        servers.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_SERVERS, arr.toString()).apply()
    }

    /** Tambah server baru; origin yang sama menggantikan entri lama (refresh provider). */
    @Synchronized
    fun upsert(entry: ServerEntry): List<ServerEntry> {
        val servers = load().filter { it.origin != entry.origin } + entry
        save(servers)
        setCurrentId(entry.id)
        return servers
    }

    @Synchronized
    fun remove(id: String): List<ServerEntry> {
        val servers = load().filter { it.id != id }
        save(servers)
        if (prefs.getString(KEY_CURRENT_ID, null) == id) {
            prefs.edit().putString(KEY_CURRENT_ID, servers.firstOrNull()?.id).apply()
        }
        return servers
    }

    fun currentId(): String? = prefs.getString(KEY_CURRENT_ID, null)

    fun current(): ServerEntry? = load().firstOrNull { it.id == currentId() } ?: load().firstOrNull()

    fun setCurrentId(id: String?) {
        prefs.edit().putString(KEY_CURRENT_ID, id).apply()
    }

    companion object {
        private const val PREFS_NAME = "outline_servers"
        private const val KEY_SERVERS = "servers_json"
        private const val KEY_CURRENT_ID = "current_server_id"
    }
}

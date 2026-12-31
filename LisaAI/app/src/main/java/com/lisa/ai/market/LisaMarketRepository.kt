package com.lisa.ai.market

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Strict integrity helpers for the declarative market catalog.
 *
 * v1 digest scheme: SHA-256 over the UTF-8 bytes of [pluginDigestPayload], encoded as
 * 64 hexadecimal characters. The `sha256` and `verified` fields are never part of the
 * payload; `verified` is derived locally after the digest matches.
 *
 * Remote and cached catalogs must carry a valid, matching digest. Blank digests are
 * accepted only when [allowBlankDigests] is true, which must be reserved for the
 * built-in local/default catalog.
 */
internal object LisaMarketIntegrity {
    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    fun isHexDigest(value: String): Boolean = SHA256_HEX.matches(value)

    fun pluginDigestPayload(plugin: LisaMarketPlugin): String = listOf(
        "id=${plugin.id}",
        "name=${plugin.name}",
        "version=${plugin.version}",
        "category=${plugin.category}",
        "summary=${plugin.summary}",
        "skillIds=${plugin.skillIds.joinToString(separator = ",")}",
    ).joinToString(separator = "\n")

    fun sha256Hex(payload: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    fun digestFor(plugin: LisaMarketPlugin): String = sha256Hex(pluginDigestPayload(plugin))

    fun verify(plugin: LisaMarketPlugin, allowBlankDigests: Boolean = false): Boolean {
        val candidate = plugin.sha256.trim()
        if (candidate.isEmpty()) return allowBlankDigests
        if (!isHexDigest(candidate)) return false
        return candidate.equals(digestFor(plugin), ignoreCase = true)
    }
}

internal fun parseLisaMarketCatalog(raw: String): LisaMarketCatalog {
    val root = JSONObject(raw)
    val arr = root.optJSONArray("plugins") ?: JSONArray()
    val plugins = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            val skillIdsJson = obj.optJSONArray("skillIds") ?: JSONArray()
            val skillIds = buildList {
                for (j in 0 until skillIdsJson.length()) {
                    val s = skillIdsJson.optString(j).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
            add(
                LisaMarketPlugin(
                    id = id,
                    name = obj.optString("name", id),
                    version = obj.optString("version", "1.0.0"),
                    category = obj.optString("category", "skill"),
                    summary = obj.optString("summary", ""),
                    skillIds = skillIds,
                    sha256 = obj.optString("sha256", "").trim(),
                    verified = false,
                ),
            )
        }
    }
    return LisaMarketCatalog(
        schemaVersion = root.optInt("schemaVersion", 1),
        updatedAt = root.optString("updatedAt", ""),
        plugins = plugins,
    )
}

internal fun verifyLisaMarketCatalog(
    catalog: LisaMarketCatalog,
    allowBlankDigests: Boolean = false,
): LisaMarketCatalog = catalog.copy(
    plugins = catalog.plugins.mapNotNull { plugin ->
        if (LisaMarketIntegrity.verify(plugin, allowBlankDigests = allowBlankDigests)) {
            plugin.copy(verified = true)
        } else {
            null
        }
    },
)

internal fun serializeLisaMarketCatalog(catalog: LisaMarketCatalog): String {
    val plugins = JSONArray()
    catalog.plugins.forEach { plugin ->
        plugins.put(
            JSONObject()
                .put("id", plugin.id)
                .put("name", plugin.name)
                .put("version", plugin.version)
                .put("category", plugin.category)
                .put("summary", plugin.summary)
                .put("skillIds", JSONArray(plugin.skillIds))
                .put("sha256", plugin.sha256)
                .put("verified", plugin.verified),
        )
    }
    return JSONObject()
        .put("schemaVersion", catalog.schemaVersion)
        .put("updatedAt", catalog.updatedAt)
        .put("plugins", plugins)
        .toString(2)
}

/**
 * Built-in local/default plugins. These are the only entries allowed to carry blank digests.
 */
internal fun defaultLisaMarketCatalog(): LisaMarketCatalog = LisaMarketCatalog(
    schemaVersion = 1,
    updatedAt = "local-default",
    plugins = listOf(
        LisaMarketPlugin(
            id = "pack-call-guard",
            name = "Offline Call Guard",
            version = "1.0.0",
            category = "offline",
            summary = "Local call pick/cut triggers without network",
            skillIds = listOf("offline-call-control"),
            verified = true,
        ),
        LisaMarketPlugin(
            id = "pack-hinglish-voice",
            name = "Hinglish Voice Pack",
            version = "1.0.0",
            category = "voice",
            summary = "Short, natural Hinglish TTS phrasing rules",
            skillIds = listOf("hinglish-companion"),
            verified = true,
        ),
    ),
)

/**
 * Fetches, verifies, and caches the declarative market catalog, and stores install state.
 *
 * @param context Used for the app-private `filesDir/lisa_market` cache and install-state
 * `SharedPreferences`.
 * @param catalogUrl GitHub raw URL of the market catalog. Defaults to
 * [DEFAULT_CATALOG_URL]; override it to point at your own market repository.
 */
class LisaMarketRepository(
    private val context: Context,
    private val catalogUrl: String = DEFAULT_CATALOG_URL,
) {
    private val cacheDir: File by lazy {
        File(context.filesDir, "lisa_market").apply { mkdirs() }
    }

    private val cachedCatalogFile: File
        get() = File(cacheDir, "catalog.json")

    private val statePrefs by lazy {
        context.getSharedPreferences("lisa_market_state", Context.MODE_PRIVATE)
    }

    fun loadCachedCatalog(): LisaMarketCatalog {
        if (!cachedCatalogFile.exists()) return defaultLisaMarketCatalog()
        return runCatching {
            val parsed = parseLisaMarketCatalog(cachedCatalogFile.readText(Charsets.UTF_8))
            verifyLisaMarketCatalog(parsed, allowBlankDigests = false)
        }.getOrElse { defaultLisaMarketCatalog() }
    }

    fun getInstalledPluginIds(): Set<String> {
        return statePrefs.getStringSet("installed_plugins", emptySet()).orEmpty().toSet()
    }

    fun setPluginInstalled(pluginId: String, installed: Boolean): Set<String> {
        val updated = getInstalledPluginIds().toMutableSet()
        if (installed) updated.add(pluginId) else updated.remove(pluginId)
        statePrefs.edit().putStringSet("installed_plugins", updated).apply()
        return updated
    }

    suspend fun syncCatalog(): Result<LisaMarketCatalog> = withContext(Dispatchers.IO) {
        val currentCached = loadCachedCatalog()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(catalogUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (code !in 200..299 || raw.isBlank()) {
                return@withContext Result.success(currentCached)
            }

            val parsed = parseLisaMarketCatalog(raw)
            val verifiedCatalog = verifyLisaMarketCatalog(parsed, allowBlankDigests = false)
            if (parsed.plugins.isNotEmpty() && verifiedCatalog.plugins.isEmpty()) {
                return@withContext Result.success(currentCached)
            }

            cachedCatalogFile.writeText(
                serializeLisaMarketCatalog(verifiedCatalog),
                Charsets.UTF_8,
            )
            Result.success(verifiedCatalog)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            Result.success(currentCached)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Verifies raw catalog JSON using the existing strict SHA-256 rules and stores
     * the verified entries in the app-private cache. Returns null when nothing verifies.
     */
    fun cacheVerifiedCatalog(raw: String): LisaMarketCatalog? = runCatching {
        val parsed = parseLisaMarketCatalog(raw)
        val verified = verifyLisaMarketCatalog(parsed, allowBlankDigests = false)
        if (parsed.plugins.isEmpty() || verified.plugins.isEmpty()) {
            null
        } else {
            cacheDir.mkdirs()
            cachedCatalogFile.writeText(
                serializeLisaMarketCatalog(verified),
                Charsets.UTF_8,
            )
            verified
        }
    }.getOrNull()

    companion object {
        /**
         * Default raw-GitHub URL for the external `lisa-plugin-market` catalog.
         *
         * Override it through the [LisaMarketRepository] `catalogUrl` constructor parameter
         * when using a fork or a different repository/branch. If the repository or
         * `catalog.json` does not exist yet, sync keeps using the last verified cache or the
         * built-in local defaults.
         */
        const val DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/akashtyagi534-tech/lisa-plugin-market/main/catalog.json"
    }
}

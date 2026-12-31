package com.lisa.ai.market

import android.util.Log
import com.lisa.ai.skills.parseLisaSkillsManifest
import com.lisa.ai.skills.serializeLisaSkillsManifest
import com.lisa.ai.skills.verifyLisaSkillsManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class LisaHubSyncResult(
    val skillsManifestCached: Boolean,
    val pluginCatalogCached: Boolean,
    val statusMessage: String,
)

/**
 * Direct unlocked sync bridge for the Lisa Skills Hub and Lisa Plugin Market.
 *
 * Raw payloads are always parsed and verified through the existing strict SHA-256
 * helpers before callbacks receive canonical verified JSON. No lock / paywall gate
 * is applied here; persistence stays with the repositories.
 */
object LisaHubSyncBridge {

    const val SKILLS_MANIFEST_URL =
        "https://raw.githubusercontent.com/akashtyagi534-tech/lisa-skills-hub/main/manifest.json"
    const val PLUGIN_CATALOG_URL =
        "https://raw.githubusercontent.com/akashtyagi534-tech/lisa-plugin-market/main/catalog.json"

    suspend fun syncAllUnlocked(
        onSaveSkillsManifest: (String) -> Unit,
        onSavePluginCatalog: (String) -> Unit,
    ): LisaHubSyncResult = withContext(Dispatchers.IO) {
        val skillsJson = fetchText(SKILLS_MANIFEST_URL)
        val pluginsJson = fetchText(PLUGIN_CATALOG_URL)

        var skillsOk = false
        var pluginsOk = false

        verifySkillsManifestJson(skillsJson)?.let { verifiedJson ->
            runCatching { onSaveSkillsManifest(verifiedJson) }
                .onSuccess { skillsOk = true }
                .onFailure { err ->
                    Log.w("LisaHubSync", "Skills manifest save failed: ${err.javaClass.simpleName}")
                }
        }

        verifyPluginCatalogJson(pluginsJson)?.let { verifiedJson ->
            runCatching { onSavePluginCatalog(verifiedJson) }
                .onSuccess { pluginsOk = true }
                .onFailure { err ->
                    Log.w("LisaHubSync", "Plugin catalog save failed: ${err.javaClass.simpleName}")
                }
        }

        LisaHubSyncResult(
            skillsManifestCached = skillsOk,
            pluginCatalogCached = pluginsOk,
            statusMessage = when {
                skillsOk && pluginsOk -> "Skills Hub + Plugin Market sync ho gaye (Unlocked)."
                skillsOk -> "Skills Hub sync hua; Plugin Market cache check karo."
                pluginsOk -> "Plugin Market sync hua; Skills Hub cache check karo."
                else -> "Network/raw fetch fail — local cache use ho raha hai."
            },
        )
    }

    internal fun verifySkillsManifestJson(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val parsed = parseLisaSkillsManifest(raw)
            val verified = verifyLisaSkillsManifest(parsed, allowBlankDigests = false)
            if (parsed.skills.isEmpty() || verified.skills.isEmpty()) {
                null
            } else {
                serializeLisaSkillsManifest(verified)
            }
        }.getOrNull()
    }

    internal fun verifyPluginCatalogJson(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val parsed = parseLisaMarketCatalog(raw)
            val verified = verifyLisaMarketCatalog(parsed, allowBlankDigests = false)
            if (parsed.plugins.isEmpty() || verified.plugins.isEmpty()) {
                null
            } else {
                serializeLisaMarketCatalog(verified)
            }
        }.getOrNull()
    }

    private fun fetchText(rawUrl: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "LisaAI/1.0")
            }
            if (connection.responseCode in 200..299) {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}

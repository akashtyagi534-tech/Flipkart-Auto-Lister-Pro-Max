package com.lisa.ai.skills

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
 * Strict integrity helpers for the declarative skills manifest.
 *
 * v1 digest scheme: SHA-256 over the UTF-8 bytes of [skillDigestPayload], encoded as
 * 64 hexadecimal characters. The `sha256` field itself is never part of the payload.
 *
 * Remote and cached manifests must carry a valid, matching digest. Blank digests are
 * accepted only when [allowBlankDigests] is true, which must be reserved for the
 * built-in local/default manifest.
 */
internal object LisaSkillIntegrity {
    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    fun isHexDigest(value: String): Boolean = SHA256_HEX.matches(value)

    fun skillDigestPayload(item: LisaSkillItem): String = listOf(
        "id=${item.id}",
        "name=${item.name}",
        "version=${item.version}",
        "summary=${item.summary}",
        "promptHint=${item.promptHint}",
        "enabledByDefault=${item.enabledByDefault}",
    ).joinToString(separator = "\n")

    fun sha256Hex(payload: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    fun digestFor(item: LisaSkillItem): String = sha256Hex(skillDigestPayload(item))

    fun verify(item: LisaSkillItem, allowBlankDigests: Boolean = false): Boolean {
        val candidate = item.sha256.trim()
        if (candidate.isEmpty()) return allowBlankDigests
        if (!isHexDigest(candidate)) return false
        return candidate.equals(digestFor(item), ignoreCase = true)
    }
}

internal fun parseLisaSkillsManifest(raw: String): LisaSkillsManifest {
    val root = JSONObject(raw)
    val arr: JSONArray = root.optJSONArray("skills") ?: JSONArray()
    val list = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            add(
                LisaSkillItem(
                    id = id,
                    name = obj.optString("name", id),
                    version = obj.optString("version", "1.0.0"),
                    sha256 = obj.optString("sha256", "").trim(),
                    summary = obj.optString("summary", ""),
                    promptHint = obj.optString("promptHint", ""),
                    enabledByDefault = obj.optBoolean("enabledByDefault", true),
                ),
            )
        }
    }
    return LisaSkillsManifest(
        schemaVersion = root.optInt("schemaVersion", 1),
        updatedAt = root.optString("updatedAt", ""),
        skills = list,
    )
}

internal fun verifyLisaSkillsManifest(
    manifest: LisaSkillsManifest,
    allowBlankDigests: Boolean = false,
): LisaSkillsManifest = manifest.copy(
    skills = manifest.skills.filter { item ->
        LisaSkillIntegrity.verify(item, allowBlankDigests = allowBlankDigests)
    },
)

internal fun serializeLisaSkillsManifest(manifest: LisaSkillsManifest): String {
    val skills = JSONArray()
    manifest.skills.forEach { item ->
        skills.put(
            JSONObject()
                .put("id", item.id)
                .put("name", item.name)
                .put("version", item.version)
                .put("sha256", item.sha256)
                .put("summary", item.summary)
                .put("promptHint", item.promptHint)
                .put("enabledByDefault", item.enabledByDefault),
        )
    }
    return JSONObject()
        .put("schemaVersion", manifest.schemaVersion)
        .put("updatedAt", manifest.updatedAt)
        .put("skills", skills)
        .toString(2)
}

/**
 * Built-in local/default skills. These are the only entries allowed to carry blank digests.
 */
internal fun defaultLisaSkillsManifest(): LisaSkillsManifest = LisaSkillsManifest(
    schemaVersion = 1,
    updatedAt = "local-default",
    skills = listOf(
        LisaSkillItem(
            id = "offline-call-control",
            name = "Offline Call Control",
            version = "1.0.0",
            sha256 = "",
            summary = "Pick/cut calls locally without internet",
            promptHint = "Prefer local call control when asked to pick or cut calls.",
        ),
        LisaSkillItem(
            id = "hinglish-companion",
            name = "Hinglish Companion",
            version = "1.0.0",
            sha256 = "",
            summary = "Short, warm, natural Hinglish voice replies",
            promptHint = "Keep spoken replies short, natural, and free of markdown symbols.",
        ),
    ),
)

/**
 * Fetches, verifies, and caches the declarative skills manifest.
 *
 * @param context Used only for the app-private `filesDir/lisa_skills` cache.
 * @param manifestUrl GitHub raw URL of the skills hub manifest. Defaults to
 * [DEFAULT_MANIFEST_URL]; override it to point at your own hub repository.
 */
class LisaSkillsRepository(
    private val context: Context,
    private val manifestUrl: String = DEFAULT_MANIFEST_URL,
) {
    private val cacheDir: File by lazy {
        File(context.filesDir, "lisa_skills").apply { mkdirs() }
    }

    private val cachedManifestFile: File
        get() = File(cacheDir, "manifest.json")

    fun loadCachedManifest(): LisaSkillsManifest {
        if (!cachedManifestFile.exists()) {
            return defaultLisaSkillsManifest()
        }
        return runCatching {
            val parsed = parseLisaSkillsManifest(cachedManifestFile.readText(Charsets.UTF_8))
            verifyLisaSkillsManifest(parsed, allowBlankDigests = false)
        }.getOrElse { defaultLisaSkillsManifest() }
    }

    suspend fun syncManifest(): Result<LisaSkillsManifest> = withContext(Dispatchers.IO) {
        val currentCached = loadCachedManifest()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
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

            val parsed = parseLisaSkillsManifest(raw)
            val verifiedManifest = verifyLisaSkillsManifest(parsed, allowBlankDigests = false)
            if (parsed.skills.isNotEmpty() && verifiedManifest.skills.isEmpty()) {
                return@withContext Result.success(currentCached)
            }

            cachedManifestFile.writeText(
                serializeLisaSkillsManifest(verifiedManifest),
                Charsets.UTF_8,
            )
            Result.success(verifiedManifest)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            Result.success(currentCached)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Verifies raw manifest JSON using the existing strict SHA-256 rules and stores
     * the verified entries in the app-private cache. Returns null when nothing verifies.
     */
    fun cacheVerifiedManifest(raw: String): LisaSkillsManifest? = runCatching {
        val parsed = parseLisaSkillsManifest(raw)
        val verified = verifyLisaSkillsManifest(parsed, allowBlankDigests = false)
        if (parsed.skills.isEmpty() || verified.skills.isEmpty()) {
            null
        } else {
            cacheDir.mkdirs()
            cachedManifestFile.writeText(
                serializeLisaSkillsManifest(verified),
                Charsets.UTF_8,
            )
            verified
        }
    }.getOrNull()

    companion object {
        /**
         * Default raw-GitHub URL for the LisaAI skills hub manifest
         * (`akashtyagi534-tech/lisa-skills-hub`, `main` branch).
         *
         * Override it through the [LisaSkillsRepository] `manifestUrl` constructor parameter
         * when using a fork or a different repository/branch. If the URL is unreachable or
         * returns a non-2xx response, sync keeps using the last verified cache or the
         * built-in local defaults.
         */
        const val DEFAULT_MANIFEST_URL =
            "https://raw.githubusercontent.com/akashtyagi534-tech/lisa-skills-hub/main/manifest.json"
    }
}

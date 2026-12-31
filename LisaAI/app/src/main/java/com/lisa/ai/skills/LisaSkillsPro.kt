package com.lisa.ai.skills

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// ---------------------------------------------------------------------------
// Lisa Pro Skills: data-driven 150-skill manifest, matcher, safety gates,
// pluggable executor registry, persistence and truthful availability status.
// ---------------------------------------------------------------------------

enum class LisaProSkillCategory(val label: String) {
    VOICE_CHAT("1. Voice & Chat"),
    AVATAR_UI("2. Avatar & UI"),
    MEMORY("3. Memory & Personalisation"),
    COMMUNICATION("4. Communication & Calls"),
    MEDIA_DEVICE("5. Media & Device Tools"),
    FILES_PHOTOS("6. Files & Photos"),
    SMART_AI("7. Smart AI & Missions"),
    NOTIFICATIONS("8. Notifications"),
    SAFETY_SECURITY("9. Safety & Security"),
    MAPS_TRAVEL("10. Search, Maps & Travel"),
    PAYMENTS("11. Payments"),
    CONNECTORS("12. Connectors"),
    FUTURE_LAB("13. Skills Lab & Sync"),
    ADMIN_SYSTEM("14. Account & Admin");

    companion object {
        fun fromName(raw: String?): LisaProSkillCategory? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class LisaProExecutionMode { NATIVE, INTENT, ACCESSIBILITY, RELAY, STUB }

enum class LisaProRisk { SAFE, CONFIRM, BLOCKED }

/** Truthful runtime availability shown in the Marketplace UI. */
enum class LisaProSkillHealth(val label: String) {
    READY("READY"),
    CONFIRM("CONFIRM"),
    PENDING("PENDING"),
    STUB("STUB"),
    BLOCKED("BLOCKED"),
    DISABLED("DISABLED"),
}

enum class LisaProSkillAvailability { READY, PENDING, STUB }

data class LisaProSkillDefinition(
    val id: String,
    val title: String,
    val category: LisaProSkillCategory,
    val mode: LisaProExecutionMode,
    val risk: LisaProRisk,
    val triggers: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
    val defaultEnabled: Boolean = true,
    val priority: Int = 50,
)

data class LisaProSkillManifest(
    val schemaVersion: Int = 1,
    val total: Int = 0,
    val generatedAt: String = "",
    val skills: List<LisaProSkillDefinition> = emptyList(),
)

data class LisaProSkillMatch(
    val skill: LisaProSkillDefinition,
    val confidence: Float,
    val matchedBy: String,
)

data class LisaProSkillUsage(
    val lastUsedAtMs: Long = 0L,
    val useCount: Int = 0,
)

data class LisaProHandlerResult(
    val success: Boolean,
    val message: String,
)

fun interface LisaProSkillHandler {
    fun invoke(context: Context, payload: String): LisaProHandlerResult
}

fun interface LisaProSkillRunner {
    fun run(skill: LisaProSkillDefinition, payload: String, confirmed: Boolean): LisaProHandlerResult
}

data class LisaProSkillResult(
    val success: Boolean,
    val skillId: String? = null,
    val skillTitle: String? = null,
    val message: String,
    val requiresConfirmation: Boolean = false,
    val confirmationKey: String? = null,
    val blocked: Boolean = false,
    val disabled: Boolean = false,
    val matchedBy: String? = null,
    val confidence: Float = 0f,
)

data class LisaProPolicyDecision(
    val allowed: Boolean,
    val disabled: Boolean = false,
    val blocked: Boolean = false,
    val requiresConfirmation: Boolean = false,
    val reason: String = "",
)

data class LisaProManifestValidation(
    val valid: Boolean,
    val errors: List<String>,
    val skillCount: Int,
)

// ---------------------------------------------------------------------------
// Text helpers + safety policy
// ---------------------------------------------------------------------------

internal object LisaProSkillText {
    private val nonWordRegex = Regex("[^\\p{L}\\p{M}\\p{N}]+")
    private val tokenRegex = Regex("[\\p{L}\\p{M}\\p{N}]+")
    private val multiSpaceRegex = Regex("\\s+")

    fun normalize(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(nonWordRegex, " ")
        .replace(multiSpaceRegex, " ")
        .trim()

    fun tokens(raw: String): List<String> = tokenRegex
        .findAll(normalize(raw))
        .map { it.value }
        .filter { it.length >= 2 }
        .toList()
}

object LisaProSafetyGuard {
    private val secretPatterns = listOf(
        Regex(
            "(?i)(\\b(otp|pin|cvv|password|passcode)\\b|ओटीपी|पिन|पासवर्ड|पासकोड)" +
                "[\\s:=#-]*[A-Za-z0-9@#$%!]{3,}",
        ),
        Regex("(?i)\\b\\d{4,8}\\b[\\s-]*(otp|pin|cvv|code)\\b"),
        Regex("(?i)\\b(otp|pin|cvv|code)\\b[\\s-]*\\d{4,8}\\b"),
        Regex("(?i)\\b(password|passcode)\\s*[:=]\\s*\\S+"),
    )

    /** True when the payload looks like an OTP, PIN, CVV or password value. */
    fun containsSensitiveSecret(payload: String): Boolean =
        payload.isNotBlank() && secretPatterns.any { it.containsMatchIn(payload) }

    fun evaluate(
        skill: LisaProSkillDefinition,
        enabled: Boolean,
        confirmed: Boolean,
        payload: String,
    ): LisaProPolicyDecision {
        if (skill.risk == LisaProRisk.BLOCKED) {
            return LisaProPolicyDecision(
                allowed = false,
                blocked = true,
                reason = "${skill.title} security policy se blocked hai.",
            )
        }
        if (!enabled) {
            return LisaProPolicyDecision(
                allowed = false,
                disabled = true,
                reason = "${skill.title} disabled hai.",
            )
        }
        if (containsSensitiveSecret(payload)) {
            return LisaProPolicyDecision(
                allowed = false,
                blocked = true,
                reason = "OTP, PIN, password ya CVV share karna blocked hai.",
            )
        }
        if (skill.risk == LisaProRisk.CONFIRM && !confirmed) {
            return LisaProPolicyDecision(
                allowed = false,
                requiresConfirmation = true,
                reason = "CONFIRM_REQUIRED:${skill.title}",
            )
        }
        return LisaProPolicyDecision(allowed = true, reason = "OK")
    }
}

// ---------------------------------------------------------------------------
// Manifest parsing, validation, codec and built-in blueprint
// ---------------------------------------------------------------------------

object LisaProSkillManifestValidator {
    const val EXPECTED_SKILL_COUNT = 150
    private val idRegex = Regex("^[a-z0-9][a-z0-9_\\-]{1,47}$")

    fun validate(
        manifest: LisaProSkillManifest,
        requireExpectedCount: Boolean = true,
    ): LisaProManifestValidation {
        val errors = mutableListOf<String>()
        val skills = manifest.skills
        if (requireExpectedCount && skills.size != EXPECTED_SKILL_COUNT) {
            errors.add("Expected $EXPECTED_SKILL_COUNT skills, found ${skills.size}")
        }
        if (manifest.total != 0 && manifest.total != skills.size) {
            errors.add("Manifest total ${manifest.total} does not match ${skills.size} entries")
        }
        val seen = HashSet<String>()
        skills.forEach { skill ->
            if (!idRegex.matches(skill.id)) {
                errors.add("Invalid skill id: '${skill.id}'")
            }
            if (!seen.add(skill.id)) {
                errors.add("Duplicate skill id: '${skill.id}'")
            }
            if (skill.title.isBlank()) {
                errors.add("Blank title for skill '${skill.id}'")
            }
            if (skill.triggers.isEmpty() && skill.aliases.isEmpty()) {
                errors.add("Skill '${skill.id}' has no triggers or aliases")
            }
            if (skill.risk == LisaProRisk.BLOCKED && skill.defaultEnabled) {
                errors.add("Blocked skill '${skill.id}' must not be enabled by default")
            }
        }
        return LisaProManifestValidation(
            valid = errors.isEmpty(),
            errors = errors,
            skillCount = skills.size,
        )
    }
}

internal object LisaProSkillManifestCodec {
    fun parse(raw: String): LisaProSkillManifest {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("skills") ?: JSONArray()
        val skills = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                val category = LisaProSkillCategory.fromName(obj.optString("category")) ?: continue
                val mode = runCatching {
                    LisaProExecutionMode.valueOf(obj.optString("mode").trim().uppercase(Locale.ROOT))
                }.getOrNull() ?: continue
                val risk = runCatching {
                    LisaProRisk.valueOf(obj.optString("risk").trim().uppercase(Locale.ROOT))
                }.getOrNull() ?: continue
                add(
                    LisaProSkillDefinition(
                        id = id,
                        title = obj.optString("title", id).trim().ifEmpty { id },
                        category = category,
                        mode = mode,
                        risk = risk,
                        triggers = obj.optJSONArray("triggers").toStringList(),
                        aliases = obj.optJSONArray("aliases").toStringList(),
                        permissions = obj.optJSONArray("permissions").toStringList(),
                        defaultEnabled = obj.optBoolean("defaultEnabled", risk != LisaProRisk.BLOCKED),
                        priority = obj.optInt("priority", 50),
                    ),
                )
            }
        }
        return LisaProSkillManifest(
            schemaVersion = root.optInt("schemaVersion", 1),
            total = root.optInt("total", skills.size),
            generatedAt = root.optString("generatedAt", ""),
            skills = skills,
        )
    }

    fun parseSafe(raw: String): LisaProSkillManifest? =
        runCatching { parse(raw) }.getOrNull()

    fun toJson(manifest: LisaProSkillManifest): String {
        val arr = JSONArray()
        manifest.skills.forEach { skill ->
            arr.put(
                JSONObject()
                    .put("id", skill.id)
                    .put("title", skill.title)
                    .put("category", skill.category.name)
                    .put("mode", skill.mode.name)
                    .put("risk", skill.risk.name)
                    .put("defaultEnabled", skill.defaultEnabled)
                    .put("priority", skill.priority)
                    .put("triggers", JSONArray(skill.triggers))
                    .put("aliases", JSONArray(skill.aliases))
                    .put("permissions", JSONArray(skill.permissions)),
            )
        }
        return JSONObject()
            .put("schemaVersion", manifest.schemaVersion)
            .put("total", manifest.skills.size)
            .put("generatedAt", manifest.generatedAt)
            .put("skills", arr)
            .toString(2)
    }

    fun serializeSkills(skills: List<LisaProSkillDefinition>, generatedAt: String = "local"): String =
        toJson(LisaProSkillManifest(skills = skills, total = skills.size, generatedAt = generatedAt))

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val value = optString(i).trim()
            if (value.isNotEmpty() && value != "null") out.add(value)
        }
        return out
    }
}

object LisaProSkillManifestFactory {
    const val ASSET_NAME = "lisa_skills_manifest.json"

    private val modeBase = mapOf(
        LisaProExecutionMode.NATIVE to 90,
        LisaProExecutionMode.INTENT to 80,
        LisaProExecutionMode.ACCESSIBILITY to 70,
        LisaProExecutionMode.RELAY to 60,
        LisaProExecutionMode.STUB to 30,
    )
    private val riskPenalty = mapOf(
        LisaProRisk.SAFE to 0,
        LisaProRisk.CONFIRM to 5,
        LisaProRisk.BLOCKED to 20,
    )

    fun build150Skills(): List<LisaProSkillDefinition> {
        val out = ArrayList<LisaProSkillDefinition>(150)
        var counter = 1
        for ((category, entries) in lisaBlueprintByCategory) {
            for (entry in entries) {
                val id = "skill_${counter.toString().padStart(3, '0')}"
                val titleTokens = LisaProSkillText.tokens(entry.title)
                val aliasTokens = entry.aliases.flatMap { LisaProSkillText.tokens(it) }
                out.add(
                    LisaProSkillDefinition(
                        id = id,
                        title = entry.title,
                        category = category,
                        mode = entry.mode,
                        risk = entry.risk,
                        triggers = (titleTokens + aliasTokens).distinct().sorted(),
                        aliases = entry.aliases,
                        permissions = entry.permissions,
                        defaultEnabled = entry.risk != LisaProRisk.BLOCKED,
                        priority = (modeBase[entry.mode] ?: 50) - (riskPenalty[entry.risk] ?: 0),
                    ),
                )
                counter++
            }
        }
        return out
    }

    fun buildDefaultManifest(): LisaProSkillManifest {
        val skills = build150Skills()
        return LisaProSkillManifest(
            schemaVersion = 1,
            total = skills.size,
            generatedAt = "built-in",
            skills = skills,
        )
    }

    fun toJson(skills: List<LisaProSkillDefinition> = build150Skills()): String =
        LisaProSkillManifestCodec.serializeSkills(skills, generatedAt = "built-in")

    /**
     * Loads the bundled 150-skill manifest from `assets/lisa_skills_manifest.json`.
     * If the asset is missing/corrupt/incomplete, falls back to the built-in blueprint.
     */
    fun loadFromAssets(
        context: Context,
        assetName: String = ASSET_NAME,
    ): LisaProSkillManifest {
        val fromAsset = runCatching {
            val raw = context.applicationContext.assets.open(assetName)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            LisaProSkillManifestCodec.parseSafe(raw)
        }.getOrNull()
        if (fromAsset != null &&
            LisaProSkillManifestValidator.validate(fromAsset, requireExpectedCount = true).valid
        ) {
            return fromAsset
        }
        return buildDefaultManifest()
    }
}

// ---------------------------------------------------------------------------
// Pure policy/matching/dispatch engine (JVM unit-testable)
// ---------------------------------------------------------------------------

class LisaProSkillsEngine(
    initialSkills: List<LisaProSkillDefinition>,
    initialEnabledIds: Set<String> = initialSkills
        .filter { it.defaultEnabled && it.risk != LisaProRisk.BLOCKED }
        .map { it.id }
        .toSet(),
    initialUsage: Map<String, LisaProSkillUsage> = emptyMap(),
    private val runner: LisaProSkillRunner,
    private val baseAvailability: (LisaProSkillDefinition) -> LisaProSkillAvailability = {
        LisaProSkillAvailability.READY
    },
    private val onEnabledChange: (String, Boolean) -> Unit = { _, _ -> },
    private val onUsageRecorded: (String, Long, Int) -> Unit = { _, _, _ -> },
    private val onCustomSkillAdded: (LisaProSkillDefinition) -> Unit = { _ -> },
) {
    private val _skills = MutableStateFlow(initialSkills)
    val skills: StateFlow<List<LisaProSkillDefinition>> = _skills.asStateFlow()

    private val _enabledIds = MutableStateFlow(
        initialEnabledIds.filter { id ->
            initialSkills.any { it.id == id && it.risk != LisaProRisk.BLOCKED }
        }.toSet(),
    )
    val enabledIds: StateFlow<Set<String>> = _enabledIds.asStateFlow()

    private val _usage = MutableStateFlow(initialUsage)
    val usage: StateFlow<Map<String, LisaProSkillUsage>> = _usage.asStateFlow()

    fun setEnabled(skillId: String, enabled: Boolean): Boolean {
        val spec = _skills.value.firstOrNull { it.id == skillId } ?: return false
        if (spec.risk == LisaProRisk.BLOCKED && enabled) return false
        val current = _enabledIds.value
        if (enabled == (skillId in current)) return true
        _enabledIds.value = if (enabled) current + skillId else current - skillId
        onEnabledChange(skillId, enabled)
        return true
    }

    fun search(query: String, category: LisaProSkillCategory? = null): List<LisaProSkillDefinition> {
        val rawQ = query.trim().lowercase(Locale.ROOT)
        val q = LisaProSkillText.normalize(query)
        return _skills.value.filter { skill ->
            val categoryOk = category == null || skill.category == category
            if (!categoryOk) return@filter false
            if (q.isEmpty()) return@filter true
            skill.title.lowercase(Locale.ROOT).contains(q) ||
                skill.id.contains(rawQ) ||
                skill.aliases.any { it.lowercase(Locale.ROOT).contains(q) } ||
                skill.triggers.any { it.contains(q) } ||
                skill.category.label.lowercase(Locale.ROOT).contains(q)
        }
    }

    fun matchSkill(
        input: String,
        category: LisaProSkillCategory? = null,
        minConfidence: Float = MIN_MATCH_CONFIDENCE,
    ): LisaProSkillMatch? {
        val rawQuery = input.trim().lowercase(Locale.ROOT)
        val normalized = LisaProSkillText.normalize(input)
        if (normalized.isEmpty()) return null
        val queryTokens = LisaProSkillText.tokens(normalized).filterNot { it in STOP_WORDS }
        var best: LisaProSkillMatch? = null

        _skills.value.forEach { skill ->
            if (category != null && skill.category != category) return@forEach
            val candidate = if (rawQuery == skill.id) {
                LisaProSkillMatch(skill, 1.0f, "id")
            } else {
                scoreMatch(skill, normalized, queryTokens)
            } ?: return@forEach
            if (candidate.confidence < minConfidence) return@forEach
            val current = best
            best = when {
                current == null -> candidate
                candidate.confidence > current.confidence -> candidate
                candidate.confidence == current.confidence && skill.priority > current.skill.priority -> candidate
                candidate.confidence == current.confidence &&
                    skill.priority == current.skill.priority &&
                    skill.id < current.skill.id -> candidate
                else -> current
            }
        }
        return best
    }

    fun dispatch(
        skillId: String,
        payload: String = "",
        confirmed: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): LisaProSkillResult {
        val spec = _skills.value.firstOrNull { it.id == skillId.trim().lowercase(Locale.ROOT) }
            ?: return LisaProSkillResult(
                success = false,
                message = "Skill not found: $skillId",
            )
        val decision = LisaProSafetyGuard.evaluate(
            skill = spec,
            enabled = spec.id in _enabledIds.value,
            confirmed = confirmed,
            payload = payload,
        )
        if (!decision.allowed) {
            return LisaProSkillResult(
                success = false,
                skillId = spec.id,
                skillTitle = spec.title,
                message = decision.reason,
                requiresConfirmation = decision.requiresConfirmation,
                confirmationKey = if (decision.requiresConfirmation) confirmationKey(spec.id) else null,
                blocked = decision.blocked,
                disabled = decision.disabled,
            )
        }

        val handlerResult = runCatching { runner.run(spec, payload, confirmed) }
            .getOrElse { error ->
                LisaProHandlerResult(false, "Skill run failed: ${error.message ?: "unknown error"}")
            }

        val previous = _usage.value[spec.id] ?: LisaProSkillUsage()
        val updated = previous.copy(
            lastUsedAtMs = nowMs,
            useCount = previous.useCount + 1,
        )
        _usage.value = _usage.value + (spec.id to updated)
        onUsageRecorded(spec.id, updated.lastUsedAtMs, updated.useCount)

        return LisaProSkillResult(
            success = handlerResult.success,
            skillId = spec.id,
            skillTitle = spec.title,
            message = handlerResult.message,
        )
    }

    fun dispatchText(
        input: String,
        payload: String = input,
        confirmed: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): LisaProSkillResult {
        val match = matchSkill(input)
            ?: return LisaProSkillResult(
                success = false,
                message = "Koi matching skill nahi mili.",
                matchedBy = null,
            )
        return dispatch(
            skillId = match.skill.id,
            payload = payload,
            confirmed = confirmed,
            nowMs = nowMs,
        ).copy(matchedBy = match.matchedBy, confidence = match.confidence)
    }

    fun healthOf(skillId: String): LisaProSkillHealth {
        val skill = _skills.value.firstOrNull { it.id == skillId }
            ?: return LisaProSkillHealth.DISABLED
        if (skill.risk == LisaProRisk.BLOCKED) return LisaProSkillHealth.BLOCKED
        if (skill.id !in _enabledIds.value) return LisaProSkillHealth.DISABLED
        return when (baseAvailability(skill)) {
            LisaProSkillAvailability.STUB -> LisaProSkillHealth.STUB
            LisaProSkillAvailability.PENDING -> LisaProSkillHealth.PENDING
            LisaProSkillAvailability.READY ->
                if (skill.risk == LisaProRisk.CONFIRM) LisaProSkillHealth.CONFIRM
                else LisaProSkillHealth.READY
        }
    }

    /** Adds a persistent custom skill (JSON catalog) with validation. */
    fun addCustomSkill(definition: LisaProSkillDefinition): LisaProSkillResult {
        val id = definition.id.trim().lowercase(Locale.ROOT)
        val clean = definition.copy(
            id = id,
            title = definition.title.trim(),
            triggers = definition.triggers.map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct(),
            aliases = definition.aliases.map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct(),
            defaultEnabled = definition.defaultEnabled && definition.risk != LisaProRisk.BLOCKED,
        )
        val validation = LisaProSkillManifestValidator.validate(
            manifest = LisaProSkillManifest(skills = listOf(clean)),
            requireExpectedCount = false,
        )
        if (!validation.valid) {
            return LisaProSkillResult(
                success = false,
                skillId = clean.id,
                message = validation.errors.joinToString("; "),
            )
        }
        if (_skills.value.any { it.id == clean.id }) {
            return LisaProSkillResult(
                success = false,
                skillId = clean.id,
                message = "Skill id already exists: ${clean.id}",
            )
        }
        _skills.value = _skills.value + clean
        if (clean.defaultEnabled && clean.risk != LisaProRisk.BLOCKED) {
            _enabledIds.value = _enabledIds.value + clean.id
        }
        onCustomSkillAdded(clean)
        return LisaProSkillResult(
            success = true,
            skillId = clean.id,
            skillTitle = clean.title,
            message = "Custom skill '${clean.title}' add ho gayi.",
        )
    }

    private fun scoreMatch(
        skill: LisaProSkillDefinition,
        normalizedQuery: String,
        queryTokens: List<String>,
    ): LisaProSkillMatch? {
        if (normalizedQuery == skill.id) {
            return LisaProSkillMatch(skill, 1.0f, "id")
        }
        val normalizedTitle = LisaProSkillText.normalize(skill.title)
        if (normalizedQuery == normalizedTitle) {
            return LisaProSkillMatch(skill, 0.96f, "title")
        }
        var bestScore = 0f
        var bestBy: String? = null

        fun consider(score: Float, by: String) {
            if (score > bestScore) {
                bestScore = score
                bestBy = by
            }
        }

        skill.aliases.forEach { alias ->
            val a = LisaProSkillText.normalize(alias)
            if (a.isEmpty()) return@forEach
            when {
                a == normalizedQuery -> consider(0.95f, "alias:$alias")
                a.length >= 3 && normalizedQuery.length > a.length &&
                    normalizedQuery.contains(a) -> consider(0.90f, "alias-contains:$alias")
                normalizedQuery.length >= 3 && a.length > normalizedQuery.length &&
                    a.contains(normalizedQuery) -> consider(0.74f, "alias-prefix:$alias")
            }
        }

        if (normalizedQuery.length >= 3 && normalizedTitle.contains(normalizedQuery)) {
            consider(0.86f, "title-contains")
        }
        if (normalizedTitle.length >= 3 && normalizedQuery.contains(normalizedTitle)) {
            consider(0.88f, "title-in-query")
        }

        val skillTokens = (
            LisaProSkillText.tokens(skill.title) +
                skill.aliases.flatMap { LisaProSkillText.tokens(it) } +
                skill.triggers.flatMap { LisaProSkillText.tokens(it) }
            ).filterNot { it in STOP_WORDS }.distinct()
        if (queryTokens.isNotEmpty() && skillTokens.isNotEmpty()) {
            val overlap = queryTokens.count { qt ->
                skillTokens.any { st ->
                    st == qt ||
                        (st.length >= 4 && qt.length >= 4 &&
                            (st.startsWith(qt) || qt.startsWith(st)))
                }
            }
            if (overlap > 0 && (overlap == queryTokens.size || overlap >= 2)) {
                val score = 0.55f + 0.35f * (overlap.toFloat() / queryTokens.size.toFloat())
                consider(score.coerceAtMost(0.90f), "tokens($overlap/${queryTokens.size})")
            }
        }

        val by = bestBy ?: return null
        return LisaProSkillMatch(skill, bestScore, by)
    }

    companion object {
        const val MIN_MATCH_CONFIDENCE = 0.6f
        const val CONFIRMATION_KEY_PREFIX = "pro_skill:"

        fun confirmationKey(skillId: String): String = CONFIRMATION_KEY_PREFIX + skillId

        private val STOP_WORDS = setOf(
            "lisa", "please", "pls", "karo", "kar", "kro", "karna", "do", "de", "dijiye",
            "kholo", "khol", "open", "launch", "chalao", "chalu", "chala", "start", "band",
            "off", "on", "me", "mein", "ka", "ki", "ke", "ko", "se", "aur", "and", "the",
            "a", "an", "to", "for", "my", "mera", "meri", "jara", "zara", "ek", "skill",
            "use", "run", "batao", "dikhao", "help", "kya", "hai", "ho", "raha", "rahi",
        )
    }
}

// ---------------------------------------------------------------------------
// Android dispatcher: asset manifest, SharedPreferences, handlers, intents
// ---------------------------------------------------------------------------

class LisaProSkillsDispatcher(
    private val context: Context,
    private val manifest: LisaProSkillManifest = LisaProSkillManifestFactory.loadFromAssets(context),
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val baseSkills: List<LisaProSkillDefinition> = manifest.skills
    private val handlers = ConcurrentHashMap<String, LisaProSkillHandler>()
    private val customSkills: List<LisaProSkillDefinition> = loadCustomSkills()

    private val engine: LisaProSkillsEngine

    val skills: StateFlow<List<LisaProSkillDefinition>>
    val enabledIds: StateFlow<Set<String>>
    val usage: StateFlow<Map<String, LisaProSkillUsage>>

    init {
        val allSkills = baseSkills + customSkills
        val initialEnabled = allSkills
            .filter { skill ->
                val stored = if (prefs.contains(enabledKey(skill.id))) {
                    prefs.getBoolean(enabledKey(skill.id), skill.defaultEnabled)
                } else {
                    skill.defaultEnabled
                }
                stored && skill.risk != LisaProRisk.BLOCKED
            }
            .map { it.id }
            .toSet()
        val initialUsage = allSkills.associate { skill ->
            skill.id to LisaProSkillUsage(
                lastUsedAtMs = prefs.getLong(lastUsedKey(skill.id), 0L),
                useCount = prefs.getInt(useCountKey(skill.id), 0),
            )
        }.filterValues { it.lastUsedAtMs > 0L || it.useCount > 0 }

        engine = LisaProSkillsEngine(
            initialSkills = allSkills,
            initialEnabledIds = initialEnabled,
            initialUsage = initialUsage,
            runner = LisaProSkillRunner { skill, payload, confirmed ->
                runSkill(skill, payload, confirmed)
            },
            baseAvailability = { skill -> availabilityOf(skill) },
            onEnabledChange = { id, enabled ->
                prefs.edit().putBoolean(enabledKey(id), enabled).apply()
            },
            onUsageRecorded = { id, lastUsedAtMs, useCount ->
                prefs.edit()
                    .putLong(lastUsedKey(id), lastUsedAtMs)
                    .putInt(useCountKey(id), useCount)
                    .apply()
            },
            onCustomSkillAdded = { skill -> persistCustomSkill(skill) },
        )
        skills = engine.skills
        enabledIds = engine.enabledIds
        usage = engine.usage
    }

    fun registerHandler(skillId: String, handler: LisaProSkillHandler) {
        handlers[skillId.trim().lowercase(Locale.ROOT)] = handler
    }

    fun unregisterHandler(skillId: String) {
        handlers.remove(skillId.trim().lowercase(Locale.ROOT))
    }

    fun setEnabled(skillId: String, enabled: Boolean): Boolean = engine.setEnabled(skillId, enabled)

    fun search(query: String, category: LisaProSkillCategory? = null): List<LisaProSkillDefinition> =
        engine.search(query, category)

    fun matchSkill(
        input: String,
        category: LisaProSkillCategory? = null,
        minConfidence: Float = LisaProSkillsEngine.MIN_MATCH_CONFIDENCE,
    ): LisaProSkillMatch? = engine.matchSkill(input, category, minConfidence)

    fun dispatch(
        skillId: String,
        payload: String = "",
        confirmed: Boolean = false,
    ): LisaProSkillResult = engine.dispatch(skillId, payload, confirmed)

    fun dispatchText(
        input: String,
        payload: String = input,
        confirmed: Boolean = false,
    ): LisaProSkillResult = engine.dispatchText(input, payload, confirmed)

    fun healthOf(skillId: String): LisaProSkillHealth = engine.healthOf(skillId)

    fun addCustomSkill(definition: LisaProSkillDefinition): LisaProSkillResult =
        engine.addCustomSkill(definition)

    fun lastCategoryFilter(): LisaProSkillCategory? =
        LisaProSkillCategory.fromName(prefs.getString(KEY_CATEGORY_FILTER, null))

    fun saveCategoryFilter(category: LisaProSkillCategory?) {
        prefs.edit().putString(KEY_CATEGORY_FILTER, category?.name).apply()
    }

    private fun availabilityOf(skill: LisaProSkillDefinition): LisaProSkillAvailability = when {
        handlers.containsKey(skill.id) -> LisaProSkillAvailability.READY
        skill.mode == LisaProExecutionMode.STUB -> LisaProSkillAvailability.STUB
        skill.mode == LisaProExecutionMode.NATIVE || skill.mode == LisaProExecutionMode.RELAY ->
            LisaProSkillAvailability.PENDING
        skill.mode == LisaProExecutionMode.INTENT || skill.mode == LisaProExecutionMode.ACCESSIBILITY ->
            if (canResolveIntent(defaultIntentFor(skill, ""))) LisaProSkillAvailability.READY
            else LisaProSkillAvailability.PENDING
        else -> LisaProSkillAvailability.PENDING
    }

    private fun runSkill(
        skill: LisaProSkillDefinition,
        payload: String,
        confirmed: Boolean,
    ): LisaProHandlerResult {
        handlers[skill.id]?.let { handler ->
            return runCatching { handler.invoke(context, payload) }
                .getOrElse { error ->
                    LisaProHandlerResult(false, "Handler error: ${error.message ?: "unknown"}")
                }
        }
        return when (skill.mode) {
            LisaProExecutionMode.STUB -> LisaProHandlerResult(
                false,
                "${skill.title} abhi stub mode me hai (handler pending).",
            )
            LisaProExecutionMode.RELAY -> LisaProHandlerResult(
                false,
                "${skill.title} ke liye relay/AI handler register karein.",
            )
            LisaProExecutionMode.NATIVE -> LisaProHandlerResult(
                false,
                "${skill.title} ka native handler register nahi hua (pending).",
            )
            LisaProExecutionMode.ACCESSIBILITY -> openIntent(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            )
            LisaProExecutionMode.INTENT -> {
                val intent = defaultIntentFor(skill, payload)
                if (intent == null) {
                    LisaProHandlerResult(false, "${skill.title} ke liye koi intent available nahi hai.")
                } else {
                    openIntent(intent)
                }
            }
        }
    }

    private fun defaultIntentFor(
        skill: LisaProSkillDefinition,
        payload: String,
    ): Intent? {
        val title = skill.title.lowercase(Locale.ROOT)
        val q = payload.trim()
        val encoded = Uri.encode(q.ifBlank { "nearby" })
        fun web(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        return when {
            title.contains("upi") -> Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
            title.contains("qr scanner") -> Intent("com.google.zxing.client.android.SCAN")
                .putExtra("SCAN_MODE", "QR_CODE_MODE")
            title.contains("google search") -> web(
                "https://www.google.com/search?q=${Uri.encode(q.ifBlank { "lisa" })}",
            )
            title.contains("maps navigation") ||
                title.contains("nearby places") ||
                title.contains("store locator") ||
                title.contains("fuel stop") ||
                title.contains("hospital lookup") ->
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded"))
            title.contains("live location") -> web(
                "https://www.google.com/maps/search/?api=1&query=$encoded",
            )
            title.contains("whatsapp") -> web("https://wa.me/?text=$encoded")
            title.contains("sms send") -> {
                val target = q.filter { it.isDigit() || it == '+' }
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$target"))
            }
            title.contains("email") -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            title.contains("sos dialer") -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
            title.contains("dialer") || title.contains("missed call") -> {
                val digits = q.filter { it.isDigit() || it == '+' }
                if (digits.isNotEmpty()) Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))
                else Intent(Intent.ACTION_DIAL)
            }
            title.contains("alarm") -> Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_MESSAGE, q.ifBlank { "Lisa alarm" })
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            }
            title.contains("timer") -> Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, 60)
                putExtra(AlarmClock.EXTRA_MESSAGE, q.ifBlank { "Lisa timer" })
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            }
            title.contains("wi-fi") -> Intent(Settings.ACTION_WIFI_SETTINGS)
            title.contains("bluetooth") -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            title.contains("accessibility") -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            title.contains("app lock") -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            title.contains("file picker") -> Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            title.contains("share sheet") -> Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, q)
            }
            title.contains("camera launch") -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            title.contains("gallery browse") -> Intent(
                Intent.ACTION_PICK,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            )
            title.contains("github") -> web("https://github.com")
            title.contains("gmail") -> web("https://mail.google.com")
            title.contains("drive") -> web("https://drive.google.com")
            title.contains("notion") -> web("https://www.notion.so")
            title.contains("slack") -> web("https://slack.com")
            title.contains("discord") -> web("https://discord.com")
            title.contains("dropbox") -> web("https://www.dropbox.com")
            title.contains("canva") -> web("https://www.canva.com")
            else -> null
        }
    }

    private fun canResolveIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return runCatching {
            intent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
    }

    private fun openIntent(intent: Intent): LisaProHandlerResult {
        val pm = context.packageManager
        val resolved = runCatching {
            intent.resolveActivityInfo(pm, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()
        if (resolved == null) {
            return LisaProHandlerResult(false, "Compatible app nahi mila.")
        }
        return runCatching {
            val launch = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            LisaProHandlerResult(true, "Opened ${resolved.packageName}")
        }.getOrElse { error ->
            LisaProHandlerResult(false, "Launch failed: ${error.message ?: "unknown"}")
        }
    }

    private fun loadCustomSkills(): List<LisaProSkillDefinition> {
        val raw = prefs.getString(KEY_CUSTOM_SKILLS, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val parsed = LisaProSkillManifestCodec.parseSafe(raw) ?: return emptyList()
        return parsed.skills.filter { skill ->
            baseSkills.none { it.id == skill.id } &&
                LisaProSkillManifestValidator.validate(
                    LisaProSkillManifest(skills = listOf(skill)),
                    requireExpectedCount = false,
                ).valid
        }
    }

    private fun persistCustomSkill(skill: LisaProSkillDefinition) {
        val current = loadCustomSkills().filterNot { it.id == skill.id } + skill
        prefs.edit()
            .putString(
                KEY_CUSTOM_SKILLS,
                LisaProSkillManifestCodec.serializeSkills(current, generatedAt = "custom"),
            )
            .apply()
    }

    private fun enabledKey(id: String) = "enabled_$id"
    private fun lastUsedKey(id: String) = "last_used_$id"
    private fun useCountKey(id: String) = "use_count_$id"

    companion object {
        private const val PREFS_NAME = "lisa_pro_skills_v2"
        private const val KEY_CUSTOM_SKILLS = "custom_skills_json"
        private const val KEY_CATEGORY_FILTER = "category_filter"
        const val CONFIRMATION_KEY_PREFIX = LisaProSkillsEngine.CONFIRMATION_KEY_PREFIX
    }
}

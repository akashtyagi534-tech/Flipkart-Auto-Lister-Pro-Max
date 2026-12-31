package com.lisa.ai.core

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lisa.ai.BuildConfig
import com.lisa.ai.market.LisaHubSyncBridge
import com.lisa.ai.market.LisaHubSyncResult
import com.lisa.ai.market.LisaMarketPlugin
import com.lisa.ai.market.LisaMarketRepository
import com.lisa.ai.memory.LisaJournalStore
import com.lisa.ai.security.LisaApiKeyFlow
import com.lisa.ai.skills.LisaHubCatalogEntry
import com.lisa.ai.skills.LisaHubCatalogPrompt
import com.lisa.ai.skills.LisaSkillDefinition
import com.lisa.ai.skills.LisaSkillItem
import com.lisa.ai.skills.LisaSkillPromptBridge
import com.lisa.ai.skills.LisaSkillsManifest
import com.lisa.ai.skills.LisaProSkillsDispatcher
import com.lisa.ai.skills.LisaSkillsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class LisaMessageRole {
    User,
    Assistant,
}

data class LisaChatMessage(
    val id: Long,
    val role: LisaMessageRole,
    val text: String,
    val usedFallback: Boolean = false,
)

class LisaViewModel(
    application: Application,
    private val engine: LisaAiEngine,
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        engine = ByokGeminiEngine(
            apiKeyProvider = {
                LisaApiKeyFlow.loadOrMigrateGeminiKey(application)
            },
            model = BuildConfig.GEMINI_MODEL,
        ),
    )

    val proSkills = LisaProSkillsDispatcher(application)

    private val skillsRepository = LisaSkillsRepository(application)
    private val initialSkillsManifest = skillsRepository.loadCachedManifest()
    private val _skillsManifest = MutableStateFlow(initialSkillsManifest)
    val skillsManifest: StateFlow<LisaSkillsManifest> = _skillsManifest.asStateFlow()
    private val _disabledSkillIds = MutableStateFlow<Set<String>>(emptySet())
    // Testing phase: every verified hub skill is unlocked/active by default.
    private val _activeSkillIds = MutableStateFlow(initialSkillsManifest.skills.map { it.id })
    val activeSkillIds: StateFlow<List<String>> = _activeSkillIds.asStateFlow()

    private val marketRepository = LisaMarketRepository(application)
    private val _marketPlugins = MutableStateFlow(marketRepository.loadCachedCatalog().plugins)
    val marketPlugins: StateFlow<List<LisaMarketPlugin>> = _marketPlugins.asStateFlow()

    private val _isSyncingHubs = MutableStateFlow(false)
    val isSyncingHubs: StateFlow<Boolean> = _isSyncingHubs.asStateFlow()

    private val _hubSyncMessage = MutableStateFlow<String?>(null)
    val hubSyncMessage: StateFlow<String?> = _hubSyncMessage.asStateFlow()

    private val journalStore = LisaJournalStore(application)

    private val _installedPluginIds = MutableStateFlow(marketRepository.getInstalledPluginIds())
    val installedPluginIds: StateFlow<Set<String>> = _installedPluginIds.asStateFlow()

    private val _uiState = MutableStateFlow<LisaUiState>(LisaUiState.Idle)
    val uiState: StateFlow<LisaUiState> = _uiState.asStateFlow()

    private val _messages = MutableStateFlow<List<LisaChatMessage>>(emptyList())
    val messages: StateFlow<List<LisaChatMessage>> = _messages.asStateFlow()

    private val _apiKey = MutableStateFlow(
        LisaApiKeyFlow.loadOrMigrateGeminiKey(application).orEmpty(),
    )
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _keepScreenAwake = MutableStateFlow(false)
    val keepScreenAwake: StateFlow<Boolean> = _keepScreenAwake.asStateFlow()

    private val sessionId: String = UUID.randomUUID().toString()
    private var nextMessageId: Long = 1L

    var onBargeIn: (() -> Unit)? = null
    var onReply: ((String) -> Unit)? = null

    fun setScreenKeepAwake(keepAwake: Boolean) {
        _keepScreenAwake.value = keepAwake
    }

    fun appendAssistantBubble(text: String) {
        val message = text.trim()
        if (message.isEmpty()) return
        val assistantMessage = LisaChatMessage(
            id = nextMessageId++,
            role = LisaMessageRole.Assistant,
            text = message,
            usedFallback = true,
        )
        _messages.update { history -> history + assistantMessage }
        if (_uiState.value == LisaUiState.Thinking) {
            _uiState.value = LisaUiState.Idle
        }
    }

    /** Adds a user bubble without calling the text engine (used when Gemini Live handles the turn). */
    fun appendUserBubble(text: String) {
        val message = text.trim()
        if (message.isEmpty()) return
        val userMessage = LisaChatMessage(
            id = nextMessageId++,
            role = LisaMessageRole.User,
            text = message,
        )
        _messages.update { history -> history + userMessage }
    }

    fun saveApiKey(apiKey: String) {
        val appContext = getApplication<Application>()
        val normalized = apiKey.trim()
        if (normalized.isEmpty()) {
            clearApiKey()
            return
        }
        if (LisaApiKeyFlow.saveGeminiKey(appContext, normalized)) {
            _apiKey.value = normalized
            if (_uiState.value is LisaUiState.Error) {
                _uiState.value = LisaUiState.Idle
            }
        }
    }

    fun clearApiKey() {
        LisaApiKeyFlow.clearGeminiKey(getApplication<Application>())
        _apiKey.value = ""
        if (_uiState.value is LisaUiState.Error) {
            _uiState.value = LisaUiState.Idle
        }
    }

    fun sendMessage(
        text: String,
        personaHint: String? = null,
        appendUserBubble: Boolean = true,
    ) {
        onBargeIn?.invoke()

        val message = text.trim()
        if (message.isEmpty() || _uiState.value == LisaUiState.Thinking) {
            return
        }

        val recentTurns = _messages.value
            .takeLast(MAX_CONTEXT_TURNS)
            .map { entry ->
                LisaTurnSnapshot(
                    isUser = entry.role == LisaMessageRole.User,
                    text = entry.text,
                )
            }
        val activeSkillIdsSnapshot = _activeSkillIds.value
        val skillsSnapshot = _skillsManifest.value.skills
        val pluginsSnapshot = _marketPlugins.value

        if (appendUserBubble) {
            val userMessage = LisaChatMessage(
                id = nextMessageId++,
                role = LisaMessageRole.User,
                text = message,
            )
            _messages.update { history -> history + userMessage }
        }
        _uiState.value = LisaUiState.Thinking

        viewModelScope.launch {
            val isOnline = LisaNetworkState.isOnline(getApplication())
            val mode = LisaOfflineOnlineGate.decide(message, isOnline)

            when (mode) {
                LisaExecutionMode.OFFLINE_CATALOG -> {
                    val reply = LisaOfflineOnlineGate.buildOfflineCatalogReply(
                        skillIds = skillsSnapshot.map { it.id },
                        pluginIds = pluginsSnapshot.map { it.id },
                    )
                    appendAssistantBubble(reply)
                    onReply?.invoke(reply)
                    return@launch
                }
                LisaExecutionMode.OFFLINE_NO_INTERNET_FALLBACK -> {
                    val reply = LisaOfflineOnlineGate.buildNoInternetReply()
                    appendAssistantBubble(reply)
                    onReply?.invoke(reply)
                    return@launch
                }
                LisaExecutionMode.OFFLINE_DEVICE -> {
                    if (!isOnline) {
                        val reply = LisaOfflineOnlineGate.buildNoInternetReply()
                        appendAssistantBubble(reply)
                        onReply?.invoke(reply)
                        return@launch
                    }
                    // Online device-like phrasing that the local router did not handle goes to Gemini.
                }
                LisaExecutionMode.ONLINE_GEMINI -> Unit
            }

            val outgoingMessage = withContext(Dispatchers.IO) {
                val skillGuidance = buildSkillGuidance(
                    userMessage = message,
                    activeSkillIds = activeSkillIdsSnapshot,
                    allSkills = skillsSnapshot,
                )
                val hubCatalogGuidance = LisaHubCatalogPrompt.buildContext(
                    skills = skillsSnapshot.map { LisaHubCatalogEntry(it.id, it.name) },
                    plugins = pluginsSnapshot.map { LisaHubCatalogEntry(it.id, it.name) },
                    userInput = message,
                )
                val personaGuidance = personaHint
                    ?.trim()
                    .orEmpty()
                    .takeIf { it.isNotBlank() }
                    ?.let { "[Persona]\n$it" }
                    .orEmpty()
                val combinedGuidance = listOf(personaGuidance, skillGuidance, hubCatalogGuidance)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")
                val contextBlock = LisaContextBridge.buildContextBlock(
                    recentTurns = recentTurns,
                    journalStore = journalStore,
                    skillGuidance = combinedGuidance,
                )
                if (contextBlock.isBlank()) {
                    message
                } else {
                    "[Context]\n$contextBlock\n\n[Message]\n$message"
                }
            }

            val result = engine.sendTurn(
                LisaTurnRequest(
                    sessionId = sessionId,
                    message = outgoingMessage,
                    activeSkillIds = activeSkillIdsSnapshot,
                ),
            )

            result.fold(
                onSuccess = { response ->
                    val assistantMessage = LisaChatMessage(
                        id = nextMessageId++,
                        role = LisaMessageRole.Assistant,
                        text = response.reply,
                        usedFallback = response.usedFallback,
                    )
                    _messages.update { history -> history + assistantMessage }
                    _uiState.value = LisaUiState.Speaking
                    onReply?.invoke(response.reply)
                    delay(SPEAKING_DISPLAY_MS)
                    if (_uiState.value == LisaUiState.Speaking) {
                        _uiState.value = LisaUiState.Idle
                    }
                },
                onFailure = { error ->
                    val errorMessage = error.message?.takeIf { it.isNotBlank() }
                        ?: "Lisa could not complete that request."
                    appendAssistantBubble("Error: $errorMessage")
                    _uiState.value = LisaUiState.Error(errorMessage)
                },
            )
        }
    }

    /**
     * Unlocked sync for both hubs through [LisaHubSyncBridge]. Payloads are verified by the
     * existing strict SHA-256 helpers inside the bridge/repositories before caching.
     */
    fun syncHubsUnlocked(onResult: (LisaHubSyncResult) -> Unit = {}) {
        viewModelScope.launch {
            _isSyncingHubs.value = true
            val result = LisaHubSyncBridge.syncAllUnlocked(
                onSaveSkillsManifest = { verifiedJson ->
                    val manifest = skillsRepository.cacheVerifiedManifest(verifiedJson)
                        ?: error("Verified skills manifest cache failed")
                    _skillsManifest.value = manifest
                    recomputeActiveSkills()
                },
                onSavePluginCatalog = { verifiedJson ->
                    val catalog = marketRepository.cacheVerifiedCatalog(verifiedJson)
                        ?: error("Verified plugin catalog cache failed")
                    _marketPlugins.value = catalog.plugins
                },
            )
            _isSyncingHubs.value = false
            _hubSyncMessage.value = result.statusMessage
            onResult(result)
        }
    }

    fun refreshSkills() {
        syncHubsUnlocked()
    }

    fun refreshMarket() {
        syncHubsUnlocked()
    }

    fun toggleSkill(skillId: String) {
        val active = _activeSkillIds.value.contains(skillId)
        val nextDisabled = if (active) {
            _disabledSkillIds.value + skillId
        } else {
            _disabledSkillIds.value - skillId
        }
        _disabledSkillIds.value = nextDisabled
        recomputeActiveSkills()
    }

    fun togglePlugin(pluginId: String) {
        val updated = marketRepository.setPluginInstalled(
            pluginId = pluginId,
            installed = !_installedPluginIds.value.contains(pluginId)
        )
        _installedPluginIds.value = updated
    }

    private fun recomputeActiveSkills() {
        _activeSkillIds.value = _skillsManifest.value.skills
            .map { it.id }
            .filterNot { it in _disabledSkillIds.value }
    }

    private fun buildSkillGuidance(
        userMessage: String,
        activeSkillIds: List<String>,
        allSkills: List<LisaSkillItem>,
    ): String {
        val activeIdSet = activeSkillIds.toSet()
        if (activeIdSet.isEmpty()) return ""
        val activeDefinitions = allSkills
            .filter { it.id in activeIdSet }
            .map { item ->
                LisaSkillDefinition(
                    id = item.id,
                    title = item.name,
                    promptHint = item.promptHint,
                    isLocalOnly = item.id.trim().lowercase() in LOCAL_ONLY_SKILL_IDS,
                )
            }
        return LisaSkillPromptBridge.buildActiveSkillContext(
            activeSkills = activeDefinitions,
            userInput = userMessage,
        )
    }

    companion object {
        private const val SPEAKING_DISPLAY_MS = 400L
        private const val MAX_CONTEXT_TURNS = 6
        private val LOCAL_ONLY_SKILL_IDS = setOf(
            "offline-call-control",
            "lisa-device-control",
            "lisa-phone-automation",
        )
    }
}

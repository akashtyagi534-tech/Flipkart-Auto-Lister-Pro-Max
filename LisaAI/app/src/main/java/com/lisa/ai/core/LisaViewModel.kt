package com.lisa.ai.core

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lisa.ai.BuildConfig
import com.lisa.ai.market.LisaMarketPlugin
import com.lisa.ai.market.LisaMarketRepository
import com.lisa.ai.memory.LisaJournalStore
import com.lisa.ai.security.LisaApiKeyFlow
import com.lisa.ai.skills.LisaSkillDefinition
import com.lisa.ai.skills.LisaSkillPromptBridge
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

    private val skillsRepository = LisaSkillsRepository(application)
    private val _activeSkillIds = MutableStateFlow(
        skillsRepository.loadCachedManifest().skills.filter { it.enabledByDefault }.map { it.id }
    )
    val activeSkillIds: StateFlow<List<String>> = _activeSkillIds.asStateFlow()

    private val marketRepository = LisaMarketRepository(application)
    private val _marketPlugins = MutableStateFlow(marketRepository.loadCachedCatalog().plugins)
    val marketPlugins: StateFlow<List<LisaMarketPlugin>> = _marketPlugins.asStateFlow()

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

    fun sendMessage(text: String) {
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

        val userMessage = LisaChatMessage(
            id = nextMessageId++,
            role = LisaMessageRole.User,
            text = message,
        )
        _messages.update { history -> history + userMessage }
        _uiState.value = LisaUiState.Thinking

        viewModelScope.launch {
            val outgoingMessage = withContext(Dispatchers.IO) {
                val skillGuidance = buildSkillGuidance(
                    userMessage = message,
                    activeSkillIds = activeSkillIdsSnapshot,
                )
                val contextBlock = LisaContextBridge.buildContextBlock(
                    recentTurns = recentTurns,
                    journalStore = journalStore,
                    skillGuidance = skillGuidance,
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

    fun refreshSkills() {
        viewModelScope.launch {
            skillsRepository.syncManifest().onSuccess { manifest ->
                _activeSkillIds.value = manifest.skills.filter { it.enabledByDefault }.map { it.id }
            }
        }
    }

    fun refreshMarket() {
        viewModelScope.launch {
            marketRepository.syncCatalog().onSuccess { catalog ->
                _marketPlugins.value = catalog.plugins
            }
        }
    }

    fun togglePlugin(pluginId: String) {
        val updated = marketRepository.setPluginInstalled(
            pluginId = pluginId,
            installed = !_installedPluginIds.value.contains(pluginId)
        )
        _installedPluginIds.value = updated
        val enabledFromMarket = _marketPlugins.value
            .filter { updated.contains(it.id) }
            .flatMap { it.skillIds }
            .distinct()
        val baseSkills = skillsRepository.loadCachedManifest().skills
            .filter { it.enabledByDefault }
            .map { it.id }
        _activeSkillIds.value = (baseSkills + enabledFromMarket).distinct()
    }

    private fun buildSkillGuidance(
        userMessage: String,
        activeSkillIds: List<String>,
    ): String {
        val activeIdSet = activeSkillIds.toSet()
        if (activeIdSet.isEmpty()) return ""
        val activeDefinitions = skillsRepository.loadCachedManifest().skills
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

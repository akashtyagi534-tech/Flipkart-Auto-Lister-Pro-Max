package com.lisa.ai.core

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lisa.ai.market.LisaMarketPlugin
import com.lisa.ai.market.LisaMarketRepository
import com.lisa.ai.offline.LisaCallController
import com.lisa.ai.offline.OfflineCommandResult
import com.lisa.ai.offline.OfflineCommandRouter
import com.lisa.ai.skills.LisaSkillsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
                application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_GEMINI_API_KEY, null)
            },
        ),
    )

    private val preferences: SharedPreferences =
        application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val offlineCommandRouter = OfflineCommandRouter(LisaCallController(application))

    private val skillsRepository = LisaSkillsRepository(application)
    private val _activeSkillIds = MutableStateFlow(
        skillsRepository.loadCachedManifest().skills.filter { it.enabledByDefault }.map { it.id }
    )
    val activeSkillIds: StateFlow<List<String>> = _activeSkillIds.asStateFlow()

    private val marketRepository = LisaMarketRepository(application)
    private val _marketPlugins = MutableStateFlow(marketRepository.loadCachedCatalog().plugins)
    val marketPlugins: StateFlow<List<LisaMarketPlugin>> = _marketPlugins.asStateFlow()

    private val _installedPluginIds = MutableStateFlow(marketRepository.getInstalledPluginIds())
    val installedPluginIds: StateFlow<Set<String>> = _installedPluginIds.asStateFlow()

    private val _uiState = MutableStateFlow<LisaUiState>(LisaUiState.Idle)
    val uiState: StateFlow<LisaUiState> = _uiState.asStateFlow()

    private val _messages = MutableStateFlow<List<LisaChatMessage>>(emptyList())
    val messages: StateFlow<List<LisaChatMessage>> = _messages.asStateFlow()

    private val _apiKey = MutableStateFlow(
        preferences.getString(KEY_GEMINI_API_KEY, "").orEmpty(),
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

    fun appendAssistantNote(text: String) {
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
        val normalized = apiKey.trim()
        _apiKey.value = normalized
        preferences.edit().apply {
            if (normalized.isEmpty()) {
                remove(KEY_GEMINI_API_KEY)
            } else {
                putString(KEY_GEMINI_API_KEY, normalized)
            }
        }.apply()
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

        val userMessage = LisaChatMessage(
            id = nextMessageId++,
            role = LisaMessageRole.User,
            text = message,
        )
        _messages.update { history -> history + userMessage }
        _uiState.value = LisaUiState.Thinking

        val offlineResult = offlineCommandRouter.handle(message)
        if (offlineResult is OfflineCommandResult.Handled) {
            val assistantMessage = LisaChatMessage(
                id = nextMessageId++,
                role = LisaMessageRole.Assistant,
                text = offlineResult.reply,
                usedFallback = true,
            )
            _messages.update { history -> history + assistantMessage }
            _uiState.value = LisaUiState.Speaking
            onReply?.invoke(offlineResult.reply)
            viewModelScope.launch {
                delay(SPEAKING_DISPLAY_MS)
                if (_uiState.value == LisaUiState.Speaking) {
                    _uiState.value = LisaUiState.Idle
                }
            }
            return
        }

        viewModelScope.launch {
            val result = engine.sendTurn(
                LisaTurnRequest(
                    sessionId = sessionId,
                    message = message,
                    activeSkillIds = _activeSkillIds.value,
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
                    _uiState.value = LisaUiState.Error(
                        error.message?.takeIf { it.isNotBlank() }
                            ?: "Lisa could not complete that request.",
                    )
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

    companion object {
        internal const val PREFS_NAME = "lisa_ai_settings"
        internal const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val SPEAKING_DISPLAY_MS = 400L
    }
}

package com.lisa.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lisa.ai.automation.LisaAccessibilityService
import com.lisa.ai.automation.LisaCommandResult
import com.lisa.ai.automation.LisaReminderQuickAction
import com.lisa.ai.avatar.LisaAvatarEmotionEngine
import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaLipSyncSource
import com.lisa.ai.companion.LisaAttachmentContext
import com.lisa.ai.companion.LisaGfPersonaAndAttachmentEngine
import com.lisa.ai.companion.LisaSocialAccessibilityExecutor
import com.lisa.ai.companion.LisaSocialDraft
import com.lisa.ai.companion.LisaSocialNotificationBus
import com.lisa.ai.companion.SocialAutomationStatus
import com.lisa.ai.companion.SocialAutomationStepState
import com.lisa.ai.companion.SocialSendPlan
import com.lisa.ai.core.LisaMessageRole
import com.lisa.ai.core.LisaUiState
import com.lisa.ai.core.LisaViewModel
import com.lisa.ai.market.LisaMarketPlugin
import com.lisa.ai.memory.LisaJournalBackupRunner
import com.lisa.ai.memory.LisaJournalSearch
import com.lisa.ai.memory.LisaJournalStore
import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionRouter
import com.lisa.ai.motion.LisaMotionState
import com.lisa.ai.offline.LisaCallController
import com.lisa.ai.skills.LisaProExecutionMode
import com.lisa.ai.skills.LisaProHandlerResult
import com.lisa.ai.skills.LisaProRisk
import com.lisa.ai.skills.LisaProSkillCategory
import com.lisa.ai.skills.LisaProSkillDefinition
import com.lisa.ai.skills.LisaProSkillHealth
import com.lisa.ai.skills.LisaProSkillUsage
import com.lisa.ai.skills.LisaProSkillsDispatcher
import com.lisa.ai.skills.LisaProSkillsEngine
import com.lisa.ai.skills.LisaSkillExecutor
import com.lisa.ai.skills.LisaSkillItem
import com.lisa.ai.ui.LisaAccessibilityHelpScreen
import com.lisa.ai.ui.LisaApiKeyOnboardingScreen
import com.lisa.ai.ui.LisaAvatarMood
import com.lisa.ai.ui.LisaAvatarMoodBridge
import com.lisa.ai.ui.LisaBottomTab
import com.lisa.ai.ui.LisaChatBubble
import com.lisa.ai.ui.LisaChatTabContent
import com.lisa.ai.ui.LisaCorePermissionsScreen
import com.lisa.ai.ui.LisaDrawerAction
import com.lisa.ai.ui.LisaDrawerActionRouter
import com.lisa.ai.ui.LisaDrawerOutcome
import com.lisa.ai.ui.LisaHomeStage
import com.lisa.ai.ui.LisaHomeTopBar
import com.lisa.ai.ui.LisaInfoScreen
import com.lisa.ai.ui.LisaLightBackground
import com.lisa.ai.ui.LisaLicenseModal
import com.lisa.ai.ui.LisaLicenseStore
import com.lisa.ai.ui.LisaLockedFeatureScreen
import com.lisa.ai.ui.LisaOnboardingPermissions
import com.lisa.ai.ui.LisaPermissionWizard
import com.lisa.ai.ui.LisaOnboardingStage
import com.lisa.ai.ui.LisaOnboardingStore
import com.lisa.ai.ui.LisaPalette
import com.lisa.ai.ui.LisaQuickActionItem
import com.lisa.ai.ui.LisaScreenHeader
import com.lisa.ai.ui.LisaSideDrawerContent
import com.lisa.ai.ui.LisaSplashOnboardingScreen
import com.lisa.ai.ui.LisaSystemPermissionsScreen
import com.lisa.ai.ui.LisaUpdateInfo
import com.lisa.ai.ui.LisaUpdateInstaller
import com.lisa.ai.ui.LisaUpdateModel
import com.lisa.ai.ui.LisaUpdatePromptDialog
import com.lisa.ai.ui.LisaUpdateStore
import com.lisa.ai.ui.LisaYaadeinScreen
import com.lisa.ai.ui.LisaProUnlockScreen
import com.lisa.ai.ui.LisaScannerScreen
import com.lisa.ai.ui.LisaSocialCompanionCard
import com.lisa.ai.ui.LisaVoiceStageBar
import com.lisa.ai.ui.LisaVoiceTransportBadge
import com.lisa.ai.ui.LisaWakePadBar
import com.lisa.ai.ui.lisaLearnedTasks
import com.lisa.ai.voice.LisaAlwaysOnWakeController
import com.lisa.ai.voice.LisaLiveVoiceBridge
import com.lisa.ai.voice.LisaLiveVoiceConfig
import com.lisa.ai.voice.LisaPersonaVoicePresets
import com.lisa.ai.voice.LisaVoiceLanguage
import com.lisa.ai.voice.LisaVoiceSettingsStore
import com.lisa.ai.voice.LisaVoiceController
import com.lisa.ai.voice.LisaVoiceEvent
import com.lisa.ai.voice.LisaVoicePreset
import com.lisa.ai.voice.LisaWakeForegroundService
import com.lisa.ai.voice.LisaVoskWakeSetup
import com.lisa.ai.voice.LisaWakePackValidator
import com.lisa.ai.voice.LisaWakeSensitivity
import com.lisa.ai.voice.LisaWakeSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class LisaHomeSheet {
    ApiKey,
    Journal,
    Skills,
}

private enum class LisaSecondaryRoute {
    ACCESSIBILITY,
    LICENSE,
    MARKETING,
    SETTINGS,
    PRIVACY,
    ABOUT,
    RULES,
    NOTIFICATIONS,
}

class MainActivity : ComponentActivity() {
    private val viewModel: LisaViewModel by viewModels()
    private val voiceEvent = MutableStateFlow<LisaVoiceEvent?>(null)
    private val motionState = MutableStateFlow(LisaMotionState())
    private val selectedPresetId = MutableStateFlow<String?>(null)
    private val selectedLanguage = MutableStateFlow(LisaVoiceLanguage.HINGLISH)
    private val livePreferred = MutableStateFlow(true)
    private val pendingConfirmation =
        MutableStateFlow<LisaCommandResult.NeedsConfirmation?>(null)
    private var pendingProPayload: String = ""
    private var pendingSocialPlan: SocialSendPlan? = null
    private val socialAutomationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var rawAiReply: String? = null
    private val attachmentContext = mutableStateOf<LisaAttachmentContext?>(null)
private lateinit var voiceController: LisaVoiceController
    private lateinit var liveVoiceBridge: LisaLiveVoiceBridge
    private var voiceSettingsStore: LisaVoiceSettingsStore? = null
    private var pendingLivePrompt: String? = null
    private lateinit var callController: LisaCallController
    private lateinit var skillExecutor: LisaSkillExecutor

    private val recordAudioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                voiceController.startListening()
            } else {
                voiceEvent.value = LisaVoiceEvent.Error(
                    "Microphone permission denied. Text chat is still available.",
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        voiceSettingsStore = LisaVoiceSettingsStore(applicationContext).also { store ->
            selectedPresetId.value = store.selectedPresetId()
            selectedLanguage.value = store.language()
            livePreferred.value = store.isLivePreferred()
        }

        callController = LisaCallController(applicationContext)
        skillExecutor = LisaSkillExecutor(
            context = this,
            hostActivity = this,
            onCallAction = { answer ->
                if (answer) callController.answerCall() else callController.endCall()
            },
            onAccessibilityAction = { action ->
                LisaAccessibilityService.instance?.performShortcut(action) == true
            },
            onScreenKeepAwakeChange = { keep ->
                viewModel.setScreenKeepAwake(keep)
            },
        )
        voiceController = LisaVoiceController(applicationContext) { event ->
            runOnUiThread {
                if (event is LisaVoiceEvent.Error && isNoMatchSpeechError(event.message)) {
                    voiceEvent.value = null
                    return@runOnUiThread
                }
                voiceEvent.value = event
                if (event is LisaVoiceEvent.FinalTranscript) {
                    rawAiReply = event.text
                    sendUserMessage(event.text)
                }
            }
        }
        viewModel.onBargeIn = {
            voiceEvent.value = null
            voiceController.bargeIn()
        }
        viewModel.onReply = { reply ->
            // Use GF persona + attachment engine to format reply, detect mood, sanitize attachment, chunk speech
            val prepared = LisaGfPersonaAndAttachmentEngine.prepareReply(
                userMessage = reply,
                rawAiReply = rawAiReply ?: reply,
                userName = "Babu",
                attachment = attachmentContext.value,
            )
            // Update avatar emotion + voice style
            val emoState = LisaGfPersonaAndAttachmentEngine.toAvatarEmotionState(prepared)
            // Speak using the prepared reply's display text + GF voice style
            speakAssistantReply(prepared.displayText)
            // Update UI state for mood/voice
            rawAiReply = prepared.displayText  // store for future mood detection
        }
        voiceController.bindCallbacks(
            onInterrupt = {
                voiceEvent.value = null
            },
            onWakeWord = {
                runOnUiThread {
                    LisaWakeForegroundService.triggerWakeGlow(applicationContext)
                    val hasMic = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        voiceEvent.value = null
                        voiceController.startListening()
                    }
                }
            },
        )
        // Gemini Live full-duplex transport with honest fallback to LisaVoiceProsody + TTS.
        liveVoiceBridge = LisaLiveVoiceBridge(
            context = applicationContext,
            onLipSyncUpdate = { source -> voiceController.onLiveLipSync(source) },
            onSpeakingChanged = { speaking -> voiceController.onLiveSpeaking(speaking) },
            onTranscriptDelta = { text, isFinal ->
                if (isFinal) {
                    pendingLivePrompt = null
                    viewModel.appendAssistantBubble(text)
                }
            },
            onTransportChanged = { mode, reason ->
                if (mode == com.lisa.ai.voice.LisaVoiceTransportMode.LOCAL_PROSODY_TTS &&
                    !reason.isNullOrBlank() &&
                    livePreferred.value &&
                    viewModel.apiKey.value.isNotBlank()
                ) {
                    Toast.makeText(applicationContext, reason, Toast.LENGTH_SHORT).show()
                }
            },
            onFallbackToLocal = { _, pendingPrompt ->
                val pending = pendingPrompt
                if (pending != null && pending == pendingLivePrompt) {
                    pendingLivePrompt = null
                    // Live dropped mid-turn: finish the same prompt through text + prosody TTS.
                    viewModel.sendMessage(
                        text = pending,
                        personaHint = currentPersonaPrompt(),
                        appendUserBubble = false,
                    )
                }
            },
        )
        voiceController.attachLiveBargeIn { liveVoiceBridge.bargeIn() }

        // Register real, truthful handlers for a few genuinely wired Lisa skills.
        viewModel.proSkills.registerHandler("skill_002") { _, _ ->
            LisaWakeForegroundService.triggerWakeNow()
            LisaProHandlerResult(true, "Wake word trigger ho gaya.")
        }
        viewModel.proSkills.registerHandler("skill_004") { _, _ ->
            if (voiceController.isSpeakingNow) {
                voiceController.bargeIn()
                LisaProHandlerResult(true, "Lisa ki speech interrupt kar di.")
            } else {
                LisaProHandlerResult(false, "Lisa abhi bol nahi rahi.")
            }
        }
        viewModel.proSkills.registerHandler("skill_049") { _, _ ->
            LisaProHandlerResult(true, readBatteryLabel(applicationContext))
        }
        LisaWakeForegroundService.setOnWakeCallback {
            voiceController.triggerWakeWordDetected()
        }
        handleAlwaysOnIntent(intent)

        setContent {
            val isListening by voiceController.isListening.collectAsStateWithLifecycle()
            val isSpeaking by voiceController.isSpeaking.collectAsStateWithLifecycle()
            val currentVoiceEvent by voiceEvent.collectAsStateWithLifecycle()
            val motion by motionState.collectAsStateWithLifecycle()
            val currentPresetId by selectedPresetId.collectAsStateWithLifecycle()
            val currentLanguage by selectedLanguage.collectAsStateWithLifecycle()
            val currentLivePreferred by livePreferred.collectAsStateWithLifecycle()
            val currentApiKey by viewModel.apiKey.collectAsStateWithLifecycle()
            val transportMode by liveVoiceBridge.transportMode.collectAsStateWithLifecycle()
            val currentConfirmation by pendingConfirmation.collectAsStateWithLifecycle()
            val lipSyncSource by voiceController.lipSyncSource.collectAsStateWithLifecycle()

            // (Re)connect Live only when the BYOK key, transport preference, language or
            // personality actually changes. Missing key / offline -> Local Prosody TTS.
            LaunchedEffect(currentApiKey, currentLivePreferred, currentLanguage, currentPresetId) {
                liveVoiceBridge.connectGeminiLive(
                    LisaLiveVoiceConfig(
                        apiKey = currentApiKey,
                        personalityPrompt = LisaPersonaVoicePresets.buildPersonaPrompt(
                            resolveActiveVoicePreset(),
                            currentLanguage,
                        ),
                        languageCode = currentLanguage.ttsLocaleTag,
                        preferLiveWs = currentLivePreferred,
                    ),
                )
            }

            // One-shot avatar actions (wave, walk, 360, namaste, ...) return to idle
            // (or the live voice mode) automatically once their animation finishes.
            LaunchedEffect(motion.mode, motion.actionNonce, motion.danceEnabled) {
                if (!motion.danceEnabled && LisaMotionRouter.isOneShot(motion.mode)) {
                    delay(LisaMotionRouter.durationMs(motion.mode))
                    motionState.value = LisaMotionRouter.completeAction(
                        current = motionState.value,
                        isListening = voiceController.isListening.value,
                        isSpeaking = voiceController.isSpeaking.value,
                    )
                }
            }

            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LisaPalette.BgBottom,
                ) {
                    LisaAppRoot(
                        viewModel = viewModel,
                        isListening = isListening,
                        isSpeaking = isSpeaking,
                        voiceEvent = currentVoiceEvent,
                        motionState = motion,
                        lipSyncSource = lipSyncSource,
                        selectedPresetId = currentPresetId,
                        transportMode = transportMode,
                        livePreferred = currentLivePreferred,
                        onToggleLiveVoice = { toggleLiveVoice() },
                        activeLanguage = currentLanguage,
                        onSelectLanguage = { language ->
                            selectedLanguage.value = language
                            voiceSettingsStore?.setLanguage(language)
                        },
                        onSelectVoicePreset = { presetId ->
                            selectedPresetId.value = presetId
                            voiceSettingsStore?.setSelectedPresetId(presetId)
                        },
                        onPreviewVoicePreset = { preset ->
                            voiceController.applyPreset(preset)
                            voiceController.speak(
                                text = preset.promptStyleHint,
                                languageTag = selectedLanguage.value.ttsLocaleTag,
                                preferredStyle = preset.styleHint,
                            )
                        },
                        onMicClick = {
                            if (voiceController.isListening.value) {
                                voiceEvent.value = null
                                voiceController.stopListening()
                            } else {
                                startVoiceInput()
                            }
                        },
                        onInterruptClick = {
                            voiceEvent.value = null
                            voiceController.bargeIn()
                        },
                        onSendMessage = { text -> sendUserMessage(text) },
                        onRequestSocialReply = { draft -> requestSocialReplyConfirmation(draft) },
                        onOpenSocialFallback = { draft -> openSocialAppFallback(draft) },
                        onVoiceStateChanged = { listening, speaking ->
                            // Pause the offline wake loop while Lisa is active so her own
                            // voice cannot self-trigger wake; barge-in/lip-sync stay owned
                            // by LisaVoiceController (silence => mouth closed).
                            LisaWakeForegroundService.setVoiceBusy(listening || speaking)
                            motionState.value = LisaMotionRouter.resolveCommand(
                                rawInput = "",
                                current = motionState.value,
                                isListening = listening,
                                isSpeaking = speaking,
                            )
                        },
                        onToggleDance = {
                            val current = motionState.value
                            motionState.value = LisaMotionRouter.resolveCommand(
                                rawInput = if (current.danceEnabled) "stop dance" else "dance",
                                current = current,
                                isListening = voiceController.isListening.value,
                                isSpeaking = voiceController.isSpeaking.value,
                            )
                        },
                        pendingConfirmation = currentConfirmation,
                        onConfirmShortcut = { confirm -> confirmShortcut(confirm) },
                        onCancelShortcut = { cancelShortcut() },
                        onTriggerWakeNow = {
                            LisaWakeForegroundService.triggerWakeNow()
                        },
                    )
                }
            }
        }
    }

    private fun resolveActiveVoicePreset(): LisaVoicePreset =
        LisaPersonaVoicePresets.resolveForState(
            activeSkillIds = viewModel.activeSkillIds.value.toSet(),
            installedPluginIds = viewModel.installedPluginIds.value,
            selectedPresetId = selectedPresetId.value,
        )

    private fun currentPersonaPrompt(): String =
        LisaPersonaVoicePresets.buildPersonaPrompt(
            preset = resolveActiveVoicePreset(),
            language = selectedLanguage.value,
        )

    private fun toggleLiveVoice() {
        val next = !livePreferred.value
        livePreferred.value = next
        voiceSettingsStore?.setLivePreferred(next)
        if (next && viewModel.apiKey.value.isBlank()) {
            Toast.makeText(
                this,
                "Gemini Live ke liye API key chahiye — abhi Local Prosody TTS active rahega.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun sendUserMessage(text: String) {
        motionState.value = LisaMotionRouter.resolveCommand(
            rawInput = text,
            current = motionState.value,
            isListening = voiceController.isListening.value,
            isSpeaking = voiceController.isSpeaking.value,
        )
        submitUserCommand(text)
    }

    private fun submitUserCommand(rawText: String) {
        val clean = rawText.trim()
        if (clean.isBlank()) return

        val result = skillExecutor.execute(
            skillId = "lisa-device-control",
            userInput = clean,
        )
        when {
            result.requiresConfirmation && !result.confirmationKey.isNullOrBlank() -> {
                pendingProPayload = ""
                pendingConfirmation.value = LisaCommandResult.NeedsConfirmation(
                    actionKey = result.confirmationKey,
                    prompt = result.reply,
                )
                viewModel.appendAssistantBubble(result.reply)
                speakAssistantReply(result.reply)
            }
            result.handled -> {
                pendingConfirmation.value = null
                viewModel.appendAssistantBubble(result.reply)
                speakAssistantReply(result.reply)
            }
            else -> {
                pendingConfirmation.value = null
                val proMatch = viewModel.proSkills.matchSkill(clean)
                val proResult = if (proMatch != null && proMatch.confidence >= 0.85f) {
                    viewModel.proSkills.dispatchText(
                        input = clean,
                        payload = clean,
                        confirmed = false,
                    )
                } else {
                    null
                }
                when {
                    proResult != null && proResult.requiresConfirmation && proResult.confirmationKey != null -> {
                        pendingProPayload = clean
                        pendingConfirmation.value = LisaCommandResult.NeedsConfirmation(
                            actionKey = proResult.confirmationKey,
                            prompt = proResult.message,
                        )
                        viewModel.appendAssistantBubble(proResult.message)
                        speakAssistantReply(proResult.message)
                    }
                    proResult != null && proResult.success -> {
                        pendingProPayload = ""
                        viewModel.appendAssistantBubble(proResult.message)
                        speakAssistantReply(proResult.message)
                    }
                    proResult != null && (proResult.blocked || proResult.disabled) -> {
                        pendingProPayload = ""
                        viewModel.appendAssistantBubble(proResult.message)
                        speakAssistantReply(proResult.message)
                    }
                    else -> {
                        val reminder = LisaReminderQuickAction.parseRequest(clean)
                        if (reminder != null &&
                            LisaReminderQuickAction.scheduleReminder(applicationContext, reminder)
                        ) {
                            val reply = "Reminder set kar diya: ${reminder.message}"
                            viewModel.appendAssistantBubble(reply)
                            speakAssistantReply(reply)
                        } else {
                            val liveSent = liveVoiceBridge.sendUserPromptLive(clean)
                            if (liveSent) {
                                pendingLivePrompt = clean
                                viewModel.appendUserBubble(clean)
                            } else {
                                pendingLivePrompt = null
                                viewModel.sendMessage(
                                    text = clean,
                                    personaHint = currentPersonaPrompt(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleSocialSendStatus(status: SocialAutomationStatus) {
        when (status.state) {
            SocialAutomationStepState.READY_TO_SEND -> {
                pendingConfirmation.value = LisaCommandResult.NeedsConfirmation(
                    actionKey = "social_send:${status.plan?.packageName ?: "unknown"}",
                    prompt = status.detail,
                )
                viewModel.appendAssistantBubble(status.detail)
                speakAssistantReply(status.detail)
            }
            SocialAutomationStepState.SENT -> {
                pendingSocialPlan = null
                viewModel.appendAssistantBubble(status.detail)
                speakAssistantReply(status.detail)
            }
            SocialAutomationStepState.FAILED,
            SocialAutomationStepState.OPENING_APP,
            SocialAutomationStepState.SEARCHING_CONTACT,
            SocialAutomationStepState.FILLING_MESSAGE -> {
                pendingSocialPlan = null
                viewModel.appendAssistantBubble(status.detail)
                speakAssistantReply(status.detail)
            }
            else -> {
                pendingSocialPlan = null
            }
        }
    }

    private fun confirmShortcut(confirm: LisaCommandResult.NeedsConfirmation) {
        if (confirm.actionKey.startsWith(LisaSocialNotificationBus.CONFIRMATION_PREFIX)) {
            val draftId = confirm.actionKey.removePrefix(
                LisaSocialNotificationBus.CONFIRMATION_PREFIX,
            )
            pendingProPayload = ""
            pendingConfirmation.value = null
            val draft = LisaSocialNotificationBus.findDraft(draftId)
            if (draft == null) {
                val reply = "Message draft ab available nahi hai."
                viewModel.appendAssistantBubble(reply)
                speakAssistantReply(reply)
                return
            }
            val reply = if (LisaSocialNotificationBus.trySendInlineReply(applicationContext, draft)) {
                "${draft.channel.label} par ${draft.sender} ko reply bhej diya."
            } else if (LisaSocialNotificationBus.openFallbackApp(applicationContext, draft)) {
                "Inline reply available nahi tha — ${draft.channel.label} khol diya, draft clipboard me copy hai."
            } else {
                "Reply bhejne me dikkat aayi — ${draft.channel.label} app open nahi ho paayi."
            }
            viewModel.appendAssistantBubble(reply)
            speakAssistantReply(reply)
            return
        }
        // Handle social send-plan confirmations: re-launch Accessibility executor with allowFinalSendClick=true
        if (confirm.actionKey.startsWith("social_send:")) {
            val plan = pendingSocialPlan
            pendingSocialPlan = null
            pendingConfirmation.value = null
            if (plan == null) {
                val reply = "Social send plan ab available nahi hai."
                viewModel.appendAssistantBubble(reply)
                speakAssistantReply(reply)
                return
            }
            socialAutomationScope.launch {
                val status = LisaSocialAccessibilityExecutor.executePlan(
                    context = applicationContext,
                    service = LisaAccessibilityService.instance,
                    plan = plan,
                    allowFinalSendClick = true,
                )
                runOnUiThread { handleSocialSendStatus(status) }
            }
            return
        }
        if (confirm.actionKey.startsWith(LisaProSkillsEngine.CONFIRMATION_KEY_PREFIX)) {
            val skillId = confirm.actionKey.removePrefix(LisaProSkillsEngine.CONFIRMATION_KEY_PREFIX)
            val payload = pendingProPayload
            pendingProPayload = ""
            pendingConfirmation.value = null
            val proResult = viewModel.proSkills.dispatch(skillId, payload, confirmed = true)
            viewModel.appendAssistantBubble(proResult.message)
            speakAssistantReply(proResult.message)
            return
        }
        pendingProPayload = ""
        val result = skillExecutor.executeConfirmed(confirm.actionKey)
        pendingConfirmation.value = null
        viewModel.appendAssistantBubble(result.reply)
        speakAssistantReply(result.reply)
    }

    private fun isNoMatchSpeechError(message: String): Boolean {
        val prefix = "STT error code:"
        if (!message.startsWith(prefix)) return false
        val code = message.removePrefix(prefix).trim().toIntOrNull()
        return code == SpeechRecognizer.ERROR_NO_MATCH
    }

    private fun requestSocialReplyConfirmation(draft: LisaSocialDraft) {
        if (!draft.canSuggestReply) return
        pendingProPayload = ""
        pendingConfirmation.value = LisaCommandResult.NeedsConfirmation(
            actionKey = draft.confirmationKey,
            prompt = "${draft.channel.label} par ${draft.sender} ko bhejna hai: \"${draft.suggestedReply}\"",
        )
    }

    private fun openSocialAppFallback(draft: LisaSocialDraft) {
        val opened = LisaSocialNotificationBus.openFallbackApp(applicationContext, draft)
        val notice = when {
            opened && draft.canSuggestReply ->
                "${draft.channel.label} khol diya — draft clipboard me copy hai."
            opened -> "${draft.channel.label} khol diya."
            else -> "${draft.channel.label} open nahi ho paayi."
        }
        Toast.makeText(applicationContext, notice, Toast.LENGTH_SHORT).show()
    }

    private fun cancelShortcut() {
        pendingProPayload = ""
        pendingConfirmation.value = null
        viewModel.appendAssistantBubble("Action cancel कर दिया.")
    }

    private fun speakAssistantReply(reply: String) {
        voiceEvent.value = null
        // Local replies (skills, reminders, confirmations) must never overlap Live PCM audio.
        if (::liveVoiceBridge.isInitialized) {
            liveVoiceBridge.bargeIn()
        }
        val preset = resolveActiveVoicePreset()
        voiceController.applyPreset(preset)
        val expression = LisaAvatarEmotionEngine.detectExpression(reply)
        val style = LisaAvatarEmotionEngine.voiceStyle(expression)
        voiceController.speak(
            text = reply,
            languageTag = selectedLanguage.value.ttsLocaleTag,
            pitchScale = style.pitchScale,
            rateScale = style.rateScale,
            emotion = LisaAvatarEmotionEngine.stateFor(expression),
            preferredStyle = preset.styleHint,
        )
    }

    private fun startVoiceInput() {
        voiceEvent.value = null
        val permissionGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) {
            voiceController.startListening()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAlwaysOnIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        LisaAlwaysOnWakeController.syncOnResume(applicationContext)
    }

    private fun handleAlwaysOnIntent(intent: Intent?) {
        when (intent?.action) {
            LisaAlwaysOnWakeController.ACTION_START_ALWAYS_ON -> {
                LisaAlwaysOnWakeController.setEnabled(applicationContext, true)
            }
            LisaAlwaysOnWakeController.ACTION_STOP_ALWAYS_ON -> {
                LisaAlwaysOnWakeController.setEnabled(applicationContext, false)
            }
        }
    }

    override fun onDestroy() {
        LisaWakeForegroundService.setOnWakeCallback(null)
        viewModel.onBargeIn = null
        viewModel.onReply = null
        LisaWakeForegroundService.setVoiceBusy(false)
        if (::voiceController.isInitialized) {
            voiceController.attachLiveBargeIn(null)
        }
        if (::liveVoiceBridge.isInitialized) {
            liveVoiceBridge.shutdown()
        }
        if (::voiceController.isInitialized) {
            voiceController.release()
        }
        super.onDestroy()
    }
}

// ---------------------------------------------------------------------------
// Root: persisted onboarding pipeline -> main shell
// ---------------------------------------------------------------------------

@Composable
private fun LisaAppRoot(
    viewModel: LisaViewModel,
    isListening: Boolean,
    isSpeaking: Boolean,
    voiceEvent: LisaVoiceEvent?,
    motionState: LisaMotionState,
    lipSyncSource: LisaLipSyncSource,
    selectedPresetId: String?,
    transportMode: com.lisa.ai.voice.LisaVoiceTransportMode,
    livePreferred: Boolean,
    onToggleLiveVoice: () -> Unit,
    activeLanguage: LisaVoiceLanguage,
    onSelectLanguage: (LisaVoiceLanguage) -> Unit,
    onSelectVoicePreset: (String) -> Unit,
    onPreviewVoicePreset: (LisaVoicePreset) -> Unit,
    onMicClick: () -> Unit,
    onInterruptClick: () -> Unit,
    onSendMessage: (String) -> Unit,
    onRequestSocialReply: (LisaSocialDraft) -> Unit,
    onOpenSocialFallback: (LisaSocialDraft) -> Unit,
    onVoiceStateChanged: (Boolean, Boolean) -> Unit,
    onToggleDance: () -> Unit,
    pendingConfirmation: LisaCommandResult.NeedsConfirmation?,
    onConfirmShortcut: (LisaCommandResult.NeedsConfirmation) -> Unit,
    onCancelShortcut: () -> Unit,
    onTriggerWakeNow: () -> Unit,
) {
    val context = LocalContext.current
    val onboardingStore = remember(context) { LisaOnboardingStore(context.applicationContext) }
    val savedApiKey by viewModel.apiKey.collectAsStateWithLifecycle()
    var stage by rememberSaveable {
        mutableStateOf(
            if (onboardingStore.isCompleted()) LisaOnboardingStage.Home else LisaOnboardingStage.Splash,
        )
    }
    var soundEnabled by rememberSaveable { mutableStateOf(onboardingStore.soundEnabled()) }
    val toggleSound = {
        soundEnabled = !soundEnabled
        onboardingStore.setSoundEnabled(soundEnabled)
    }

    when (stage) {
        LisaOnboardingStage.Splash -> LisaSplashOnboardingScreen(
            soundEnabled = soundEnabled,
            onToggleSound = toggleSound,
            onSkip = { stage = LisaOnboardingStage.ApiKey },
            onStart = { stage = LisaOnboardingStage.ApiKey },
        )

        LisaOnboardingStage.ApiKey -> LisaApiKeyOnboardingScreen(
            initialKey = savedApiKey,
            hasSavedKey = savedApiKey.isNotBlank(),
            soundEnabled = soundEnabled,
            onToggleSound = toggleSound,
            onSaveAndContinue = { key ->
                if (key.isNotBlank()) viewModel.saveApiKey(key)
                stage = LisaOnboardingStage.CorePermissions
            },
            onUseExistingKey = { stage = LisaOnboardingStage.CorePermissions },
            onSkip = { stage = LisaOnboardingStage.CorePermissions },
        )

        LisaOnboardingStage.CorePermissions -> LisaCorePermissionsScreen(
            onNext = { stage = LisaOnboardingStage.SystemPermissions },
            onSkip = { stage = LisaOnboardingStage.SystemPermissions },
        )

        LisaOnboardingStage.SystemPermissions -> LisaSystemPermissionsScreen(
            onDone = {
                onboardingStore.markCompleted()
                stage = LisaOnboardingStage.Home
            },
            onSkip = {
                onboardingStore.markCompleted()
                stage = LisaOnboardingStage.Home
            },
        )

        LisaOnboardingStage.Home -> LisaMainShell(
            viewModel = viewModel,
            onboardingStore = onboardingStore,
            isListening = isListening,
            isSpeaking = isSpeaking,
            voiceEvent = voiceEvent,
            motionState = motionState,
            lipSyncSource = lipSyncSource,
            selectedPresetId = selectedPresetId,
            transportMode = transportMode,
            livePreferred = livePreferred,
            onToggleLiveVoice = onToggleLiveVoice,
            activeLanguage = activeLanguage,
            onSelectLanguage = onSelectLanguage,
            onSelectVoicePreset = onSelectVoicePreset,
            onPreviewVoicePreset = onPreviewVoicePreset,
            onMicClick = onMicClick,
            onInterruptClick = onInterruptClick,
            onSendMessage = onSendMessage,
            onRequestSocialReply = onRequestSocialReply,
            onOpenSocialFallback = onOpenSocialFallback,
            onVoiceStateChanged = onVoiceStateChanged,
            onToggleDance = onToggleDance,
            pendingConfirmation = pendingConfirmation,
            onConfirmShortcut = onConfirmShortcut,
            onCancelShortcut = onCancelShortcut,
            onTriggerWakeNow = onTriggerWakeNow,
            onReplayCorePermissions = { stage = LisaOnboardingStage.CorePermissions },
            onReplaySystemPermissions = { stage = LisaOnboardingStage.SystemPermissions },
        )
    }
}

// ---------------------------------------------------------------------------
// Main shell: drawer + tabs + secondary screens + sheets + overlays
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LisaMainShell(
    viewModel: LisaViewModel,
    onboardingStore: LisaOnboardingStore,
    isListening: Boolean,
    isSpeaking: Boolean,
    voiceEvent: LisaVoiceEvent?,
    motionState: LisaMotionState,
    lipSyncSource: LisaLipSyncSource,
    selectedPresetId: String?,
    transportMode: com.lisa.ai.voice.LisaVoiceTransportMode,
    livePreferred: Boolean,
    onToggleLiveVoice: () -> Unit,
    activeLanguage: LisaVoiceLanguage,
    onSelectLanguage: (LisaVoiceLanguage) -> Unit,
    onSelectVoicePreset: (String) -> Unit,
    onPreviewVoicePreset: (LisaVoicePreset) -> Unit,
    onMicClick: () -> Unit,
    onInterruptClick: () -> Unit,
    onSendMessage: (String) -> Unit,
    onRequestSocialReply: (LisaSocialDraft) -> Unit,
    onOpenSocialFallback: (LisaSocialDraft) -> Unit,
    onVoiceStateChanged: (Boolean, Boolean) -> Unit,
    onToggleDance: () -> Unit,
    pendingConfirmation: LisaCommandResult.NeedsConfirmation?,
    onConfirmShortcut: (LisaCommandResult.NeedsConfirmation) -> Unit,
    onCancelShortcut: () -> Unit,
    onTriggerWakeNow: () -> Unit,
    onReplayCorePermissions: () -> Unit,
    onReplaySystemPermissions: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val journalStore = remember(context) { LisaJournalStore(context.applicationContext) }
    val licenseStore = remember(context) { LisaLicenseStore(context.applicationContext) }
    val updateStore = remember(context) { LisaUpdateStore(context.applicationContext) }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val savedApiKey by viewModel.apiKey.collectAsStateWithLifecycle()
    val skillsManifest by viewModel.skillsManifest.collectAsStateWithLifecycle()
    val activeSkillIds by viewModel.activeSkillIds.collectAsStateWithLifecycle()
    val marketPlugins by viewModel.marketPlugins.collectAsStateWithLifecycle()
    val installedPluginIds by viewModel.installedPluginIds.collectAsStateWithLifecycle()
    val isSyncingHubs by viewModel.isSyncingHubs.collectAsStateWithLifecycle()
    val hubSyncMessage by viewModel.hubSyncMessage.collectAsStateWithLifecycle()
    val socialDrafts by LisaSocialNotificationBus.drafts.collectAsStateWithLifecycle()
    val latestSocialDraft = socialDrafts.lastOrNull()
    var notificationAccessGranted by remember {
        mutableStateOf(LisaPermissionWizard.isNotificationAccessGranted(context))
    }
    val activePreset = LisaPersonaVoicePresets.resolveForState(
        activeSkillIds = activeSkillIds.toSet(),
        installedPluginIds = installedPluginIds,
        selectedPresetId = selectedPresetId,
    )

    var apiKeyDraft by rememberSaveable { mutableStateOf(savedApiKey) }
    var messageDraft by rememberSaveable { mutableStateOf("") }
    var activeSheet by rememberSaveable { mutableStateOf<LisaHomeSheet?>(null) }
    var journalNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var journalQuery by rememberSaveable { mutableStateOf("") }
    var yaadeinNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var currentDrawerAction by rememberSaveable { mutableStateOf(LisaDrawerAction.HOME) }
    var activeBottomTab by rememberSaveable { mutableStateOf(LisaBottomTab.HOME) }
    var secondaryRoute by rememberSaveable { mutableStateOf<LisaSecondaryRoute?>(null) }
    var showLicenseModal by rememberSaveable { mutableStateOf(false) }
    var licensingTick by remember { mutableIntStateOf(0) }
    var memoryEntries by remember { mutableStateOf(journalStore.listEntries(limit = 50)) }
    var autoSaveMemories by rememberSaveable { mutableStateOf(onboardingStore.autoSaveMemories()) }
    var orbMode by rememberSaveable {
        mutableStateOf(onboardingStore.avatarMode() == LisaOnboardingStore.AVATAR_ORB)
    }
    var showUpdatePrompt by rememberSaveable {
        mutableStateOf(updateStore.shouldShow(BuildConfig.VERSION_NAME))
    }
    var pendingUpdateVersion by rememberSaveable {
        mutableStateOf(updateStore.resolvePendingVersion(BuildConfig.VERSION_NAME))
    }
    var alwaysOnWake by rememberSaveable {
        mutableStateOf(LisaAlwaysOnWakeController.isEnabled(context))
    }
    var wakePackReport by remember(context) {
        mutableStateOf(LisaWakePackValidator.inspect(context))
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val isMarketplaceUnlocked = true // Testing phase: lock hata diya gaya

    fun onOpenMarketplaceFromDrawer(
        onOpenSheet: () -> Unit,
        onSyncCatalog: () -> Unit,
    ) {
        onSyncCatalog()
        onOpenSheet()
    }

    fun openMarketplaceUnlocked() {
        secondaryRoute = null
        onOpenMarketplaceFromDrawer(
            onOpenSheet = { activeSheet = LisaHomeSheet.Skills },
            onSyncCatalog = {
                viewModel.syncHubsUnlocked { result ->
                    Toast.makeText(context, result.statusMessage, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    LaunchedEffect(Unit) {
        viewModel.syncHubsUnlocked()
    }

    fun openHomeStage() {
        currentDrawerAction = LisaDrawerAction.HOME
        activeBottomTab = LisaBottomTab.HOME
        secondaryRoute = null
        activeSheet = null
        scope.launch { drawerState.close() }
    }

    // Document / file attach picker for chat.
    val attachLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            viewModel.appendAssistantBubble(
                "File mil gayi: $name. Ab bolo iske baare me kya karna hai.",
            )
            activeBottomTab = LisaBottomTab.CHAT
        }
    }

    val quickActions = remember {
        listOf(
            LisaQuickActionItem("songs", "Gaane", "♫", "Mere mood ke hisab se gaane suggest karo"),
            LisaQuickActionItem("padhai", "Padhai", "📖", "Aaj ka study plan short me banao"),
            LisaQuickActionItem("journal", "Journal", "✎", "Aaj ka journal note likhne me madad karo"),
            LisaQuickActionItem("reminder", "Reminder", "⏰", "10 min baad reminder"),
        )
    }

    val isPro = remember(licensingTick) { licenseStore.isPro() }
    val bannerLabel = remember(licensingTick) { licenseStore.bannerLabel() }
    val dateDay = remember { SimpleDateFormat("d", Locale.getDefault()).format(Date()) }
    val dateSub = remember { SimpleDateFormat("EEE, MMM", Locale.getDefault()).format(Date()) }
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 0..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    var batteryLabel by remember { mutableStateOf(readBatteryLabel(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryLabel = readBatteryLabel(context)
                memoryEntries = journalStore.listEntries(limit = 50)
                alwaysOnWake = LisaAlwaysOnWakeController.isEnabled(context)
                wakePackReport = LisaWakePackValidator.inspect(context)
                notificationAccessGranted =
                    LisaPermissionWizard.isNotificationAccessGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isListening, isSpeaking) {
        onVoiceStateChanged(isListening, isSpeaking)
    }
    // Auto-save useful conversation summaries when "Baat ke baad khud yaad rakhe" is ON.
    var lastAutoSavedCount by rememberSaveable { mutableIntStateOf(messages.size) }
    LaunchedEffect(messages.size, autoSaveMemories) {
        if (messages.size > lastAutoSavedCount) {
            lastAutoSavedCount = messages.size
            val last = messages.lastOrNull()
            if (autoSaveMemories && last != null && last.role != LisaMessageRole.User) {
                val snippet = last.text.trim().take(140)
                if (snippet.isNotBlank()) {
                    val already = journalStore.listEntries(limit = 10).any { it.text == snippet }
                    if (!already) {
                        journalStore.saveEntry("Yaadein", snippet)
                        memoryEntries = journalStore.listEntries(limit = 50)
                    }
                }
            }
        }
    }

    val avatarMood = LisaAvatarMoodBridge.resolve(
        isListening = isListening,
        isSpeaking = isSpeaking,
        isLoading = uiState == LisaUiState.Thinking,
        hasPendingConfirmation = pendingConfirmation != null,
    )
    val voiceStateLabel = when (avatarMood) {
        LisaAvatarMood.IDLE -> if (isListening) "Sun rahi hoon..." else "Connected"
        else -> LisaAvatarMoodBridge.statusLabel(avatarMood)
    }
    val lastAssistantText = messages.lastOrNull { it.role != LisaMessageRole.User }?.text.orEmpty()
    val lastUserText = messages.lastOrNull { it.role == LisaMessageRole.User }?.text.orEmpty()
    val holdAvatarAction = motionState.danceEnabled ||
        LisaMotionRouter.isOneShot(motionState.mode) ||
        motionState.mode == LisaMotionMode.SIT
    val syncedMotionState = when {
        holdAvatarAction -> motionState
        avatarMood == LisaAvatarMood.ALERT -> motionState.copy(
            mode = LisaMotionMode.NOD,
            energy = 0.85f,
        )
        avatarMood == LisaAvatarMood.THINKING -> motionState.copy(
            mode = LisaMotionMode.IDLE,
            energy = 0.45f,
        )
        avatarMood == LisaAvatarMood.LISTENING -> motionState.copy(
            mode = LisaMotionMode.LISTENING,
            energy = 0.65f,
        )
        avatarMood == LisaAvatarMood.SPEAKING -> motionState.copy(
            mode = LisaMotionMode.SPEAKING,
            energy = 0.85f,
        )
        else -> motionState.copy(
            mode = LisaMotionMode.IDLE,
            energy = 0.2f,
        )
    }
    val avatarEmotion = LisaAvatarEmotionEngine.resolve(
        userInput = lastUserText,
        assistantReply = lastAssistantText,
        isListening = isListening,
        isSpeaking = isSpeaking,
        isThinking = uiState == LisaUiState.Thinking,
        hasPendingConfirmation = pendingConfirmation != null,
        activeMotion = syncedMotionState.mode,
    )
    val moodTitle = when (avatarMood) {
        LisaAvatarMood.IDLE -> "Khush"
        LisaAvatarMood.LISTENING -> "Dhyan me"
        LisaAvatarMood.THINKING -> "Soch me"
        LisaAvatarMood.SPEAKING -> "Josh me"
        LisaAvatarMood.ALERT -> "Confirm"
    }
    val moodSub = when (avatarMood) {
        LisaAvatarMood.IDLE -> "Sab badhiya"
        LisaAvatarMood.LISTENING -> "Sun rahi hoon"
        LisaAvatarMood.THINKING -> "Ek pal..."
        LisaAvatarMood.SPEAKING -> "Baat karte hue"
        LisaAvatarMood.ALERT -> "Jawab chahiye"
    }

    val partialTranscript = (voiceEvent as? LisaVoiceEvent.PartialTranscript)?.text
    val voiceError = (voiceEvent as? LisaVoiceEvent.Error)?.message
    val errorText = listOfNotNull(
        (uiState as? LisaUiState.Error)?.message,
        voiceError,
        partialTranscript?.takeIf { it.isNotBlank() }?.let { "Heard: $it" },
    ).joinToString(" • ").ifBlank { null }
    val bubbles = messages.map { msg ->
        LisaChatBubble(
            sender = if (msg.role == LisaMessageRole.User) "You" else "Lisa",
            text = msg.text,
        )
    }
    val lastBubble = bubbles.lastOrNull()?.let { it.sender to it.text }

    fun toastOutcome(outcome: LisaDrawerOutcome) {
        val message = when (outcome) {
            is LisaDrawerOutcome.Handled -> outcome.message
            is LisaDrawerOutcome.Failed -> outcome.message
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun handleDrawerAction(action: LisaDrawerAction) {
        currentDrawerAction = action
        scope.launch { drawerState.close() }
        when (action) {
            LisaDrawerAction.HOME, LisaDrawerAction.LISA_HOME -> openHomeStage()
            LisaDrawerAction.PERSONA -> {
                secondaryRoute = null
                activeSheet = LisaHomeSheet.Journal
            }
            LisaDrawerAction.MARKETPLACE -> {
                if (isMarketplaceUnlocked) {
                    openMarketplaceUnlocked()
                } else {
                    secondaryRoute = LisaSecondaryRoute.LICENSE
                }
            }
            LisaDrawerAction.MARKETING -> secondaryRoute = LisaSecondaryRoute.MARKETING
            LisaDrawerAction.ACCESSIBILITY -> secondaryRoute = LisaSecondaryRoute.ACCESSIBILITY
            LisaDrawerAction.SETTINGS -> secondaryRoute = LisaSecondaryRoute.SETTINGS
            LisaDrawerAction.LISA_RULES -> secondaryRoute = LisaSecondaryRoute.RULES
            LisaDrawerAction.PRIVACY_POLICY -> secondaryRoute = LisaSecondaryRoute.PRIVACY
            LisaDrawerAction.ABOUT -> secondaryRoute = LisaSecondaryRoute.ABOUT
            LisaDrawerAction.UPGRADE -> secondaryRoute = LisaSecondaryRoute.LICENSE
            LisaDrawerAction.NOTIFICATIONS -> secondaryRoute = LisaSecondaryRoute.NOTIFICATIONS
            LisaDrawerAction.BROWSER -> {
                secondaryRoute = null
                toastOutcome(
                    LisaDrawerActionRouter.openUrl(
                        context = context,
                        url = "https://www.google.com",
                        successMessage = "Browser khol diya.",
                    ),
                )
            }
            LisaDrawerAction.MARKETS,
            LisaDrawerAction.DOCUMENTS,
            LisaDrawerAction.MERI_PHOTOS,
            LisaDrawerAction.STUDY_MODE,
            LisaDrawerAction.WEBSITE_CODING,
            LisaDrawerAction.TERMINAL,
            LisaDrawerAction.GAMES,
            LisaDrawerAction.PC_PHONE -> {
                secondaryRoute = null
                Toast.makeText(
                    context,
                    "Ye feature Lisa me abhi available nahi hai.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            LisaSideDrawerContent(
                selected = currentDrawerAction,
                onSelect = { action -> handleDrawerAction(action) },
            )
        },
    ) {
        val density = LocalDensity.current
        val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LisaPalette.BgBottom)
                    .imePadding()
                    .navigationBarsPadding(),
                containerColor = Color.Transparent,
                bottomBar = {
                    if (secondaryRoute == null && !isKeyboardVisible) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(LisaPalette.BgBottom.copy(alpha = 0.94f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            pendingConfirmation?.let { confirm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White.copy(alpha = 0.94f))
                                        .border(1.dp, Color(0xFFE3ECFB), RoundedCornerShape(18.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = confirm.prompt,
                                        color = LisaPalette.Ink,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { onCancelShortcut() }) {
                                        Text("Cancel", color = LisaPalette.InkSoft)
                                    }
                                    TextButton(onClick = { onConfirmShortcut(confirm) }) {
                                        Text(
                                            "Yes",
                                            color = LisaPalette.BlueDeep,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }

                            LisaWakePadBar(
                                alwaysOnEnabled = alwaysOnWake,
                                modelReady = wakePackReport.ready,
                                onToggleAlwaysOn = { enabled ->
                                    if (enabled) {
                                        val hasMic = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasMic) {
                                            Toast.makeText(
                                                context,
                                                "Wake Pad ke liye microphone permission chahiye.",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            return@LisaWakePadBar
                                        }
                                    }
                                    alwaysOnWake = enabled
                                    LisaAlwaysOnWakeController.setEnabled(context, enabled)
                                },
                                onTriggerWakeNow = onTriggerWakeNow,
                            )

                            LisaVoiceTransportBadge(
                                transportMode = transportMode,
                                livePreferred = livePreferred,
                                onToggle = onToggleLiveVoice,
                            )

                            LisaVoiceStageBar(
                                isListening = isListening,
                                isSpeaking = isSpeaking,
                                activeTab = activeBottomTab,
                                onMicClick = onMicClick,
                                onInterruptClick = onInterruptClick,
                                onTabSelect = { tab ->
                                    if (tab == LisaBottomTab.HOME) {
                                        openHomeStage()
                                    } else {
                                        secondaryRoute = null
                                        activeBottomTab = tab
                                    }
                                },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    val route = secondaryRoute
                    when {
                        route != null -> when (route) {
                            LisaSecondaryRoute.ACCESSIBILITY -> LisaAccessibilityHelpScreen(
                                onBack = { secondaryRoute = null },
                                onOpenAccessibilitySettings = {
                                    LisaOnboardingPermissions.openAccessibilitySettings(context)
                                },
                                onOpenAppDetails = {
                                    LisaOnboardingPermissions.openAppDetails(context)
                                },
                                onOpenBatterySettings = {
                                    openBatterySettings(context)
                                },
                            )
                            LisaSecondaryRoute.LICENSE -> LisaProUnlockScreen(
                                store = licenseStore,
                                onBack = { secondaryRoute = null },
                                onActivated = {
                                    licensingTick++
                                    Toast.makeText(
                                        context,
                                        "Lisa Pro active! Saare tools khul gaye.",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                            LisaSecondaryRoute.MARKETING -> LisaLockedFeatureScreen(
                                title = "Marketing",
                                message = "Ye feature license se khulta hai. Free mode me roz kuch minute voice chat milti hai.",
                                onBack = { secondaryRoute = null },
                                onActivateLicense = { secondaryRoute = LisaSecondaryRoute.LICENSE },
                            )
                            LisaSecondaryRoute.SETTINGS -> LisaSettingsScreen(
                                onBack = { secondaryRoute = null },
                                onOpenApiKey = { activeSheet = LisaHomeSheet.ApiKey },
                                onOpenCorePermissions = {
                                    secondaryRoute = null
                                    onReplayCorePermissions()
                                },
                                onOpenSystemPermissions = {
                                    secondaryRoute = null
                                    onReplaySystemPermissions()
                                },
                                onOpenAccessibilityHelp = {
                                    secondaryRoute = LisaSecondaryRoute.ACCESSIBILITY
                                },
                            )
                            LisaSecondaryRoute.PRIVACY -> LisaInfoScreen(
                                title = "Privacy Policy",
                                paragraphs = listOf(
                                    "Lisa AI aapki baatein, journal aur yaadein sirf aapke phone me store karta hai. Ye data kisi third party ko becha nahi jaata.",
                                    "API key encrypted storage (Android Keystore, AES-256-GCM) me rehti hai aur sirf aapke liye Lisa chalane me use hoti hai.",
                                    "Voice commands phone par process hoti hain. Cloud jawab ke liye text aapki API key ke saath Gemini tak jaata hai.",
                                    "Aap kabhi bhi Settings se API key clear kar sakte ho aur Yaadein me se saved entries hata sakte ho.",
                                ),
                                onBack = { secondaryRoute = null },
                            )
                            LisaSecondaryRoute.ABOUT -> LisaInfoScreen(
                                title = "About",
                                paragraphs = listOf(
                                    "Lisa AI — tumhari AI, tumhari awaaz. Ek voice-first companion jo Hinglish me baat karti hai, yaad rakhti hai aur phone ke kaam karti hai.",
                                    "Version v${BuildConfig.VERSION_NAME} • Lisa AI. Free mode me roz 10 minute voice chat, ya ek baar ka license le kar unlimited baat.",
                                    "Aapki privacy hamari priority hai — data aur license key aapke phone me hi rehti hai.",
                                ),
                                onBack = { secondaryRoute = null },
                                footerAction = "Lisa Pro unlock karo" to {
                                    secondaryRoute = LisaSecondaryRoute.LICENSE
                                },
                            )
                            LisaSecondaryRoute.RULES -> LisaInfoScreen(
                                title = "Lisa ke rules",
                                paragraphs = listOf(
                                    "1. Lisa sirf wahi karegi jo aap kahenge — koi bhi action lene se pehle zaroori jagah par confirm poochhegi.",
                                    "2. Payment apps khulte hi accessibility khud band ho jaati hai, taaki aapka paisa aur app safe rahein.",
                                    "3. Aapki baatein, yaadein aur journal aapke phone me rehti hain. Auto-save aap kabhi bhi band kar sakte ho.",
                                    "4. Lisa kabhi bhi root command ya ADB command khud nahi chalati — advanced fixes aapke haath me hain.",
                                    "5. Awaaz aur data ka misuse mat karo. Lisa aapki madad ke liye hai, dusron ki privacy ke liye nahi.",
                                ),
                                onBack = { secondaryRoute = null },
                            )
                            LisaSecondaryRoute.NOTIFICATIONS -> LisaInfoScreen(
                                title = "Notifications",
                                paragraphs = listOf(
                                    "Lisa ki apni notification use background me zinda rakhti hai. Isse ON rakho taaki wo sun sake aur jawab de sake.",
                                    "Wake word aur foreground mic ke liye notification zaroori hai. Active apps me Lisa ko Stop mat karo.",
                                    "Baaki notifications aap Settings se kabhi bhi band kar sakte ho.",
                                ),
                                onBack = { secondaryRoute = null },
                                footerAction = "Notification access kholo" to {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                            )
                        }
                        activeBottomTab == LisaBottomTab.SCAN -> LisaScannerScreen(
                            onBack = { activeBottomTab = LisaBottomTab.HOME },
                            onShutter = {
                                Toast.makeText(
                                    context,
                                    "Lisa Vision: session ready — mic dabao aur bolo kya dekhna hai.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                        activeBottomTab == LisaBottomTab.YOUTUBE -> LisaInfoScreen(
                            title = "YouTube",
                            paragraphs = listOf(
                                "YouTube kholo aur jo chahiye search karo — Lisa yahan se seedha app ya browser khol sakti hai.",
                                "Mic dabao aur bolo: \"YouTube par lofi songs chalao\".",
                            ),
                            onBack = { activeBottomTab = LisaBottomTab.HOME },
                            footerAction = "YouTube kholo" to {
                                toastOutcome(
                                    LisaDrawerActionRouter.openUrl(
                                        context = context,
                                        url = "https://www.youtube.com",
                                        successMessage = "YouTube khol diya.",
                                    ),
                                )
                            },
                        )
                        activeBottomTab == LisaBottomTab.CHAT -> LisaChatTabContent(
                            messages = bubbles,
                            errorText = errorText,
                            draftText = messageDraft,
                            isThinking = uiState == LisaUiState.Thinking,
                            onDraftChange = { messageDraft = it },
                            onSendText = { text ->
                                if (uiState != LisaUiState.Thinking) {
                                    onSendMessage(text)
                                }
                            },
                            onAttachClick = { runCatching { attachLauncher.launch("*/*") } },
                        )
                        else -> LisaHomeStage(
                            greeting = greeting,
                            greetingName = "dost",
                            voiceStateLabel = voiceStateLabel,
                            voiceActive = avatarMood != LisaAvatarMood.IDLE,
                            motionState = syncedMotionState,
                            orbMode = orbMode,
                            onToggleOrbMode = {
                                orbMode = !orbMode
                                onboardingStore.setAvatarMode(
                                    if (orbMode) LisaOnboardingStore.AVATAR_ORB
                                    else LisaOnboardingStore.AVATAR_CHARACTER,
                                )
                            },
                            onAvatarTap = onMicClick,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            onBellClick = {
                                showUpdatePrompt = pendingUpdateVersion != null &&
                                    LisaUpdateModel.shouldShow(
                                        currentVersion = BuildConfig.VERSION_NAME,
                                        latestVersion = pendingUpdateVersion,
                                        dismissedVersion = null,
                                    )
                                if (!showUpdatePrompt) {
                                    Toast.makeText(
                                        context,
                                        "Koi nayi notification nahi hai.",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            bannerLabel = bannerLabel,
                            isPro = isPro,
                            onActivateLicense = { showLicenseModal = true },
                            energyLabel = if (isPro) "Pro" else "1 Energy",
                            quickActions = quickActions,
                            onQuickAction = { item -> onSendMessage(item.commandText) },
                            danceEnabled = motionState.danceEnabled,
                            onToggleDance = onToggleDance,
                            weatherTemp = "23°",
                            weatherSub = "Clear",
                            humidity = "57%",
                            dateDay = dateDay,
                            dateSub = dateSub,
                            moodTitle = moodTitle,
                            moodSub = moodSub,
                            onWeatherClick = {
                                onSendMessage("Aaj ke mausam ke hisab se kya dhyan rakhna chahiye?")
                            },
                            onDateClick = {
                                onSendMessage("Aaj ka din plan karne me madad karo")
                            },
                            onMoodClick = {
                                onSendMessage("Mera mood khush hai — kuch acha batao")
                            },
                            draftText = messageDraft,
                            isThinking = uiState == LisaUiState.Thinking,
                            onDraftChange = { messageDraft = it },
                            onSendText = { text ->
                                if (uiState != LisaUiState.Thinking) {
                                    onSendMessage(text)
                                }
                            },
                            onAttachClick = { runCatching { attachLauncher.launch("*/*") } },
                            lastMessage = lastBubble,
                            lipSyncSource = lipSyncSource,
                            emotion = avatarEmotion,
                            socialCompanion = {
                                LisaSocialCompanionCard(
                                    draft = latestSocialDraft,
                                    notificationAccessGranted = notificationAccessGranted,
                                    onOpenNotificationAccess = {
                                        LisaPermissionWizard.openNotificationAccessSettings(
                                            context,
                                        )
                                    },
                                    onRequestSend = { draft -> onRequestSocialReply(draft) },
                                    onOpenApp = { draft -> onOpenSocialFallback(draft) },
                                    onDismissDraft = { draftId ->
                                        LisaSocialNotificationBus.dismiss(draftId)
                                    },
                                )
                            },
                        )
                    }
                }
            }

            // License / Pro modal
            if (showLicenseModal) {
                LisaLicenseModal(
                    store = licenseStore,
                    onActivated = {
                        licensingTick++
                        showLicenseModal = false
                    },
                    onDismiss = { showLicenseModal = false },
                )
            }

            // In-app update prompt
            val updateVersion = pendingUpdateVersion
            if (showUpdatePrompt && updateVersion != null) {
                val updateInfo = remember(updateVersion) {
                    LisaUpdateInfo(
                        currentVersion = BuildConfig.VERSION_NAME,
                        latestVersion = updateVersion,
                    )
                }
                LisaUpdatePromptDialog(
                    info = updateInfo,
                    onDismiss = {
                        updateStore.dismiss(updateVersion)
                        showUpdatePrompt = false
                    },
                    onInstall = {
                        val launched = LisaUpdateInstaller.launchInstall(
                            context = context,
                            downloadUrl = updateInfo.downloadUrl,
                        )
                        if (launched) {
                            updateStore.dismiss(updateVersion)
                            showUpdatePrompt = false
                        } else {
                            Toast.makeText(
                                context,
                                "Install open nahi ho saka. Baad me dobara try karo.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
        }
    }

    // Bottom sheets: API key, Journal / Persona, Skills & Market
    val currentSheet = activeSheet
    if (currentSheet != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeSheet = null },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (currentSheet) {
                    LisaHomeSheet.ApiKey -> {
                        Text(
                            text = "API Key",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        ApiKeySettings(
                            apiKey = apiKeyDraft,
                            hasSavedKey = savedApiKey.isNotBlank(),
                            onApiKeyChange = { apiKeyDraft = it },
                            onSave = {
                                val normalized = apiKeyDraft.trim()
                                apiKeyDraft = normalized
                                viewModel.saveApiKey(normalized)
                            },
                            onClear = {
                                apiKeyDraft = ""
                                viewModel.clearApiKey()
                            },
                        )
                    }

                    LisaHomeSheet.Journal -> {
                        val filteredEntries = remember(memoryEntries, journalQuery) {
                            LisaJournalSearch.filterEntries(memoryEntries, journalQuery)
                        }
                        Text(
                            text = "Persona • Journal & Voice",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        OutlinedTextField(
                            value = journalQuery,
                            onValueChange = { journalQuery = it },
                            label = { Text("Search Journal / Yaadein") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LisaJournalAndVoiceRow(
                            store = journalStore,
                            activePreset = activePreset,
                            presets = LisaPersonaVoicePresets.allPresets(),
                            activeLanguage = activeLanguage,
                            onSelectLanguage = onSelectLanguage,
                            draftText = messageDraft,
                            query = journalQuery,
                            entries = filteredEntries,
                            onSelectPreset = onSelectVoicePreset,
                            onPreviewPreset = onPreviewVoicePreset,
                            onSavedNotice = {
                                journalNotice = it
                                memoryEntries = journalStore.listEntries(limit = 50)
                            },
                            onEntriesChanged = {
                                memoryEntries = journalStore.listEntries(limit = 50)
                            },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    LisaJournalBackupRunner.exportToDownloadsOrFiles(
                                        context = context,
                                        store = journalStore,
                                        entries = memoryEntries,
                                    ).onSuccess { file ->
                                        journalNotice = "Backup export ho gaya: ${file.name}"
                                    }.onFailure { err ->
                                        journalNotice = "Backup export fail hua: ${err.message ?: "unknown error"}"
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Export Backup", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    val backupFile =
                                        LisaJournalSearch.listBackupFiles(context).firstOrNull()
                                    if (backupFile == null) {
                                        journalNotice =
                                            "Koi backup file nahi mili. Pehle Export Backup karo."
                                    } else {
                                        LisaJournalSearch.restoreFromFile(journalStore, backupFile)
                                            .onSuccess { count ->
                                                memoryEntries =
                                                    journalStore.listEntries(limit = 50)
                                                journalNotice = "$count entries restore ho gayi"
                                            }
                                            .onFailure { err ->
                                                journalNotice =
                                                    "Restore fail hua: ${err.message ?: "invalid backup"}"
                                            }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Restore Backup", maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                activeSheet = LisaHomeSheet.ApiKey
                            },
                        ) {
                            Text("API key settings")
                        }
                        if (!journalNotice.isNullOrBlank()) {
                            Text(
                                text = journalNotice.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    LisaHomeSheet.Skills -> {
                        Text(
                            text = "Skills & Market",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        SkillsAndMarketSection(
                            skills = skillsManifest.skills,
                            activeSkillIds = activeSkillIds,
                            plugins = marketPlugins,
                            installedPluginIds = installedPluginIds,
                            isSyncing = isSyncingHubs,
                            syncMessage = hubSyncMessage,
                            proDispatcher = viewModel.proSkills,
                            onRefresh = {
                                viewModel.syncHubsUnlocked { result ->
                                    Toast.makeText(
                                        context,
                                        result.statusMessage,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onToggleSkill = { skillId -> viewModel.toggleSkill(skillId) },
                            onTogglePlugin = { pluginId -> viewModel.togglePlugin(pluginId) },
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Settings screen (wake guard + quick links)
// ---------------------------------------------------------------------------

@Composable
private fun LisaSettingsScreen(
    onBack: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenCorePermissions: () -> Unit,
    onOpenSystemPermissions: () -> Unit,
    onOpenAccessibilityHelp: () -> Unit,
) {
    LisaLightBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = "Settings", onBack = onBack, showBell = true)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LisaWakeGuardCard()
                SettingsLinkRow(
                    title = "API key settings",
                    subtitle = "Gemini key encrypted storage me hai",
                    onClick = onOpenApiKey,
                )
                SettingsLinkRow(
                    title = "Permissions — core",
                    subtitle = "Microphone, notifications, camera aur baaki",
                    onClick = onOpenCorePermissions,
                )
                SettingsLinkRow(
                    title = "Permissions — system",
                    subtitle = "Battery, overlay, notification access, accessibility",
                    onClick = onOpenSystemPermissions,
                )
                SettingsLinkRow(
                    title = "Accessibility help",
                    subtitle = "ON karo, shortcut aur baar baar band hone ka fix",
                    onClick = onOpenAccessibilityHelp,
                )
                Text(
                    text = "Lisa v${BuildConfig.VERSION_NAME} • Lisa AI",
                    color = LisaPalette.InkFaint,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsLinkRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White.copy(alpha = 0.9f),
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = LisaPalette.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    color = LisaPalette.InkSoft,
                    fontSize = 11.5.sp,
                )
            }
            Text(text = "›", color = LisaPalette.BlueDeep, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun openBatterySettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// API key settings sheet
// ---------------------------------------------------------------------------

@Composable
private fun ApiKeySettings(
    apiKey: String,
    hasSavedKey: Boolean,
    onApiKeyChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Gemini API key",
            style = MaterialTheme.typography.titleSmall,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Paste API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Button(onClick = onSave) {
                Text("Save")
            }
            if (hasSavedKey) {
                OutlinedButton(onClick = onClear) {
                    Text("Clear")
                }
            }
        }
        Text(
            text = if (hasSavedKey) {
                "API key encrypted storage me saved hai — sirf is device par."
            } else {
                "Key free hai. Ye encrypted rehti hai aur sirf tumhare liye Lisa chalane me use hoti hai."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LisaJournalAndVoiceRow(
    store: com.lisa.ai.memory.LisaJournalStore,
    activePreset: com.lisa.ai.voice.LisaVoicePreset,
    presets: List<com.lisa.ai.voice.LisaVoicePreset>,
    activeLanguage: LisaVoiceLanguage,
    onSelectLanguage: (LisaVoiceLanguage) -> Unit,
    draftText: String,
    query: String,
    entries: List<com.lisa.ai.memory.LisaMemoryEntry>,
    onSelectPreset: (String) -> Unit,
    onPreviewPreset: (com.lisa.ai.voice.LisaVoicePreset) -> Unit,
    onSavedNotice: (String) -> Unit,
    onEntriesChanged: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Voice language",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LisaVoiceLanguage.entries.forEach { language ->
                FilterChip(
                    selected = language == activeLanguage,
                    onClick = { onSelectLanguage(language) },
                    label = { Text(language.label) },
                )
            }
        }
        Text(
            text = "Personality (${presets.size}) • ${activePreset.label} · ${activePreset.tone}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { preset ->
                FilterChip(
                    selected = preset.id == activePreset.id,
                    onClick = { onSelectPreset(preset.id) },
                    label = { Text(preset.label) },
                )
            }
            TextButton(onClick = { onPreviewPreset(activePreset) }) {
                Text("Preview")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val notice = saveJournalDeduped(
                        store = store,
                        category = "Journal",
                        draftText = draftText,
                        fallbackText = "Aaj ka quick check-in",
                    )
                    onSavedNotice(notice)
                },
            ) { Text("Save Journal") }

            OutlinedButton(
                onClick = {
                    val notice = saveJournalDeduped(
                        store = store,
                        category = "Yaadein",
                        draftText = draftText,
                        fallbackText = "Khaas yaad",
                    )
                    onSavedNotice(notice)
                },
            ) { Text("Save Yaad") }
        }
        if (entries.isEmpty()) {
            Text(
                text = if (query.isBlank()) {
                    "Abhi koi journal entry nahi."
                } else {
                    "Is search se koi entry match nahi hui."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            entries.forEach { item ->
                LisaJournalEntryRow(
                    entryId = item.id,
                    title = item.category,
                    body = item.text,
                    onDelete = { id ->
                        store.deleteEntry(id)
                        onEntriesChanged()
                    },
                )
            }
        }
    }
}

@Composable
private fun LisaJournalEntryRow(
    entryId: String,
    title: String,
    body: String,
    onDelete: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.labelLarge)
                Text(text = body, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { onDelete(entryId) }) {
                Text("Delete")
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Wake guard card (kept from previous top bar; renamed to Lisa branding)
// ---------------------------------------------------------------------------

@Composable
fun LisaWakeGuardCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var wakePackReport by remember(context) {
        mutableStateOf(LisaWakePackValidator.inspect(context))
    }
    var wakeSettings by remember(context) {
        mutableStateOf(LisaWakeSettingsStore.load(context))
    }
    var wakeGuardEnabled by rememberSaveable {
        mutableStateOf(LisaAlwaysOnWakeController.isEnabled(context))
    }
    var guardNotice by rememberSaveable {
        mutableStateOf(
            if (LisaAlwaysOnWakeController.isEnabled(context)) {
                "Wake Guard ON (foreground mic active)."
            } else {
                "Tap mic anytime if background wake is off."
            },
        )
    }

    val requestOverlayPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(context)
        ) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        Unit
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        LisaAlwaysOnWakeController.setEnabled(context, true)
        wakeGuardEnabled = true
        requestOverlayPermission()
        guardNotice = "Wake Guard ON (tap mic anytime as fallback)."
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                LisaAlwaysOnWakeController.setEnabled(context, true)
                wakeGuardEnabled = true
                requestOverlayPermission()
                guardNotice = "Wake Guard ON (foreground mic active)."
            }
        } else {
            wakeGuardEnabled = false
            LisaAlwaysOnWakeController.setEnabled(context, false)
            guardNotice = "Mic permission denied — using tap-to-talk fallback."
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                wakePackReport = LisaWakePackValidator.inspect(context)
                wakeSettings = LisaWakeSettingsStore.load(context)
                val synced = LisaAlwaysOnWakeController.isEnabled(context)
                wakeGuardEnabled = synced
                guardNotice = if (synced) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                        !Settings.canDrawOverlays(context)
                    ) {
                        "Wake Guard ON — allow overlay for edge glow."
                    } else {
                        "Wake Guard ON (foreground mic active)."
                    }
                } else {
                    "Wake Guard OFF."
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White.copy(alpha = 0.9f),
        shadowElevation = 4.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Wake Guard",
                        color = LisaPalette.Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = guardNotice,
                        color = LisaPalette.InkSoft,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
                Switch(
                    checked = wakeGuardEnabled,
                    onCheckedChange = { wantEnable ->
                        if (!wantEnable) {
                            wakeGuardEnabled = false
                            LisaAlwaysOnWakeController.setEnabled(context, false)
                            guardNotice = "Wake Guard OFF — tap-to-talk ready."
                            return@Switch
                        }
                        val hasMic = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasMic) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            return@Switch
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            LisaAlwaysOnWakeController.setEnabled(context, true)
                            wakeGuardEnabled = true
                            requestOverlayPermission()
                            guardNotice = "Wake Guard ON (foreground mic active)."
                        }
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (wakePackReport.ready) {
                        val lastStatus = LisaWakeForegroundService.lastVoskStatus()
                        when {
                            LisaVoskWakeSetup.isModelReady(context) ->
                                "Hey Lisa Ready (Vosk offline • ${wakePackReport.detectedFiles.size} files)"
                            lastStatus.isNotBlank() && !lastStatus.contains("ready", ignoreCase = true) ->
                                "Wake model issue: $lastStatus"
                            else ->
                                "Hey Lisa Ready (Vosk first-start extract • ${wakePackReport.detectedFiles.size} asset)"
                        }
                    } else {
                        "Wake Pack Pending (${wakePackReport.source})"
                    },
                    color = LisaPalette.InkFaint,
                    fontSize = 10.5.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Test Glow",
                    color = LisaPalette.BlueDeep,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                                !Settings.canDrawOverlays(context)
                            ) {
                                requestOverlayPermission()
                            } else {
                                LisaWakeForegroundService.triggerWakeGlow(context)
                                guardNotice = "Wake pulse test bheja gaya."
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Text(
                text = "Wake sensitivity (Vosk: \"Hey Lisa\" / \"Lisa\")",
                color = LisaPalette.InkSoft,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LisaWakeSensitivity.entries.forEach { level ->
                    FilterChip(
                        selected = wakeSettings.sensitivity == level,
                        onClick = {
                            LisaWakeSettingsStore.setSensitivity(context, level)
                            wakeSettings = wakeSettings.copy(sensitivity = level)
                            guardNotice = "Wake sensitivity: ${level.label}."
                        },
                        label = { Text(level.label, fontSize = 11.sp) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Wake cooldown (3.5s)",
                        color = LisaPalette.Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "On rakhne par ek wake ke turant baad dobara trigger nahi hoga.",
                        color = LisaPalette.InkSoft,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                    )
                }
                Switch(
                    checked = wakeSettings.cooldownEnabled,
                    onCheckedChange = { enabled ->
                        LisaWakeSettingsStore.setCooldownEnabled(context, enabled)
                        wakeSettings = wakeSettings.copy(cooldownEnabled = enabled)
                        guardNotice = if (enabled) {
                            "Wake cooldown ON (3.5s)."
                        } else {
                            "Wake cooldown OFF."
                        }
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Skills & Market section (sheet)
// ---------------------------------------------------------------------------

@Composable
private fun SkillsAndMarketSection(
    skills: List<LisaSkillItem>,
    activeSkillIds: List<String>,
    plugins: List<LisaMarketPlugin>,
    installedPluginIds: Set<String>,
    isSyncing: Boolean,
    syncMessage: String?,
    proDispatcher: LisaProSkillsDispatcher,
    onRefresh: () -> Unit,
    onToggleSkill: (String) -> Unit,
    onTogglePlugin: (String) -> Unit,
) {
    val proSkills by proDispatcher.skills.collectAsStateWithLifecycle()
    val proEnabledIds by proDispatcher.enabledIds.collectAsStateWithLifecycle()
    val proUsage by proDispatcher.usage.collectAsStateWithLifecycle()
    var proQuery by rememberSaveable { mutableStateOf("") }
    var proCategoryName by rememberSaveable {
        mutableStateOf<String?>(proDispatcher.lastCategoryFilter()?.name)
    }
    val proCategory = proCategoryName?.let { LisaProSkillCategory.fromName(it) }
    val filteredProSkills = proDispatcher.search(proQuery, proCategory)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Lisa Pro Skills ${filteredProSkills.size}/${proSkills.size} • Enabled ${proEnabledIds.size}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "READY = handler/intent live • PENDING = handler pending • STUB = planned only",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = proQuery,
            onValueChange = { proQuery = it },
            label = { Text("Search 150 skills (Hindi/Hinglish aliases)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = proCategory == null,
                onClick = { proCategoryName = null },
                label = { Text("All") },
            )
            LisaProSkillCategory.entries.forEach { category ->
                FilterChip(
                    selected = proCategory == category,
                    onClick = {
                        proCategoryName = if (proCategoryName == category.name) null else category.name
                        proDispatcher.saveCategoryFilter(
                            if (proCategoryName == category.name) category else null,
                        )
                    },
                    label = { Text(category.label) },
                )
            }
        }
        if (filteredProSkills.isEmpty()) {
            Text(
                text = "Koi skill match nahi hui.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            filteredProSkills.forEach { skill ->
                val health = proDispatcher.healthOf(skill.id)
                val usage = proUsage[skill.id]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${skill.title}  [${health.label}]",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val usageText = if (usage != null && usage.useCount > 0) {
                            " • used ${usage.useCount}x"
                        } else {
                            ""
                        }
                        Text(
                            text = "${skill.id} • ${skill.category.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${skill.mode} • ${skill.risk}" +
                                (if (skill.permissions.isNotEmpty()) " • ${skill.permissions.size} perm" else "") +
                                usageText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = skill.id in proEnabledIds,
                        enabled = skill.risk != LisaProRisk.BLOCKED,
                        onCheckedChange = { enabled ->
                            proDispatcher.setEnabled(skill.id, enabled)
                        },
                    )
                }
            }
        }
        Text(
            text = "Hub skills",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Skills ${skills.size} • Plugins ${plugins.size}",
                style = MaterialTheme.typography.labelLarge,
            )
            OutlinedButton(
                onClick = onRefresh,
                enabled = !isSyncing,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(if (isSyncing) "Syncing..." else "Refresh")
            }
        }
        if (!syncMessage.isNullOrBlank()) {
            Text(
                text = syncMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = "Marketplace unlocked (testing) • Active skills: ${activeSkillIds.size}/${skills.size}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (skills.isEmpty()) {
            Text(
                text = "No skills available",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            skills.forEach { skill ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${skill.name} v${skill.version}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = skill.id,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val summary = skill.summary.ifBlank { skill.promptHint }
                        if (summary.isNotBlank()) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                softWrap = true,
                            )
                        }
                    }
                    Switch(
                        checked = activeSkillIds.contains(skill.id),
                        onCheckedChange = { onToggleSkill(skill.id) },
                    )
                }
            }
        }
        Text(
            text = "Plugins",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (plugins.isEmpty()) {
            Text(
                text = "No market plugins available",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            plugins.forEach { plugin ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${plugin.name} v${plugin.version}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = plugin.id,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val summary = plugin.summary.ifBlank { plugin.category }
                        Text(
                            text = if (plugin.verified) summary else "$summary (unverified)",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = true,
                        )
                    }
                    Switch(
                        checked = installedPluginIds.contains(plugin.id),
                        onCheckedChange = { onTogglePlugin(plugin.id) },
                    )
                }
            }
        }
    }
}

fun saveJournalDeduped(
    store: com.lisa.ai.memory.LisaJournalStore,
    category: String,
    draftText: String,
    fallbackText: String,
): String {
    val textToSave = draftText.trim().ifEmpty { fallbackText }
    val latest = store.listEntries(limit = 1).firstOrNull()
    if (latest != null && latest.category == category && latest.text == textToSave) {
        return "$category already saved"
    }
    store.saveEntry(category, textToSave)
    return "$category saved"
}

private fun readBatteryLabel(context: Context): String {
    val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val pct = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    return if (pct in 0..100) "Battery $pct%" else "Battery --"
}

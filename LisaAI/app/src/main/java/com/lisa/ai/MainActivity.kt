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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lisa.ai.automation.LisaAccessibilityService
import com.lisa.ai.automation.LisaCommandResult
import com.lisa.ai.core.LisaMessageRole
import com.lisa.ai.core.LisaUiState
import com.lisa.ai.core.LisaViewModel
import com.lisa.ai.market.LisaMarketPlugin
import com.lisa.ai.memory.LisaJournalBackupRunner
import com.lisa.ai.memory.LisaJournalStore
import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionRouter
import com.lisa.ai.motion.LisaMotionState
import com.lisa.ai.offline.LisaCallController
import com.lisa.ai.skills.LisaSkillExecutor
import com.lisa.ai.ui.LisaAvatarMood
import com.lisa.ai.ui.LisaAvatarMoodBridge
import com.lisa.ai.ui.LisaBottomTab
import com.lisa.ai.ui.LisaDrawerAction
import com.lisa.ai.ui.LisaDrawerActionRouter
import com.lisa.ai.ui.LisaDrawerOutcome
import com.lisa.ai.ui.LisaMotionAvatar
import com.lisa.ai.ui.LisaOnboardingPermissions
import com.lisa.ai.ui.LisaPermissionWizardCard
import com.lisa.ai.ui.LisaQuickActionItem
import com.lisa.ai.ui.LisaQuickStatusStrip
import com.lisa.ai.ui.LisaSideDrawerContent
import com.lisa.ai.ui.LisaTextFormatter
import com.lisa.ai.ui.LisaVoiceStageBar
import com.lisa.ai.voice.LisaPersonaVoicePresets
import com.lisa.ai.voice.LisaVoiceController
import com.lisa.ai.voice.LisaVoiceEvent
import com.lisa.ai.voice.LisaVoicePreset
import com.lisa.ai.voice.LisaWakeForegroundService
import com.lisa.ai.voice.LisaWakeModelLoader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val quickChips = listOf(
    "Gaane" to "Mere mood ke hisab se gaane suggest karo",
    "Padhai" to "Aaj ka study plan short me banao",
    "Journal" to "Aaj ka journal note likhne me madad karo",
    "Mausam" to "Aaj ke mausam ke hisab se kya dhyan rakhna chahiye?",
    "Yaadein" to "Aaj ki khaas yaad save karne ka summary do"
)

private enum class LisaHomeSheet {
    ApiKey,
    Journal,
    Skills,
}

class MainActivity : ComponentActivity() {
    private val viewModel: LisaViewModel by viewModels()
    private val voiceEvent = MutableStateFlow<LisaVoiceEvent?>(null)
    private val motionState = MutableStateFlow(LisaMotionState())
    private val selectedPresetId = MutableStateFlow<String?>(null)
    private val pendingConfirmation =
        MutableStateFlow<LisaCommandResult.NeedsConfirmation?>(null)
    private lateinit var voiceController: LisaVoiceController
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
                    sendUserMessage(event.text)
                }
            }
        }
        viewModel.onBargeIn = {
            voiceEvent.value = null
            voiceController.bargeIn()
        }
        viewModel.onReply = { reply ->
            voiceController.applyPreset(resolveActiveVoicePreset())
            voiceController.speak(reply)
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
        LisaWakeForegroundService.setOnWakeCallback {
            voiceController.triggerWakeWordDetected()
        }

        setContent {
            val isListening by voiceController.isListening.collectAsStateWithLifecycle()
            val isSpeaking by voiceController.isSpeaking.collectAsStateWithLifecycle()
            val currentVoiceEvent by voiceEvent.collectAsStateWithLifecycle()
            val motion by motionState.collectAsStateWithLifecycle()
            val currentPresetId by selectedPresetId.collectAsStateWithLifecycle()
            val currentConfirmation by pendingConfirmation.collectAsStateWithLifecycle()

            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LisaChatScreen(
                        viewModel = viewModel,
                        isListening = isListening,
                        isSpeaking = isSpeaking,
                        voiceEvent = currentVoiceEvent,
                        motionState = motion,
                        selectedPresetId = currentPresetId,
                        onSelectVoicePreset = { presetId -> selectedPresetId.value = presetId },
                        onPreviewVoicePreset = { preset ->
                            voiceController.applyPreset(preset)
                            voiceController.speak(preset.promptStyleHint)
                        },
                        onMicClick = {
                            if (isListening) {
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
                        onVoiceStateChanged = { listening, speaking ->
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
                viewModel.sendMessage(clean)
            }
        }
    }

    private fun confirmShortcut(confirm: LisaCommandResult.NeedsConfirmation) {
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

    private fun cancelShortcut() {
        pendingConfirmation.value = null
        viewModel.appendAssistantBubble("Action cancel कर दिया.")
    }

    private fun speakAssistantReply(reply: String) {
        voiceEvent.value = null
        voiceController.applyPreset(resolveActiveVoicePreset())
        voiceController.speak(reply)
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

    override fun onDestroy() {
        LisaWakeForegroundService.setOnWakeCallback(null)
        viewModel.onBargeIn = null
        viewModel.onReply = null
        if (::voiceController.isInitialized) {
            voiceController.release()
        }
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LisaChatScreen(
    viewModel: LisaViewModel,
    isListening: Boolean,
    isSpeaking: Boolean,
    voiceEvent: LisaVoiceEvent?,
    motionState: LisaMotionState,
    selectedPresetId: String?,
    onSelectVoicePreset: (String) -> Unit,
    onPreviewVoicePreset: (LisaVoicePreset) -> Unit,
    onMicClick: () -> Unit,
    onInterruptClick: () -> Unit,
    onSendMessage: (String) -> Unit,
    onVoiceStateChanged: (Boolean, Boolean) -> Unit,
    onToggleDance: () -> Unit,
    pendingConfirmation: LisaCommandResult.NeedsConfirmation?,
    onConfirmShortcut: (LisaCommandResult.NeedsConfirmation) -> Unit,
    onCancelShortcut: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val savedApiKey by viewModel.apiKey.collectAsStateWithLifecycle()
    val activeSkillIds by viewModel.activeSkillIds.collectAsStateWithLifecycle()
    val marketPlugins by viewModel.marketPlugins.collectAsStateWithLifecycle()
    val installedPluginIds by viewModel.installedPluginIds.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val journalStore = remember(context) { LisaJournalStore(context.applicationContext) }
    val activePreset = LisaPersonaVoicePresets.resolveForState(
        activeSkillIds = activeSkillIds.toSet(),
        installedPluginIds = installedPluginIds,
        selectedPresetId = selectedPresetId,
    )

    val initialPermissionStatus = remember(context) {
        LisaOnboardingPermissions.check(context)
    }
    var permissionStatus by remember {
        mutableStateOf(initialPermissionStatus)
    }
    var wizardDismissed by rememberSaveable {
        mutableStateOf(initialPermissionStatus.allReady)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        permissionStatus = LisaOnboardingPermissions.check(context)
    }
    val requestMicAndNotifications = {
        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(permissions)
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionStatus = LisaOnboardingPermissions.check(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var apiKeyDraft by rememberSaveable { mutableStateOf(savedApiKey) }
    var messageDraft by rememberSaveable { mutableStateOf("") }
    var activeSheet by rememberSaveable { mutableStateOf<LisaHomeSheet?>(null) }
    var journalNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var currentDrawerAction by rememberSaveable { mutableStateOf(LisaDrawerAction.HOME) }
    var activeBottomTab by rememberSaveable { mutableStateOf(LisaBottomTab.HOME) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val quickActions = remember {
        listOf(
            LisaQuickActionItem("torch", "Torch", "टॉर्च चालू करो"),
            LisaQuickActionItem("yt", "YouTube", "YouTube खोलो"),
            LisaQuickActionItem("songs", "Gaane", "Mast Hindi gaane suggest karo"),
            LisaQuickActionItem("journal", "Journal", "Aaj ka note likho"),
        )
    }
    val dateLabel = remember {
        SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date())
    }
    var batteryLabel by remember { mutableStateOf(readBatteryLabel(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val batteryObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryLabel = readBatteryLabel(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(batteryObserver)
        onDispose { lifecycleOwner.lifecycle.removeObserver(batteryObserver) }
    }

    LaunchedEffect(isListening, isSpeaking) {
        onVoiceStateChanged(isListening, isSpeaking)
    }

    val avatarMood = LisaAvatarMoodBridge.resolve(
        isListening = isListening,
        isSpeaking = isSpeaking,
        isLoading = uiState == LisaUiState.Thinking,
        hasPendingConfirmation = pendingConfirmation != null,
    )
    val displayStatus = LisaAvatarMoodBridge.statusLabel(avatarMood)
    val syncedMotionState = when {
        motionState.danceEnabled ||
            motionState.mode == LisaMotionMode.TURN_LEFT ||
            motionState.mode == LisaMotionMode.TURN_RIGHT ||
            motionState.mode == LisaMotionMode.NOD -> motionState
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
    val partialTranscript = (voiceEvent as? LisaVoiceEvent.PartialTranscript)?.text
    val voiceError = (voiceEvent as? LisaVoiceEvent.Error)?.message
    val errorText = listOfNotNull(
        (uiState as? LisaUiState.Error)?.message,
        voiceError,
        partialTranscript?.takeIf { it.isNotBlank() }?.let { "Heard: $it" },
    ).joinToString(" • ").ifBlank { null }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            LisaSideDrawerContent(
                selected = currentDrawerAction,
                onSelect = { action ->
                    currentDrawerAction = action
                    scope.launch { drawerState.close() }
                    when (action) {
                        LisaDrawerAction.HOME -> activeBottomTab = LisaBottomTab.HOME
                        LisaDrawerAction.ACCESSIBILITY ->
                            LisaOnboardingPermissions.openAccessibilitySettings(context)
                        LisaDrawerAction.API_KEY -> activeSheet = LisaHomeSheet.ApiKey
                        LisaDrawerAction.JOURNAL -> activeSheet = LisaHomeSheet.Journal
                        LisaDrawerAction.SKILLS -> activeSheet = LisaHomeSheet.Skills
                        LisaDrawerAction.BROWSER -> onSendMessage("Browser खोलो")
                        LisaDrawerAction.CODING,
                        LisaDrawerAction.GAMES,
                        LisaDrawerAction.PC_PHONE -> {
                            when (
                                val outcome = LisaDrawerActionRouter.handleSecondaryAction(
                                    context = context,
                                    action = action,
                                )
                            ) {
                                is LisaDrawerOutcome.Prompt -> onSendMessage(outcome.text)
                                is LisaDrawerOutcome.Notice ->
                                    viewModel.appendAssistantBubble(outcome.message)
                                LisaDrawerOutcome.Handled -> Unit
                            }
                        }
                    }
                },
            )
        },
    ) {
        Scaffold { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!wizardDismissed) {
                    LisaPermissionWizardCard(
                        status = permissionStatus,
                        onRequestMicAndNotif = requestMicAndNotifications,
                        onOpenOverlay = {
                            LisaOnboardingPermissions.openOverlaySettings(context)
                        },
                        onOpenAppDetailsRestricted = {
                            LisaOnboardingPermissions.openAppDetails(context)
                        },
                        onOpenAccessibility = {
                            LisaOnboardingPermissions.openAccessibilitySettings(context)
                        },
                        onDismiss = { wizardDismissed = true },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LisaMayaTopBarAndGuard(
                    activeSkillIds = activeSkillIds.toSet(),
                    installedPluginIds = installedPluginIds,
                    isListening = isListening,
                    isSpeaking = isSpeaking,
                    onOpenSkillsMarket = { activeSheet = LisaHomeSheet.Skills },
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                )
                Spacer(modifier = Modifier.height(8.dp))

                LisaQuickStatusStrip(
                    dateLabel = dateLabel,
                    batteryLabel = batteryLabel,
                    moodLabel = avatarMood.name.lowercase().replaceFirstChar { it.uppercase() },
                    voiceStateLabel = displayStatus,
                    actions = quickActions,
                    onActionClick = { item -> onSendMessage(item.commandText) },
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (activeBottomTab != LisaBottomTab.CHAT) {
                    Surface(
                        shape = RoundedCornerShape(36.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            LisaMotionAvatar(
                                motionState = syncedMotionState,
                                onTapAvatar = onMicClick,
                                avatarSize = 208.dp,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                LisaChatAndComposerSection(
                    messages = messages.map { msg ->
                        (if (msg.role == LisaMessageRole.User) "You" else "Lisa") to msg.text
                    },
                    errorText = errorText,
                    draftText = messageDraft,
                    isThinking = uiState == LisaUiState.Thinking,
                    onDraftChange = { messageDraft = it },
                    onSendText = { text ->
                        if (uiState != LisaUiState.Thinking) {
                            onSendMessage(text)
                        }
                    },
                )
                Spacer(modifier = Modifier.height(8.dp))

                pendingConfirmation?.let { confirm ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = confirm.prompt,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onConfirmShortcut(confirm) }) {
                                    Text("Yes")
                                }
                                OutlinedButton(onClick = onCancelShortcut) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickChips.forEach { (label, prompt) ->
                        FilterChip(
                            selected = false,
                            onClick = { onSendMessage(prompt) },
                            label = { Text(label) },
                        )
                    }
                    FilterChip(
                        selected = motionState.danceEnabled,
                        onClick = onToggleDance,
                        label = { Text(if (motionState.danceEnabled) "Stop Dance" else "Dance") },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                LisaVoiceStageBar(
                    isListening = isListening,
                    isSpeaking = isSpeaking,
                    activeTab = activeBottomTab,
                    onMicClick = onMicClick,
                    onInterruptClick = onInterruptClick,
                    onTabSelect = { tab ->
                        activeBottomTab = tab
                        when (tab) {
                            LisaBottomTab.HOME -> Unit
                            LisaBottomTab.SCAN -> onSendMessage("camera kholo")
                            LisaBottomTab.YOUTUBE -> onSendMessage("YouTube खोलो")
                            LisaBottomTab.CHAT -> Unit
                        }
                    },
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { activeSheet = LisaHomeSheet.ApiKey },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("API Key") }
                    TextButton(
                        onClick = { activeSheet = LisaHomeSheet.Journal },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("Journal") }
                    TextButton(
                        onClick = { activeSheet = LisaHomeSheet.Skills },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("Skills & Market") }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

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
                        Text(
                            text = "Journal / Yaadein & Voice",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        LisaJournalAndVoiceRow(
                            store = journalStore,
                            activePreset = activePreset,
                            presets = LisaPersonaVoicePresets.allPresets(),
                            draftText = messageDraft,
                            onSelectPreset = onSelectVoicePreset,
                            onPreviewPreset = onPreviewVoicePreset,
                            onSavedNotice = { journalNotice = it },
                        )
                        OutlinedButton(
                            onClick = {
                                val entries = journalStore.listEntries(limit = 200)
                                val result = LisaJournalBackupRunner.exportToDownloadsOrFiles(
                                    context = context,
                                    store = journalStore,
                                    entries = entries,
                                )
                                journalNotice = result.fold(
                                    onSuccess = { file ->
                                        "Backup exported (${entries.size}): ${file.name}"
                                    },
                                    onFailure = { err ->
                                        "Backup failed: ${err.message ?: "error"}"
                                    },
                                )
                            },
                        ) {
                            Text("Export Backup")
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
                            activeSkillIds = activeSkillIds,
                            plugins = marketPlugins,
                            installedPluginIds = installedPluginIds,
                            onRefresh = {
                                viewModel.refreshSkills()
                                viewModel.refreshMarket()
                            },
                            onTogglePlugin = { pluginId -> viewModel.togglePlugin(pluginId) },
                        )
                    }
                }
            }
        }
    }
}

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
                "API key saved securely on this device."
            } else {
                "Your key is stored only on this device."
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
    draftText: String,
    onSelectPreset: (String) -> Unit,
    onPreviewPreset: (com.lisa.ai.voice.LisaVoicePreset) -> Unit,
    onSavedNotice: (String) -> Unit,
) {
    var recent by remember {
        mutableStateOf(
            store.listEntries(limit = 10).distinctBy { it.category to it.text }.take(3)
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    recent = store.listEntries(limit = 10)
                        .distinctBy { it.category to it.text }
                        .take(3)
                    onSavedNotice(notice)
                }
            ) { Text("Save Journal") }

            OutlinedButton(
                onClick = {
                    val notice = saveJournalDeduped(
                        store = store,
                        category = "Yaadein",
                        draftText = draftText,
                        fallbackText = "Khaas yaad",
                    )
                    recent = store.listEntries(limit = 10)
                        .distinctBy { it.category to it.text }
                        .take(3)
                    onSavedNotice(notice)
                }
            ) { Text("Save Yaad") }
        }
        recent.forEach { item ->
            LisaJournalEntryRow(
                entryId = item.id,
                title = item.category,
                body = item.text,
                onDelete = { id ->
                    store.deleteEntry(id)
                    recent = store.listEntries(limit = 10)
                        .distinctBy { it.category to it.text }
                        .take(3)
                },
            )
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

@Composable
fun LisaMayaTopBarAndGuard(
    activeSkillIds: Set<String>,
    installedPluginIds: Set<String>,
    isListening: Boolean,
    isSpeaking: Boolean,
    onOpenSkillsMarket: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDrawer: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val wakeModelStatus = remember(context) { LisaWakeModelLoader.inspect(context) }
    var wakeGuardEnabled by rememberSaveable {
        mutableStateOf(LisaWakeForegroundService.isEnabled(context))
    }
    var guardNotice by rememberSaveable {
        mutableStateOf(
            if (LisaWakeForegroundService.isEnabled(context)) {
                "Wake Guard ON (foreground mic active)."
            } else {
                "Tap mic anytime if background wake is off."
            }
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
        LisaWakeForegroundService.safeSetEnabled(context, true)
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
                LisaWakeForegroundService.safeSetEnabled(context, true)
                wakeGuardEnabled = true
                requestOverlayPermission()
                guardNotice = "Wake Guard ON (foreground mic active)."
            }
        } else {
            wakeGuardEnabled = false
            LisaWakeForegroundService.safeSetEnabled(context, false)
            guardNotice = "Mic permission denied — using tap-to-talk fallback."
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val synced = LisaWakeForegroundService.isEnabled(context)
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

    val activePersonaLabel = when {
        installedPluginIds.contains("pack-hinglish-voice") -> "Persona: Lisa (Hinglish)"
        activeSkillIds.contains("hinglish-companion") -> "Persona: Lisa (Skill)"
        else -> "Persona: Lisa Base"
    }
    val statusLabel = when {
        isSpeaking -> "Bol rahi hai (tap to barge-in)"
        isListening -> "Sun rahi hai..."
        else -> "Ready"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextButton(
                        onClick = onOpenDrawer,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "☰",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Lisa • $statusLabel",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = activePersonaLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable(onClick = onOpenSkillsMarket),
                            )
                            Text(
                                text = " • ${activeSkillIds.size} skills",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Wake", style = MaterialTheme.typography.labelMedium)
                    Switch(
                        checked = wakeGuardEnabled,
                        onCheckedChange = { wantEnable ->
                            if (!wantEnable) {
                                wakeGuardEnabled = false
                                LisaWakeForegroundService.safeSetEnabled(context, false)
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
                                LisaWakeForegroundService.safeSetEnabled(context, true)
                                wakeGuardEnabled = true
                                requestOverlayPermission()
                                guardNotice = "Wake Guard ON (foreground mic active)."
                            }
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = guardNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Test Glow",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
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
                        .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                )
            }
            Text(
                text = if (wakeModelStatus.ready) {
                    "Wake pack ready: ${wakeModelStatus.fileCount} files (${wakeModelStatus.sourceLabel})"
                } else {
                    "Wake pack: ${wakeModelStatus.sourceLabel}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SkillsAndMarketSection(
    activeSkillIds: List<String>,
    plugins: List<LisaMarketPlugin>,
    installedPluginIds: Set<String>,
    onRefresh: () -> Unit,
    onTogglePlugin: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Active skills: ${activeSkillIds.size}",
                style = MaterialTheme.typography.labelLarge,
            )
            OutlinedButton(
                onClick = onRefresh,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text("Refresh")
            }
        }
        if (activeSkillIds.isEmpty()) {
            Text(
                text = "No active skills",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = activeSkillIds.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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

@Composable
fun LisaChatAndComposerSection(
    messages: List<Pair<String, String>>, // ("You" / "Lisa", text)
    errorText: String?,
    draftText: String,
    isThinking: Boolean,
    onDraftChange: (String) -> Unit,
    onSendText: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!errorText.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Notice: $errorText",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 148.dp, max = 248.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (messages.isEmpty()) {
                    Text(
                        text = "Chip dabao, mic tap karo, ya neeche likh kar baat shuru karo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                } else {
                    messages.takeLast(12).forEach { (sender, text) ->
                        val isUser = sender == "You"
                        val displayText = LisaTextFormatter.cleanBubbleText(text)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                        ) {
                            Surface(
                                color = if (isUser) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                },
                                shape = RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = if (isUser) 18.dp else 6.dp,
                                    bottomEnd = if (isUser) 6.dp else 18.dp,
                                ),
                                modifier = Modifier.widthIn(max = 300.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = sender,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = displayText,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text(if (isThinking) "Lisa soch rahi hai..." else "Lisa se kuch poocho...") },
            )
            Button(
                onClick = {
                    val clean = draftText.trim()
                    if (clean.isNotEmpty() && !isThinking) {
                        onSendText(clean)
                        onDraftChange("")
                    }
                },
                enabled = !isThinking && draftText.isNotBlank(),
            ) {
                Text("Send")
            }
        }
    }
}

private fun readBatteryLabel(context: Context): String {
    val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val pct = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    return if (pct in 0..100) "Battery $pct%" else "Battery --"
}

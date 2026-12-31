package com.lisa.ai.companion

import android.app.Notification
import android.app.RemoteInput as FrameworkRemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Chat apps whose notifications Lisa can turn into reply drafts.
 * Only these allowlisted packages are inspected; everything else stays untouched.
 */
enum class SocialChannel(
    val label: String,
    val badge: String,
    val packages: Set<String>,
) {
    WHATSAPP("WhatsApp", "WA", setOf("com.whatsapp", "com.whatsapp.w4b")),
    INSTAGRAM("Instagram", "IG", setOf("com.instagram.android")),
    TELEGRAM("Telegram", "TG", setOf("org.telegram.messenger", "org.telegram.messenger.web")),
    FACEBOOK("Facebook", "FB", setOf("com.facebook.orca", "com.facebook.katana")),
    PHONE_SMS(
        "Phone / SMS",
        "SMS",
        setOf(
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.android.dialer",
            "com.google.android.dialer",
        ),
    ),
    OTHER("Notification", "•", emptySet()),
    ;

    companion object {
        fun fromPackage(pkg: String?): SocialChannel {
            if (pkg.isNullOrBlank()) return OTHER
            val normalized = pkg.trim()
            return entries.firstOrNull { normalized in it.packages } ?: OTHER
        }

        /** The four main chat channels shown as badges in the home companion card. */
        fun badgeChannels(): List<SocialChannel> = listOf(WHATSAPP, INSTAGRAM, TELEGRAM, FACEBOOK)
    }
}

/**
 * In-memory reply draft for one incoming social notification.
 * Never persisted and never uploaded — it only lives until replied to or dismissed.
 */
data class LisaSocialDraft(
    val id: String,
    val sender: String,
    val incomingBody: String,
    val suggestedReply: String,
    val channel: SocialChannel,
    val packageName: String,
    val receivedAtMs: Long,
) {
    /** True only when Lisa has a safe, non-empty draft ready for the user to confirm. */
    val canSuggestReply: Boolean get() = suggestedReply.isNotBlank()

    /** Confirmation key used by MainActivity's existing Yes/Cancel gate. */
    val confirmationKey: String get() = LisaSocialNotificationBus.confirmationKey(id)
}

/**
 * Pure Kotlin rules for incoming-message classification + reply drafting.
 * Kept free of Android classes so it is unit-testable on the JVM.
 */
object LisaSocialDraftEngine {
    const val MAX_SENDER_CHARS = 80
    const val MAX_BODY_CHARS = 500
    const val MAX_REPLY_CHARS = 180
    const val FALLBACK_SENDER = "kisi"

    private val sensitiveWordRegex = Regex(
        "(?i)(?:^|[^a-z0-9])(otp|pin|cvv|upi|gpay|paytm|phonepe|kyc|password|passcode|bank|aadhaar|wallet)(?:[^a-z0-9]|$)",
    )
    private val sensitivePhrases = listOf(
        "ओटीपी", "पिन", "पासवर्ड", "पासकोड",
        "paise bhej", "paise transfer", "money transfer", "send money",
        "account number", "card number", "private key", "seed phrase",
        "pan card", "lottery", "prize money", "winner",
    )
    private val linkRegex = Regex(
        "(?i)(https?://|www\\.|bit\\.ly|tinyurl\\.com|t\\.me/|link par click|click this link)",
    )
    private val whitespaceRegex = Regex("\\s+")

    /**
     * OTPs, banking/payment asks, credentials and links never get an auto-draft — the user
     * must open the app and reply manually.
     */
    fun looksSensitive(body: String): Boolean {
        val lower = body.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        return sensitiveWordRegex.containsMatchIn(lower) ||
            sensitivePhrases.any { lower.contains(it) } ||
            linkRegex.containsMatchIn(lower)
    }

    fun normalizeSender(rawTitle: String?, rawConversationTitle: String? = null): String {
        val title = rawTitle?.trim().orEmpty()
        val conversation = rawConversationTitle?.trim().orEmpty()
        val chosen = title.ifBlank { conversation }.ifBlank { FALLBACK_SENDER }
        return chosen.take(MAX_SENDER_CHARS)
    }

    fun cleanBody(raw: String?): String =
        raw?.replace(whitespaceRegex, " ")?.trim().orEmpty().take(MAX_BODY_CHARS)

    /**
     * Short, generic Hinglish reply in Lisa's voice. Returns null for blank or sensitive
     * messages so nothing risky is ever pre-written.
     */
    fun buildSmartDraft(body: String, channel: SocialChannel): String? {
        val clean = body.trim()
        if (clean.isBlank() || channel == SocialChannel.OTHER) return null
        if (looksSensitive(clean)) return null
        val lower = clean.lowercase(Locale.ROOT)
        val draft = when {
            lower.contains("reel") || lower.contains("photo") || lower.contains("video") ||
                lower.contains("pic") || lower.contains("story") ->
                "Nice! Abhi dekh rahi hoon, thodi der me reply karti hoon."
            lower.contains("kaha") || lower.contains("kahan") || lower.contains("where") ||
                lower.contains("pahunch") || lower.contains("kab aa") ->
                "Main abhi busy hoon, thodi der me update deti hoon."
            lower.contains("call") || lower.contains("missed") || lower.contains("phone kar") ->
                "Abhi call nahi utha sakti, thodi der me call karti hoon."
            lower.contains("?") ->
                "Haan, check karke batati hoon."
            channel == SocialChannel.TELEGRAM ->
                "Message mil gaya, abhi dekhti hoon."
            channel == SocialChannel.FACEBOOK ->
                "Message mil gaya, abhi dekhti hoon."
            channel == SocialChannel.INSTAGRAM ->
                "DM mil gaya, thodi der me reply karti hoon."
            else ->
                "Message mil gaya, thodi der me reply karti hoon."
        }
        return draft.take(MAX_REPLY_CHARS)
    }

    fun createDraft(
        channel: SocialChannel,
        packageName: String,
        rawSender: String?,
        rawConversationTitle: String?,
        rawBody: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): LisaSocialDraft? {
        if (channel == SocialChannel.OTHER) return null
        val body = cleanBody(rawBody)
        if (body.isBlank()) return null
        val sender = normalizeSender(rawSender, rawConversationTitle)
        val suggested = buildSmartDraft(body, channel).orEmpty()
        val idSuffix = Integer.toHexString(body.hashCode())
        return LisaSocialDraft(
            id = "${channel.name.lowercase(Locale.ROOT)}_${nowMs}_$idSuffix",
            sender = sender,
            incomingBody = body,
            suggestedReply = suggested,
            channel = channel,
            packageName = packageName,
            receivedAtMs = nowMs,
        )
    }
}

/**
 * Holds the latest social-message drafts (StateFlow) and the matching notification reply
 * actions so a confirmed reply can go out as a real inline notification reply.
 *
 * Flow: NotificationListenerService -> [captureNotification] -> UI card -> user taps
 * "Reply bhejo" -> MainActivity confirmation gate -> [trySendInlineReply] (inline reply),
 * or [openFallbackApp] when the app does not expose a RemoteInput action.
 */
object LisaSocialNotificationBus {
    const val CONFIRMATION_PREFIX = "social_reply:"
    private const val MAX_DRAFTS = 8
    private const val MAX_ACTIONS = 16
    private const val ACTION_TTL_MS = 10 * 60 * 1000L

    private data class CachedReplyAction(
        val action: Notification.Action,
        val storedAtMs: Long,
    )

    private val replyActions = LinkedHashMap<String, CachedReplyAction>()

    private val _drafts = MutableStateFlow<List<LisaSocialDraft>>(emptyList())
    val drafts: StateFlow<List<LisaSocialDraft>> = _drafts.asStateFlow()

    fun confirmationKey(draftId: String): String = "$CONFIRMATION_PREFIX$draftId"

    fun channelKey(channel: SocialChannel, sender: String): String =
        "${channel.name.lowercase(Locale.ROOT)}:${sender.trim().lowercase(Locale.ROOT)}"

    fun findDraft(id: String): LisaSocialDraft? = _drafts.value.firstOrNull { it.id == id }

    fun dismiss(id: String) {
        _drafts.update { current -> current.filterNot { it.id == id } }
    }

    fun clearAll() {
        _drafts.value = emptyList()
        synchronized(replyActions) { replyActions.clear() }
    }

    /**
     * Parses a posted notification for an allowlisted chat app and publishes a draft.
     * Ongoing/group-summary notifications and notifications without a body are skipped.
     */
    fun captureNotification(
        sbn: StatusBarNotification,
        onPublished: (LisaSocialDraft) -> Unit = {},
    ) {
        val n = sbn.notification ?: return
        val channel = SocialChannel.fromPackage(sbn.packageName)
        if (channel == SocialChannel.OTHER) return
        val flags = n.flags
        if (flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?.toString()
        val body = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            )?.toString()

        val now = System.currentTimeMillis()
        val draft = LisaSocialDraftEngine.createDraft(
            channel = channel,
            packageName = sbn.packageName,
            rawSender = title,
            rawConversationTitle = conversationTitle,
            rawBody = body,
            nowMs = sbn.postTime.takeIf { it > 0L } ?: now,
        ) ?: return

        val replyAction = findReplyAction(n)
        val key = channelKey(channel, draft.sender)
        synchronized(replyActions) {
            pruneActionsLocked(now)
            if (replyAction != null) {
                replyActions[key] = CachedReplyAction(replyAction, now)
            }
        }
        _drafts.update { current ->
            val withoutStale = current.filterNot { existing ->
                existing.id == draft.id ||
                    (existing.channel == draft.channel &&
                        existing.sender.equals(draft.sender, ignoreCase = true))
            }
            (withoutStale + draft).takeLast(MAX_DRAFTS)
        }
        onPublished(draft)
    }

    /**
     * Sends the drafted reply through the notification's own RemoteInput action.
     * Returns false when no live reply action exists (deleted/stale notification, app without
     * inline reply) so the caller can fall back to opening the app.
     */
    fun trySendInlineReply(context: Context, draft: LisaSocialDraft): Boolean {
        if (!draft.canSuggestReply) return false
        val key = channelKey(draft.channel, draft.sender)
        val cached = synchronized(replyActions) {
            pruneActionsLocked(System.currentTimeMillis())
            replyActions[key]
        } ?: return false
        val action = cached.action
        val frameworkInputs: Array<FrameworkRemoteInput> = action.remoteInputs ?: return false
        if (frameworkInputs.isEmpty()) return false

        return runCatching {
            val fillIntent = Intent()
            val bundle = Bundle()
            for (input in frameworkInputs) {
                bundle.putCharSequence(input.resultKey, draft.suggestedReply)
            }
            FrameworkRemoteInput.addResultsToIntent(frameworkInputs, fillIntent, bundle)
            action.actionIntent.send(context, 0, fillIntent)
            synchronized(replyActions) { replyActions.remove(key) }
            dismiss(draft.id)
            true
        }.getOrElse { false }
    }

    /**
     * Fallback when inline reply is unavailable: copies the draft to the clipboard (when
     * there is one) and opens the chat app, or the SMS composer for Phone/SMS drafts.
     * Never auto-sends anything — the user still taps send inside the app.
     */
    fun openFallbackApp(context: Context, draft: LisaSocialDraft): Boolean {
        if (draft.canSuggestReply) {
            copyDraftToClipboard(context, draft.suggestedReply)
        }
        val pkg = primaryPackageFor(draft)
        return if (pkg != null) {
            launchPackage(context, pkg) ||
                launchShareToPackage(context, pkg, draft.suggestedReply)
        } else {
            launchSmsComposer(context, draft.suggestedReply)
        }
    }

    fun clearReplyAction(draft: LisaSocialDraft) {
        val key = channelKey(draft.channel, draft.sender)
        synchronized(replyActions) { replyActions.remove(key) }
        dismiss(draft.id)
    }

    private fun primaryPackageFor(draft: LisaSocialDraft): String? = when (draft.channel) {
        SocialChannel.WHATSAPP -> draft.packageName.ifBlank { "com.whatsapp" }
        SocialChannel.INSTAGRAM -> "com.instagram.android"
        SocialChannel.TELEGRAM -> draft.packageName.ifBlank { "org.telegram.messenger" }
        SocialChannel.FACEBOOK -> draft.packageName.ifBlank { "com.facebook.orca" }
        SocialChannel.PHONE_SMS -> null
        SocialChannel.OTHER -> null
    }

    private fun launchPackage(context: Context, pkg: String): Boolean {
        val launch = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }
            .getOrNull()
            ?: Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(pkg)
        return runCatching {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    private fun launchShareToPackage(context: Context, pkg: String, text: String): Boolean {
        if (text.isBlank()) return false
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage(pkg)
        }
        val resolved = runCatching { share.resolveActivity(context.packageManager) }.getOrNull()
            ?: return false
        return runCatching {
            context.startActivity(share.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    private fun launchSmsComposer(context: Context, body: String): Boolean {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
            putExtra("sms_body", body)
        }
        val resolved = runCatching { intent.resolveActivity(context.packageManager) }.getOrNull()
            ?: return false
        return runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    private fun copyDraftToClipboard(context: Context, text: String): Boolean = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("Lisa reply draft", text))
        true
    }.getOrDefault(false)

    private fun findReplyAction(n: Notification): Notification.Action? {
        val actions = n.actions ?: return null
        return actions.firstOrNull { act ->
            val inputs = act.remoteInputs
            inputs != null && inputs.isNotEmpty()
        }
    }

    private fun pruneActionsLocked(nowMs: Long) {
        val iterator = replyActions.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.storedAtMs > ACTION_TTL_MS) {
                iterator.remove()
            }
        }
        while (replyActions.size > MAX_ACTIONS) {
            val eldest = replyActions.entries.iterator().next()
            replyActions.remove(eldest.key)
        }
    }
}

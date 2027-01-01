package com.lisa.ai.companion

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Executes a bounded [SocialSendPlan] through AccessibilityService:
 * open app → search/open contact → fill message box → (optionally) click Send.
 *
 * Every step is guarded: if the AccessibilityService is not connected, the app is not
 * installed, or a UI node cannot be found, it returns a FAILED/[READY_TO_SEND] status
 * with a Hinglish detail string — it never throws and never auto-sends without explicit
 * confirmation (allowFinalSendClick).
 */
object LisaSocialAccessibilityExecutor {

    private val sendLabels = listOf("send", "bhejein", "bhejo", "post", "reply", "send ")
    private val searchLabels = listOf("search", "khojen", "dhundhe", "find", "search…")
    private val maxScrollAttempts = 3

    fun executePlan(
        context: Context,
        service: AccessibilityService?,
        plan: SocialSendPlan,
        allowFinalSendClick: Boolean,
    ): SocialAutomationStatus {
        val svc = service
            ?: return SocialAutomationStatus(
                state = SocialAutomationStepState.FAILED,
                plan = plan,
                detail = "Accessibility Service ON nahi hai — Settings me Lisa Accessibility enable karo.",
            )

        val appContext = context.applicationContext
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(plan.packageName)
            ?: return SocialAutomationStatus(
                state = SocialAutomationStepState.FAILED,
                plan = plan,
                detail = "${plan.channelLabel} app install nahi mila.",
            )

        // Bring the app to foreground if it isn't already the active window.
        val activePkg = svc.rootInActiveWindow?.packageName?.toString()
        if (activePkg != plan.packageName) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            appContext.startActivity(launchIntent)
            sleep(900L)
        }

        val rootAfterOpen = svc.rootInActiveWindow
            ?: return SocialAutomationStatus(
                state = SocialAutomationStepState.OPENING_APP,
                plan = plan,
                detail = "${plan.channelLabel} open ho raha hai, screen read nahi ho paayi.",
            )

        // Open the recipient chat (direct match or search + scroll loop).
        val chatOpened = openRecipientChat(svc, rootAfterOpen, plan.recipient)
        if (!chatOpened) {
            return SocialAutomationStatus(
                state = SocialAutomationStepState.SEARCHING_CONTACT,
                plan = plan,
                detail = "${plan.channelLabel} me '${plan.recipient}' search/open nahi ho paya.",
            )
        }

        sleep(550L)
        val rootInChat = svc.rootInActiveWindow
            ?: return SocialAutomationStatus(
                state = SocialAutomationStepState.FAILED,
                plan = plan,
                detail = "Chat screen load nahi hui.",
            )

        // Fill the message box.
        val filled = fillMessageBox(rootInChat, plan.message)
        if (!filled) {
            return SocialAutomationStatus(
                state = SocialAutomationStepState.FILLING_MESSAGE,
                plan = plan,
                detail = "Message box nahi mila — '${plan.message}' type nahi ho paya.",
            )
        }

        // Stop before Send unless explicitly confirmed.
        if (!allowFinalSendClick) {
            return SocialAutomationStatus(
                state = SocialAutomationStepState.READY_TO_SEND,
                plan = plan,
                detail = "${plan.channelLabel}: '${plan.recipient}' ke liye '${plan.message}' likh diya. Send dabane ki confirmation milegi?",
            )
        }

        val clickedSend = clickSendButton(svc, rootInChat)
        return if (clickedSend) {
            SocialAutomationStatus(
                state = SocialAutomationStepState.SENT,
                plan = plan,
                detail = "${plan.channelLabel} par '${plan.recipient}' ko '${plan.message}' send kar diya.",
            )
        } else {
            SocialAutomationStatus(
                state = SocialAutomationStepState.READY_TO_SEND,
                plan = plan,
                detail = "Text likh diya hai, par Send button auto-tap nahi hua — manual Send dabayein ya phir se confirm bolo.",
            )
        }
    }

    /**
     * Opens the recipient's chat. First tries a direct text/description match, then falls
     * back to searching via the search box with a scroll loop for contacts below the fold.
     */
    private fun openRecipientChat(
        service: AccessibilityService,
        root: AccessibilityNodeInfo,
        recipient: String,
    ): Boolean {
        val targetLower = recipient.lowercase(Locale.ROOT)

        // 1. Direct match on the current screen (recent chat list).
        val direct = findNode(root) { node ->
            val t = node.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val d = node.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
            (t == targetLower || t.contains(targetLower) || d.contains(targetLower)) && {
                val r = android.graphics.Rect()
                node.getBoundsInScreen(r)
                r.width() > 0
            }()
        }
        if (direct != null && clickNodeOrGesture(service, direct)) return true

        // 2. Search-box path with scroll loop (contacts below the visible fold).
        val searchBox = findNode(root) { node ->
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                node.hintText?.toString().orEmpty() else ""
            val combined = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()} $hint"
                .lowercase(Locale.ROOT)
            node.isEditable || searchLabels.any { combined.contains(it) }
        } ?: return false

        if (!setNodeText(searchBox, recipient)) return false
        sleep(700L)

        var scrollAttempt = 0
        while (scrollAttempt <= maxScrollAttempts) {
            val updatedRoot = service.rootInActiveWindow ?: return false
            val resultRow = findNode(updatedRoot) { node ->
                !node.isEditable &&
                    (node.text?.toString()?.lowercase(Locale.ROOT)?.contains(targetLower) == true ||
                        node.contentDescription?.toString()?.lowercase(Locale.ROOT)?.contains(targetLower) == true)
            }
            if (resultRow != null && clickNodeOrGesture(service, resultRow)) return true

            // Contact not in view — scroll down and retry (bounded loop).
            val scrollable = findScrollable(updatedRoot) ?: return false
            if (!scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                return false
            }
            sleep(600L)
            scrollAttempt++
        }
        return false
    }

    private fun fillMessageBox(root: AccessibilityNodeInfo, message: String): Boolean {
        val editBox = findNode(root) { node ->
            node.isEditable && !isSearchField(node)
        } ?: return false
        return setNodeText(editBox, message)
    }

    private fun clickSendButton(service: AccessibilityService, root: AccessibilityNodeInfo): Boolean {
        val sendNode = findNode(root) { node ->
            val combined = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}".lowercase(Locale.ROOT)
            (node.isClickable || node.viewIdResourceName?.contains("send", true) == true) &&
                sendLabels.any { combined.contains(it) }
        } ?: return false
        return clickNodeOrGesture(service, sendNode)
    }

    private fun isSearchField(node: AccessibilityNodeInfo): Boolean {
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString().orEmpty() else ""
        val combined = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()} $hint".lowercase(Locale.ROOT)
        return searchLabels.any { combined.contains(it) }
    }

    private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun clickNodeOrGesture(service: AccessibilityService, node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.isEmpty()) return false
            val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 120L))
                .build()
            return service.dispatchGesture(gesture, null, null)
        }
        return false
    }

    private fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (predicate(root)) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val match = findNode(child, predicate)
            if (match != null) return match
        }
        return null
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = findScrollable(child)
            if (hit != null) return hit
        }
        return null
    }

    private fun sleep(millis: Long) {
        try { Thread.sleep(millis) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }
}

/**
 * Status returned by [LisaSocialAccessibilityExecutor.executePlan]. Observed by MainActivity
 * to show the user a confirmation prompt before the final Send click.
 */
data class SocialAutomationStatus(
    val state: SocialAutomationStepState = SocialAutomationStepState.IDLE,
    val plan: SocialSendPlan? = null,
    val detail: String = "",
)

enum class SocialAutomationStepState {
    IDLE,
    AWAITING_CONFIRMATION,
    OPENING_APP,
    SEARCHING_CONTACT,
    FILLING_MESSAGE,
    READY_TO_SEND,
    SENT,
    FAILED,
}

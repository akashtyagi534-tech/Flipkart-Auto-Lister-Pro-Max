package com.lisa.ai.automation

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class LisaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun performShortcut(action: String): Boolean = when {
        action == "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
        action == "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
        action == "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        action == "NOTIFICATIONS" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        action == "QUICK_SETTINGS" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        action == "SCROLL_FORWARD" -> scrollScreen(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        action == "SCROLL_BACKWARD" -> scrollScreen(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        action.startsWith("TYPE:") -> typeText(action.removePrefix("TYPE:"))
        else -> false
    }

    private fun typeText(text: String): Boolean {
        if (text.isBlank()) return false
        val root = rootInActiveWindow ?: return false

        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        val editableNodes = mutableListOf<AccessibilityNodeInfo>()

        fun collect(node: AccessibilityNodeInfo?) {
            if (node == null) return
            allNodes.add(node)
            if (node.isEditable && node.isEnabled) {
                editableNodes.add(node)
            }
            val childCount = node.childCount
            for (i in 0 until childCount) {
                collect(node.getChild(i))
            }
        }

        collect(root)
        val target = editableNodes.firstOrNull { it.isFocused }
            ?: editableNodes.firstOrNull { it.isAccessibilityFocused }
            ?: editableNodes.firstOrNull()

        val result = try {
            if (target == null) {
                false
            } else {
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        text,
                    )
                }
                target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        } catch (_: Exception) {
            false
        } finally {
            allNodes.forEach { recycleQuietly(it) }
        }
        return result
    }

    private fun scrollScreen(action: Int): Boolean {
        val root = rootInActiveWindow ?: return false

        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        var scrollTarget: AccessibilityNodeInfo? = null

        fun findScrollable(node: AccessibilityNodeInfo?) {
            if (node == null || scrollTarget != null) return
            allNodes.add(node)
            if (node.isScrollable && node.isEnabled) {
                scrollTarget = node
                return
            }
            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (scrollTarget != null) break
                findScrollable(node.getChild(i))
            }
        }

        findScrollable(root)
        val target = scrollTarget
        val ok = try {
            target?.performAction(action) == true
        } catch (_: Exception) {
            false
        } finally {
            allNodes.forEach { recycleQuietly(it) }
        }
        return ok
    }

    @Suppress("DEPRECATION")
    private fun recycleQuietly(node: AccessibilityNodeInfo?) {
        runCatching { node?.recycle() }
    }

    companion object {
        @Volatile
        var instance: LisaAccessibilityService? = null
            private set
    }
}

package com.factpill.live

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class TikTokChatAccessibilityService : AccessibilityService() {

    private val uiBlacklist = setOf(
        "Add comment...",
        "Say something...",
        "Follow",
        "Following",
        "LIVE",
        "Share",
        "Gift",
        "More",
        "Recharge",
        "Send"
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != "com.zhiliaoapp.musically" &&
            pkg != "com.ss.android.ugc.trill" &&
            pkg != "com.zhiliaoapp.musically.go"
        ) {
            return
        }

        val source = event.source ?: rootInActiveWindow ?: return
        extractTexts(source, 0)
    }

    private fun extractTexts(node: AccessibilityNodeInfo?, depth: Int) {
        if (node == null || depth > 8) return

        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty() && text !in uiBlacklist) {
            val cls = node.className?.toString() ?: ""
            if (cls.contains("TextView", ignoreCase = true) && text.contains(" ")) {
                ChatBuffer.addComment(text)
            }
        }

        for (i in 0 until node.childCount) {
            extractTexts(node.getChild(i), depth + 1)
        }
    }

    override fun onInterrupt() {
        // No-op
    }
}

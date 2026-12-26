package com.hydrogen.ai

import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** Small framework-only driver for the disposable UI scenarios. Never print editable text in a failure. */
internal class SyntheticUi(private val runner: Instrumentation, optedIn: Boolean) {
    init {
        check(optedIn && Build.HARDWARE in setOf("goldfish", "ranchu") &&
            runner.targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            "Use a disposable debug emulator with disposableSynthetic=true."
        }
    }

    fun nodes(): List<AccessibilityNodeInfo> = buildList {
        fun collect(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (Build.VERSION.SDK_INT < 34 && !node.refresh()) return
            add(node)
            for (index in 0 until node.childCount) collect(node.getChild(index))
        }
        if (Build.VERSION.SDK_INT >= 34) runner.uiAutomation.clearCache()
        collect(runner.uiAutomation.rootInActiveWindow)
    }

    fun waitFor(
        label: String,
        scroll: Boolean = false,
        scrollBack: Boolean = false,
        match: (AccessibilityNodeInfo) -> Boolean = { it.text?.toString() == label || it.contentDescription?.toString() == label }
    ): AccessibilityNodeInfo {
        val start = SystemClock.uptimeMillis()
        var lastScroll = start
        while (SystemClock.uptimeMillis() - start < 12_000) {
            val all = nodes()
            all.firstOrNull { it.isVisibleToUser && match(it) }?.let { return it }
            if ((scroll || scrollBack) && SystemClock.uptimeMillis() - lastScroll > 450) {
                val target = all.firstOrNull(match)
                if (target?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id) != true) {
                    // Lazy lists have no node for a row above the viewport.
                    val action = if (scrollBack) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    all.any { it.isScrollable && !it.isEditable && it.isVisibleToUser && it.performAction(action) }
                }
                lastScroll = SystemClock.uptimeMillis()
            }
            Thread.sleep(80)
        }
        error("Could not find $label")
    }

    fun click(label: String, scroll: Boolean = false, scrollBack: Boolean = false) {
        var node: AccessibilityNodeInfo? = waitFor(label, scroll, scrollBack)
        while (node != null && !node.isClickable) node = node.parent
        check(node?.isEnabled == true && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            "Could not press $label (enabled=${node?.isEnabled}, inputs=${nodes().filter { it.isEditable }.map { it.text?.length }}, selected=${nodes().count { it.isSelected }})"
        }
        runner.waitForIdleSync()
        Thread.sleep(300)
    }

    fun text(value: String, secret: Boolean = false) {
        val field = waitFor("editable field", true) { it.isEditable && it.isEnabled && it.isPassword == secret }
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        runner.waitForIdleSync()
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        runner.waitForIdleSync()
        Thread.sleep(240)
        if (!secret) waitFor("draft") { it.isEditable && it.text?.toString() == value }
    }
}

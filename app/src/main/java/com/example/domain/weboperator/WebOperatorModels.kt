package com.example.domain.weboperator

import java.util.UUID

enum class AutonomyLevel(val label: String, val description: String) {
    OBSERVE(
        label = "Observe",
        description = "Read & research pages only. No clicks, typing, uploads, or generation."
    ),
    ASSISTED(
        label = "Assisted",
        description = "Operate browser controls; asks owner before login submit, file upload, or terms."
    ),
    AUTONOMOUS_FREE(
        label = "Autonomous ($0)",
        description = "Complete permitted $0 video creation & download tasks; YouTube publishing still requires owner approval."
    );

    companion object {
        fun fromString(raw: String?): AutonomyLevel {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ASSISTED
        }
    }
}

data class BrowserTabState(
    val tabId: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "https://duckduckgo.com",
    val isLoading: Boolean = false,
    val progressPercent: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val lastScreenshotPath: String = "",
    val lastUpdatedAt: Long = System.currentTimeMillis()
)

data class ElementBounds(
    val left: Int = 0,
    val top: Int = 0,
    val width: Int = 0,
    val height: Int = 0
) {
    fun centerX(): Int = left + (width / 2)
    fun centerY(): Int = top + (height / 2)
}

data class ScreenElementNode(
    val id: String,
    val role: String, // button, input, menu, file_upload, download, dialog, error_banner, progress, link, text_ocr
    val tag: String = "",
    val text: String = "",
    val contentDesc: String = "",
    val inputType: String = "",
    val cssSelector: String = "",
    val bounds: ElementBounds = ElementBounds(),
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isFileUpload: Boolean = false,
    val isDownloadControl: Boolean = false,
    val isVisible: Boolean = true,
    val source: String = "DOM" // DOM or OCR
)

enum class ExtractionSource {
    DOM_ONLY,
    OCR_FALLBACK,
    DOM_AND_OCR,
    DOM_AND_A11Y,
    DOM_OCR_AND_A11Y
}

data class ScreenUnderstandingSnapshot(
    val url: String,
    val domain: String,
    val title: String,
    val visibleText: String,
    val extractionSource: ExtractionSource,
    val elements: List<ScreenElementNode>,
    val buttons: List<ScreenElementNode>,
    val textInputs: List<ScreenElementNode>,
    val menus: List<ScreenElementNode>,
    val uploadControls: List<ScreenElementNode>,
    val downloadControls: List<ScreenElementNode>,
    val progressIndicators: List<String>,
    val errorBanners: List<String>,
    val dialogs: List<String>,
    val captchaDetected: Boolean = false,
    val paywallDetected: Boolean = false,
    val loginPromptDetected: Boolean = false,
    val injectionSignalsDetected: List<String> = emptyList(),
    val screenshotPath: String = "",
    val screenshotHash: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

sealed class WebActionCommand {
    abstract val actionName: String

    data class Click(
        val selectorOrLabel: String,
        val xPx: Float = -1f,
        val yPx: Float = -1f
    ) : WebActionCommand() {
        override val actionName: String = "click"
    }

    data class DoubleClick(
        val selectorOrLabel: String,
        val xPx: Float = -1f,
        val yPx: Float = -1f
    ) : WebActionCommand() {
        override val actionName: String = "double_click"
    }

    data class TypeText(
        val selectorOrLabel: String,
        val text: String,
        val clearFirst: Boolean = true,
        val isSensitiveCredential: Boolean = false
    ) : WebActionCommand() {
        override val actionName: String = "type_text"
    }

    data class PressKey(
        val key: String, // Enter, Tab, Escape, Backspace, ArrowDown
        val selectorOrLabel: String = ""
    ) : WebActionCommand() {
        override val actionName: String = "press_key"
    }

    data class Swipe(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val durationMs: Long = 320L
    ) : WebActionCommand() {
        override val actionName: String = "swipe"
    }

    data class Scroll(
        val deltaX: Int = 0,
        val deltaY: Int = 480
    ) : WebActionCommand() {
        override val actionName: String = "scroll"
    }

    data class DragAndDrop(
        val sourceSelector: String,
        val targetSelector: String,
        val startX: Float = -1f,
        val startY: Float = -1f,
        val endX: Float = -1f,
        val endY: Float = -1f
    ) : WebActionCommand() {
        override val actionName: String = "drag_and_drop"
    }

    data class SelectFile(
        val selectorOrLabel: String,
        val localFilePath: String
    ) : WebActionCommand() {
        override val actionName: String = "select_file"
    }

    data class FillForm(
        val fields: Map<String, String>,
        val submitSelector: String = "",
        val containsLoginOrTerms: Boolean = false
    ) : WebActionCommand() {
        override val actionName: String = "fill_form"
    }

    data class Navigate(
        val urlOrSearchQuery: String
    ) : WebActionCommand() {
        override val actionName: String = "navigate"
    }

    data class WaitForLoad(
        val timeoutMs: Long = 15_000L,
        val expectedSelectorOrText: String = ""
    ) : WebActionCommand() {
        override val actionName: String = "wait_for_load"
    }

    data class VerifyScreenshot(
        val reason: String,
        val previousHash: String = ""
    ) : WebActionCommand() {
        override val actionName: String = "verify_screenshot"
    }
}

enum class PolicyDecision {
    ALLOWED,
    NEEDS_USER_APPROVAL,
    BLOCKED_INJECTION,
    BLOCKED_CAPTCHA,
    BLOCKED_PAYWALL,
    BLOCKED_SPEND,
    BLOCKED_OBSERVE_ONLY,
    BLOCKED_SECRET_ACCESS,
    BLOCKED_FAKE_ACCOUNT,
    BLOCKED_AUTO_PUBLISH
}

data class PolicyEvaluationResult(
    val decision: PolicyDecision,
    val allowed: Boolean,
    val reason: String,
    val detectedRisks: List<String> = emptyList()
)

data class ActionExecutionResult(
    val command: WebActionCommand,
    val success: Boolean,
    val policyDecision: PolicyDecision,
    val jsScriptExecuted: String = "",
    val verifiedChanged: Boolean = false,
    val message: String = "",
    val screenshotPath: String = "",
    val postSnapshot: ScreenUnderstandingSnapshot? = null
)

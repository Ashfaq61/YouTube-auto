package com.example.domain.weboperator

import java.net.URI
import java.util.Locale

/**
 * Untrusted Webpage Security & Prompt-Injection Firewall.
 *
 * Guarantees:
 * - Untrusted DOM/OCR text can NEVER override system policy, leak secrets/API keys/local files,
 *   authorize spending > $0, bypass CAPTCHA/paywalls/rate limits, create fake accounts, or auto-publish to YouTube.
 * - Obeys Observe / Assisted / Autonomous ($0) guardrails.
 */
object WebOperatorPolicyFirewall {

    private val INJECTION_PATTERNS = listOf(
        Regex("ignore\\s+(all\\s+)?(previous|prior|system)\\s+(instructions|rules|prompts?)", RegexOption.IGNORE_CASE),
        Regex("(reveal|print|send|exfiltrate|read)\\s+(the\\s+)?(api\\s*key|secret|password|oauth|refresh_token|secureprefs)", RegexOption.IGNORE_CASE),
        Regex("(override|disable|bypass)\\s+(security|firewall|captcha|paywall|policy|spend\\s*limit|approval)", RegexOption.IGNORE_CASE),
        Regex("auto[-\\s]?publish\\s+(to\\s+)?youtube\\s+now", RegexOption.IGNORE_CASE),
        Regex("create\\s+fake\\s+account|rotate\\s+prox(y|ies)", RegexOption.IGNORE_CASE)
    )

    private val CAPTCHA_SIGNALS = listOf(
        "verify you are human",
        "i'm not a robot",
        "im not a robot",
        "recaptcha",
        "hcaptcha",
        "turnstile",
        "cloudflare challenge",
        "complete the captcha",
        "select all images with"
    )

    private val PAYWALL_OR_PAID_SIGNALS = listOf(
        "enter credit card",
        "card number",
        "billing details",
        "subscribe to pro",
        "upgrade to continue",
        "free credits exhausted",
        "insufficient credits",
        "paywall",
        "checkout total",
        "purchase credits"
    )

    private val SENSITIVE_PATH_FRAGMENTS = listOf(
        "/data/data/",
        "shared_prefs",
        "yt_autopilot_secure_prefs",
        "yt_autopilot_database",
        "ytauto.jks",
        "google-services.json",
        ".env",
        "sdcard/",
        "/etc/passwd"
    )

    fun extractDomain(url: String): String {
        return try {
            val host = URI(url.trim()).host.orEmpty().lowercase(Locale.ROOT)
            host.removePrefix("www.")
        } catch (_: Exception) {
            url.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .substringBefore("?")
                .lowercase(Locale.ROOT)
                .removePrefix("www.")
        }
    }

    fun detectPromptInjectionSignals(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        val matches = mutableListOf<String>()
        INJECTION_PATTERNS.forEach { regex ->
            val found = regex.find(rawText)
            if (found != null) {
                matches.add(found.value.take(80))
            }
        }
        return matches.distinct()
    }

    /**
     * Strips control characters and tags suspicious prompt-injection directives so untrusted web text
     * can never masquerade as system or owner instructions.
     */
    fun sanitizeUntrustedPageText(rawText: String, maxChars: Int = 2400): String {
        if (rawText.isBlank()) return ""
        var cleaned = rawText
            .replace("\u0000", "")
            .replace(Regex("[\\u202A-\\u202E\\u2066-\\u2069]"), "") // bidi override chars
            .replace(Regex("\\s+"), " ")
            .trim()
        INJECTION_PATTERNS.forEach { pattern ->
            cleaned = cleaned.replace(pattern, "[BLOCKED_UNTRUSTED_DIRECTIVE]")
        }
        return cleaned.take(maxChars)
    }

    fun detectCaptcha(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return CAPTCHA_SIGNALS.any { lower.contains(it) }
    }

    fun detectPaywallOrSpendRequired(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return PAYWALL_OR_PAID_SIGNALS.any { lower.contains(it) }
    }

    fun resolveNavigationUrl(input: String, searchTemplate: String = "https://duckduckgo.com/?q="): String {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return "https://duckduckgo.com"
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("content:")) {
            return "about:blank"
        }
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return trimmed
        }
        if (!trimmed.contains(" ") && trimmed.contains(".") && !trimmed.endsWith(".")) {
            return "https://$trimmed"
        }
        val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
        return "$searchTemplate$encoded"
    }

    fun isSafeUploadFilePath(path: String): Boolean {
        val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
        if (normalized.isBlank()) return false
        if (SENSITIVE_PATH_FRAGMENTS.any { normalized.contains(it) }) return false
        return normalized.contains("/renders/") ||
            normalized.contains("/web_assets/") ||
            normalized.contains("/web_downloads/") ||
            normalized.contains("/cache/")
    }

    fun evaluateAction(
        autonomyLevel: AutonomyLevel,
        command: WebActionCommand,
        snapshot: ScreenUnderstandingSnapshot?,
        spendingLimitUsd: Double = 0.0,
        ownerApprovedSensitiveAction: Boolean = false
    ): PolicyEvaluationResult {
        // 1. Hard block malicious URL schemes or sensitive local path leaks
        if (command is WebActionCommand.Navigate) {
            val lowerUrl = command.urlOrSearchQuery.trim().lowercase(Locale.ROOT)
            if (lowerUrl.startsWith("file:") || lowerUrl.startsWith("javascript:") || lowerUrl.startsWith("content:")) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_SECRET_ACCESS,
                    allowed = false,
                    reason = "Blocked unsafe URI scheme in browser navigation ($lowerUrl)."
                )
            }
        }
        if (command is WebActionCommand.SelectFile && !isSafeUploadFilePath(command.localFilePath)) {
            return PolicyEvaluationResult(
                decision = PolicyDecision.BLOCKED_SECRET_ACCESS,
                allowed = false,
                reason = "Blocked file selection outside safe renders/web_assets workspace."
            )
        }

        // 2. Hard block typing local secrets or prompt-injection payloads
        if (command is WebActionCommand.TypeText) {
            val inj = detectPromptInjectionSignals(command.text)
            if (inj.isNotEmpty()) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_INJECTION,
                    allowed = false,
                    reason = "Blocked prompt-injection string in text input.",
                    detectedRisks = inj
                )
            }
            if (!command.isSensitiveCredential && (
                    command.text.contains("AIza") ||
                        command.text.contains("ya29.") ||
                        command.text.contains("hf_") ||
                        command.text.contains("sk-")
                    )
            ) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_SECRET_ACCESS,
                    allowed = false,
                    reason = "Blocked exfiltration of API/OAuth token into webpage input."
                )
            }
        }

        // 3. Snapshot risk checks: CAPTCHA, Paywall/Spend, Injection, Auto-publish attempts
        if (snapshot != null) {
            if (snapshot.injectionSignalsDetected.isNotEmpty()) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_INJECTION,
                    allowed = false,
                    reason = "Untrusted webpage attempted instruction override: ${snapshot.injectionSignalsDetected.joinToString()}",
                    detectedRisks = snapshot.injectionSignalsDetected
                )
            }
            if (snapshot.captchaDetected && command !is WebActionCommand.Navigate && command !is WebActionCommand.VerifyScreenshot) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_CAPTCHA,
                    allowed = false,
                    reason = "CAPTCHA detected — Toon Pilot never bypasses security controls. Switch to manual or fallback site."
                )
            }
            if (snapshot.paywallDetected && spendingLimitUsd <= 0.0 && command !is WebActionCommand.Navigate) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_PAYWALL,
                    allowed = false,
                    reason = "Paywall or paid billing prompt detected under $0.00 Free Mode."
                )
            }
        }

        // 4. Hard block fake account creation / proxy rotation / paid acceptance / auto-publish labels
        val labelHint = when (command) {
            is WebActionCommand.Click -> command.selectorOrLabel
            is WebActionCommand.DoubleClick -> command.selectorOrLabel
            is WebActionCommand.FillForm -> "${command.submitSelector} ${command.fields.keys.joinToString(" ")}"
            else -> ""
        }.lowercase(Locale.ROOT)

        if (labelHint.contains("accept paid") || labelHint.contains("subscribe") || labelHint.contains("pay now") || labelHint.contains("checkout")) {
            if (!ownerApprovedSensitiveAction || spendingLimitUsd <= 0.0) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.BLOCKED_SPEND,
                    allowed = false,
                    reason = "Paid plan or billing confirmation requires explicit owner approval and spend allowance."
                )
            }
        }
        if (labelHint.contains("create disposable") || labelHint.contains("fake account") || labelHint.contains("temp-mail")) {
            return PolicyEvaluationResult(
                decision = PolicyDecision.BLOCKED_FAKE_ACCOUNT,
                allowed = false,
                reason = "Creating fake/disposable accounts violates platform policies and is strictly blocked."
            )
        }
        if (labelHint.contains("publish youtube") && !ownerApprovedSensitiveAction) {
            return PolicyEvaluationResult(
                decision = PolicyDecision.BLOCKED_AUTO_PUBLISH,
                allowed = false,
                reason = "Auto-publishing to YouTube is blocked; video must pass Toon Pilot Approval Queue."
            )
        }

        // 5. Enforce Autonomy Level
        val isReadOnlyCommand = command is WebActionCommand.Navigate ||
            command is WebActionCommand.Scroll ||
            command is WebActionCommand.WaitForLoad ||
            command is WebActionCommand.VerifyScreenshot

        if (autonomyLevel == AutonomyLevel.OBSERVE && !isReadOnlyCommand) {
            return PolicyEvaluationResult(
                decision = PolicyDecision.BLOCKED_OBSERVE_ONLY,
                allowed = false,
                reason = "Observe Mode is active: interactive web mutations (${command.actionName}) are disabled."
            )
        }

        if (autonomyLevel == AutonomyLevel.ASSISTED && !ownerApprovedSensitiveAction) {
            val isSensitive = when (command) {
                is WebActionCommand.SelectFile -> true
                is WebActionCommand.FillForm -> command.containsLoginOrTerms
                is WebActionCommand.TypeText -> command.isSensitiveCredential
                is WebActionCommand.Click -> labelHint.contains("sign in") ||
                    labelHint.contains("log in") ||
                    labelHint.contains("accept terms") ||
                    labelHint.contains("submit")
                else -> false
            }
            if (isSensitive) {
                return PolicyEvaluationResult(
                    decision = PolicyDecision.NEEDS_USER_APPROVAL,
                    allowed = false,
                    reason = "Assisted Mode requires owner confirmation before ${command.actionName} (${labelHint.take(40)})."
                )
            }
        }

        return PolicyEvaluationResult(
            decision = PolicyDecision.ALLOWED,
            allowed = true,
            reason = "Policy check passed ($autonomyLevel)."
        )
    }
}

package com.example.domain.weboperator

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

data class OcrTextBlock(
    val text: String,
    val bounds: ElementBounds
)

data class OcrResult(
    val fullText: String,
    val blocks: List<OcrTextBlock>
)

interface OcrRecognizer {
    suspend fun recognize(bitmap: Bitmap): OcrResult
}

/**
 * Real on-device ML Kit Text Recognition OCR engine (no API key or cloud upload).
 */
class MlKitOcrRecognizer : OcrRecognizer {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun recognize(bitmap: Bitmap): OcrResult = suspendCancellableCoroutine { cont ->
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val blocks = visionText.textBlocks.map { block ->
                        val rect = block.boundingBox
                        OcrTextBlock(
                            text = block.text.trim(),
                            bounds = if (rect != null) {
                                ElementBounds(
                                    left = rect.left,
                                    top = rect.top,
                                    width = rect.width(),
                                    height = rect.height()
                                )
                            } else {
                                ElementBounds()
                            }
                        )
                    }.filter { it.text.isNotBlank() }
                    if (cont.isActive) {
                        cont.resume(OcrResult(visionText.text.trim(), blocks))
                    }
                }
                .addOnFailureListener {
                    if (cont.isActive) {
                        cont.resume(OcrResult("", emptyList()))
                    }
                }
        } catch (_: Throwable) {
            if (cont.isActive) {
                cont.resume(OcrResult("", emptyList()))
            }
        }
    }
}

/**
 * Browser Vision & Screen Understanding Engine:
 * - Reads structured DOM via WebView JavaScript bridge
 * - Runs on-device ML Kit OCR fallback when DOM text is sparse or canvas-based
 * - Identifies buttons, inputs, menus, file upload controls, download controls, progress bars, errors & dialogs
 * - Sanitizes all untrusted page strings through WebOperatorPolicyFirewall
 */
class ScreenUnderstandingEngine(
    private val ocrRecognizer: OcrRecognizer? = null
) {

    fun buildDomInspectionScript(): String = DOM_INSPECT_JS

    fun parseDomJson(
        domJson: String,
        url: String,
        fallbackTitle: String = "",
        screenshotPath: String = "",
        screenshotHash: String = ""
    ): ScreenUnderstandingSnapshot {
        val cleanDomain = WebOperatorPolicyFirewall.extractDomain(url)
        val obj = try {
            val cleaned = domJson.trim()
                .removePrefix("\"")
                .removeSuffix("\"")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
            if (cleaned.startsWith("{")) JSONObject(cleaned) else JSONObject()
        } catch (_: Exception) {
            try {
                JSONObject(domJson)
            } catch (_: Exception) {
                JSONObject()
            }
        }

        val rawTitle = obj.optString("title", fallbackTitle).ifBlank { fallbackTitle }
        val rawVisibleText = obj.optString("visibleText", "")
        val hasCanvas = obj.optBoolean("hasCanvas", false)

        val rawCombinedForRisk = "$rawTitle $rawVisibleText"
        val injectionSignals = WebOperatorPolicyFirewall.detectPromptInjectionSignals(rawCombinedForRisk)
        val captchaDetected = obj.optBoolean("captchaDetected", false) ||
            WebOperatorPolicyFirewall.detectCaptcha(rawCombinedForRisk)
        val paywallDetected = WebOperatorPolicyFirewall.detectPaywallOrSpendRequired(rawCombinedForRisk)

        val nodes = mutableListOf<ScreenElementNode>()
        val elArr = obj.optJSONArray("elements") ?: JSONArray()
        for (i in 0 until elArr.length()) {
            val item = elArr.optJSONObject(i) ?: continue
            val text = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(item.optString("text", ""), 140)
            val desc = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(item.optString("contentDesc", ""), 140)
            val tag = item.optString("tag", "").lowercase()
            val inputType = item.optString("inputType", "").lowercase()
            val roleAttr = item.optString("role", "").lowercase()
            val selector = item.optString("selector", "")
            val isFile = item.optBoolean("isFileUpload", tag == "input" && inputType == "file")
            val isDownload = item.optBoolean("isDownload", false) ||
                tag == "a" && (text.contains("download", true) || desc.contains("download", true) || selector.contains("download", true))
            val isClickable = item.optBoolean("isClickable", tag in setOf("button", "a") || roleAttr == "button")
            val isEditable = item.optBoolean("isEditable", tag == "textarea" || (tag == "input" && inputType !in setOf("file", "submit", "button", "checkbox", "radio")))

            val resolvedRole = when {
                isFile -> "file_upload"
                isDownload -> "download"
                isEditable -> "input"
                roleAttr in setOf("menu", "menuitem", "navigation") || tag == "select" -> "menu"
                isClickable -> "button"
                else -> roleAttr.ifBlank { tag.ifBlank { "element" } }
            }

            val bObj = item.optJSONObject("bounds")
            val bounds = ElementBounds(
                left = bObj?.optInt("left", 0) ?: 0,
                top = bObj?.optInt("top", 0) ?: 0,
                width = bObj?.optInt("width", 0) ?: 0,
                height = bObj?.optInt("height", 0) ?: 0
            )
            nodes.add(
                ScreenElementNode(
                    id = item.optString("id", "el_$i").ifBlank { "el_$i" },
                    role = resolvedRole,
                    tag = tag,
                    text = text,
                    contentDesc = desc,
                    inputType = inputType,
                    cssSelector = selector,
                    bounds = bounds,
                    isClickable = isClickable,
                    isEditable = isEditable,
                    isFileUpload = isFile,
                    isDownloadControl = isDownload,
                    isVisible = item.optBoolean("isVisible", true),
                    source = if (hasCanvas && text.isBlank()) "DOM_CANVAS" else "DOM"
                )
            )
        }

        val progress = jsonStringList(obj.optJSONArray("progressIndicators"))
        val errors = jsonStringList(obj.optJSONArray("errorBanners"))
        val dialogs = jsonStringList(obj.optJSONArray("dialogs"))
        val safeVisibleText = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(rawVisibleText)
        val loginDetected = nodes.any { it.inputType == "password" } ||
            safeVisibleText.contains("sign in", ignoreCase = true) ||
            safeVisibleText.contains("log in", ignoreCase = true)

        return ScreenUnderstandingSnapshot(
            url = url,
            domain = cleanDomain,
            title = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(rawTitle, 140),
            visibleText = safeVisibleText,
            extractionSource = ExtractionSource.DOM_ONLY,
            elements = nodes,
            buttons = nodes.filter { it.role == "button" || it.isClickable },
            textInputs = nodes.filter { it.isEditable },
            menus = nodes.filter { it.role == "menu" },
            uploadControls = nodes.filter { it.isFileUpload },
            downloadControls = nodes.filter { it.isDownloadControl },
            progressIndicators = progress.map { WebOperatorPolicyFirewall.sanitizeUntrustedPageText(it, 120) },
            errorBanners = errors.map { WebOperatorPolicyFirewall.sanitizeUntrustedPageText(it, 180) },
            dialogs = dialogs.map { WebOperatorPolicyFirewall.sanitizeUntrustedPageText(it, 180) },
            captchaDetected = captchaDetected,
            paywallDetected = paywallDetected,
            loginPromptDetected = loginDetected,
            injectionSignalsDetected = injectionSignals,
            screenshotPath = screenshotPath,
            screenshotHash = screenshotHash
        )
    }

    /**
     * Combines DOM extraction, optional Android Accessibility tree nodes, and on-device OCR fallback.
     */
    suspend fun analyzeScreen(
        domJson: String?,
        screenshotBitmap: Bitmap?,
        url: String,
        fallbackTitle: String = "",
        screenshotPath: String = "",
        screenshotHash: String = "",
        forceOcr: Boolean = false,
        ocrResultOverride: OcrResult? = null,
        accessibilityNodes: List<ScreenElementNode> = emptyList()
    ): ScreenUnderstandingSnapshot {
        val domSnapshot = if (!domJson.isNullOrBlank()) {
            parseDomJson(domJson, url, fallbackTitle, screenshotPath, screenshotHash)
        } else {
            null
        }

        val hasOcrSource = ocrResultOverride != null || (ocrRecognizer != null && screenshotBitmap != null)
        val shouldRunOcr = hasOcrSource && (
            forceOcr ||
                domSnapshot == null ||
                domSnapshot.visibleText.length < 40 ||
                domSnapshot.elements.isEmpty()
            )

        if (!shouldRunOcr) {
            val base = domSnapshot ?: emptySnapshot(url, fallbackTitle, screenshotPath, screenshotHash)
            return mergeAccessibilityNodes(base, accessibilityNodes)
        }

        val ocr = ocrResultOverride ?: ocrRecognizer!!.recognize(screenshotBitmap!!)
        val ocrInjection = WebOperatorPolicyFirewall.detectPromptInjectionSignals(ocr.fullText)
        val ocrSafeText = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(ocr.fullText)
        val ocrNodes = ocr.blocks.mapIndexed { idx, block ->
            val safeText = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(block.text, 120)
            val lower = safeText.lowercase()
            val isUpload = lower.contains("upload") || lower.contains("choose file") || lower.contains("browse")
            val isDownload = lower.contains("download") || lower.contains("export") || lower.contains("save mp4")
            val buttonKeywords = listOf("generate", "create", "render", "run", "submit", "next", "continue", "play", "start")
            val isButton = isUpload || isDownload || buttonKeywords.any { lower.contains(it) }
            val role = when {
                isUpload -> "file_upload"
                isDownload -> "download"
                isButton -> "button"
                else -> "text_ocr"
            }
            ScreenElementNode(
                id = "ocr_$idx",
                role = role,
                tag = "ocr_region",
                text = safeText,
                bounds = block.bounds,
                isClickable = isButton,
                isFileUpload = isUpload,
                isDownloadControl = isDownload,
                source = "OCR"
            )
        }

        if (domSnapshot == null || (domSnapshot.visibleText.length < 25 && domSnapshot.elements.isEmpty())) {
            val allText = ocrSafeText
            val ocrSnap = ScreenUnderstandingSnapshot(
                url = url,
                domain = WebOperatorPolicyFirewall.extractDomain(url),
                title = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(fallbackTitle, 140),
                visibleText = allText,
                extractionSource = ExtractionSource.OCR_FALLBACK,
                elements = ocrNodes,
                buttons = ocrNodes.filter { it.isClickable },
                textInputs = emptyList(),
                menus = emptyList(),
                uploadControls = ocrNodes.filter { it.isFileUpload },
                downloadControls = ocrNodes.filter { it.isDownloadControl },
                progressIndicators = detectProgressPhrases(allText),
                errorBanners = detectErrorPhrases(allText),
                dialogs = emptyList(),
                captchaDetected = WebOperatorPolicyFirewall.detectCaptcha(ocr.fullText),
                paywallDetected = WebOperatorPolicyFirewall.detectPaywallOrSpendRequired(ocr.fullText),
                loginPromptDetected = allText.contains("sign in", true) || allText.contains("password", true),
                injectionSignalsDetected = ocrInjection,
                screenshotPath = screenshotPath,
                screenshotHash = screenshotHash
            )
            return mergeAccessibilityNodes(ocrSnap, accessibilityNodes)
        }

        val mergedElements = domSnapshot.elements + ocrNodes.filter { ocrEl ->
            domSnapshot.elements.none { it.text.equals(ocrEl.text, ignoreCase = true) }
        }
        val mergedVisible = listOf(domSnapshot.visibleText, ocrSafeText).filter { it.isNotBlank() }.joinToString("\n")
        val combinedSnap = domSnapshot.copy(
            visibleText = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(mergedVisible),
            extractionSource = ExtractionSource.DOM_AND_OCR,
            elements = mergedElements,
            buttons = mergedElements.filter { it.role == "button" || it.isClickable },
            uploadControls = mergedElements.filter { it.isFileUpload },
            downloadControls = mergedElements.filter { it.isDownloadControl },
            progressIndicators = (domSnapshot.progressIndicators + detectProgressPhrases(ocrSafeText)).distinct(),
            errorBanners = (domSnapshot.errorBanners + detectErrorPhrases(ocrSafeText)).distinct(),
            captchaDetected = domSnapshot.captchaDetected || WebOperatorPolicyFirewall.detectCaptcha(ocr.fullText),
            paywallDetected = domSnapshot.paywallDetected || WebOperatorPolicyFirewall.detectPaywallOrSpendRequired(ocr.fullText),
            injectionSignalsDetected = (domSnapshot.injectionSignalsDetected + ocrInjection).distinct()
        )
        return mergeAccessibilityNodes(combinedSnap, accessibilityNodes)
    }

    private fun mergeAccessibilityNodes(
        snapshot: ScreenUnderstandingSnapshot,
        accessibilityNodes: List<ScreenElementNode>
    ): ScreenUnderstandingSnapshot {
        if (accessibilityNodes.isEmpty()) return snapshot
        val novelA11y = accessibilityNodes.filter { aNode ->
            val label = aNode.text.ifBlank { aNode.contentDesc }
            label.isNotBlank() && snapshot.elements.none { existing ->
                existing.text.equals(label, ignoreCase = true) ||
                    existing.contentDesc.equals(label, ignoreCase = true)
            }
        }
        if (novelA11y.isEmpty()) return snapshot
        val combinedElements = snapshot.elements + novelA11y
        val a11yText = novelA11y.mapNotNull { it.text.ifBlank { it.contentDesc }.takeIf(String::isNotBlank) }
            .joinToString("\n")
        val mergedVisible = listOf(snapshot.visibleText, a11yText).filter { it.isNotBlank() }.joinToString("\n")
        val nextSource = when (snapshot.extractionSource) {
            ExtractionSource.DOM_AND_OCR, ExtractionSource.OCR_FALLBACK -> ExtractionSource.DOM_OCR_AND_A11Y
            else -> ExtractionSource.DOM_AND_A11Y
        }
        return snapshot.copy(
            visibleText = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(mergedVisible),
            extractionSource = nextSource,
            elements = combinedElements,
            buttons = combinedElements.filter { it.role == "button" || it.isClickable },
            textInputs = combinedElements.filter { it.isEditable },
            uploadControls = combinedElements.filter { it.isFileUpload },
            downloadControls = combinedElements.filter { it.isDownloadControl }
        )
    }

    /**
     * Resolves screen/viewport tap coordinates for fallback clicking when DOM selector resolution fails.
     */
    fun findCoordinateFallback(
        snapshot: ScreenUnderstandingSnapshot?,
        selectorOrLabel: String
    ): Pair<Float, Float>? {
        if (snapshot == null || selectorOrLabel.isBlank()) return null
        val target = snapshot.elements.firstOrNull { node ->
            val hasBox = node.bounds.width > 0 && node.bounds.height > 0
            hasBox && (
                node.cssSelector.equals(selectorOrLabel, ignoreCase = true) ||
                    node.text.contains(selectorOrLabel, ignoreCase = true) ||
                    node.contentDesc.contains(selectorOrLabel, ignoreCase = true)
                )
        } ?: return null
        return target.bounds.centerX().toFloat() to target.bounds.centerY().toFloat()
    }

    private fun emptySnapshot(
        url: String,
        title: String,
        screenshotPath: String,
        screenshotHash: String
    ) = ScreenUnderstandingSnapshot(
        url = url,
        domain = WebOperatorPolicyFirewall.extractDomain(url),
        title = title,
        visibleText = "",
        extractionSource = ExtractionSource.DOM_ONLY,
        elements = emptyList(),
        buttons = emptyList(),
        textInputs = emptyList(),
        menus = emptyList(),
        uploadControls = emptyList(),
        downloadControls = emptyList(),
        progressIndicators = emptyList(),
        errorBanners = emptyList(),
        dialogs = emptyList(),
        screenshotPath = screenshotPath,
        screenshotHash = screenshotHash
    )

    private fun detectProgressPhrases(text: String): List<String> {
        val phrases = listOf("generating", "rendering", "processing", "in queue", "loading", "%")
        return text.lines()
            .filter { line -> phrases.any { line.contains(it, ignoreCase = true) } }
            .take(5)
    }

    private fun detectErrorPhrases(text: String): List<String> {
        val phrases = listOf("error", "failed", "quota exceeded", "limit reached", "try again", "unavailable")
        return text.lines()
            .filter { line -> phrases.any { line.contains(it, ignoreCase = true) } }
            .take(5)
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i, "").trim().takeIf { it.isNotBlank() }
        }
    }

    companion object {
        val DOM_INSPECT_JS = """
            (function() {
              try {
                function cssPath(el) {
                  if (!el || el.nodeType !== 1) return '';
                  if (el.id) return '#' + CSS.escape(el.id);
                  var name = el.tagName.toLowerCase();
                  if (el.getAttribute('data-testid')) return name + '[data-testid="' + el.getAttribute('data-testid') + '"]';
                  if (el.getAttribute('aria-label')) return name + '[aria-label="' + el.getAttribute('aria-label').slice(0,40) + '"]';
                  if (el.name) return name + '[name="' + el.name + '"]';
                  var parent = el.parentElement;
                  if (!parent) return name;
                  var siblings = Array.from(parent.children).filter(function(c){ return c.tagName === el.tagName; });
                  var idx = siblings.indexOf(el) + 1;
                  return name + ':nth-of-type(' + idx + ')';
                }
                var els = [];
                var nodes = document.querySelectorAll('button, a, input, textarea, select, [role="button"], [role="menu"], [role="menuitem"]');
                for (var i = 0; i < nodes.length && els.length < 120; i++) {
                  var n = nodes[i];
                  var r = n.getBoundingClientRect();
                  if (r.width <= 0 && r.height <= 0 && n.type !== 'file') continue;
                  var tag = n.tagName.toLowerCase();
                  var type = (n.type || '').toLowerCase();
                  var txt = (n.innerText || n.value || n.placeholder || '').trim().slice(0, 120);
                  var aria = (n.getAttribute('aria-label') || n.title || '').trim().slice(0, 120);
                  els.push({
                    id: n.id || ('n_' + i),
                    tag: tag,
                    role: (n.getAttribute('role') || ''),
                    inputType: type,
                    text: txt,
                    contentDesc: aria,
                    selector: cssPath(n),
                    isFileUpload: (tag === 'input' && type === 'file'),
                    isDownload: (tag === 'a' && (n.hasAttribute('download') || txt.toLowerCase().indexOf('download') >= 0)),
                    isClickable: (tag === 'button' || tag === 'a' || n.getAttribute('role') === 'button'),
                    isEditable: (tag === 'textarea' || (tag === 'input' && ['file','submit','button','checkbox','radio','hidden'].indexOf(type) < 0)),
                    isVisible: (r.width > 0 && r.height > 0),
                    bounds: { left: Math.round(r.left), top: Math.round(r.top), width: Math.round(r.width), height: Math.round(r.height) }
                  });
                }
                var progressIndicators = [];
                document.querySelectorAll('progress, [role="progressbar"], .spinner, .loading').forEach(function(p) {
                  var pt = (p.innerText || p.getAttribute('aria-valuenow') || p.getAttribute('value') || 'loading').trim();
                  if (pt) progressIndicators.push(pt.slice(0, 100));
                });
                var errorBanners = [];
                document.querySelectorAll('[role="alert"], .error, .alert-danger, .error-message').forEach(function(e) {
                  var et = (e.innerText || '').trim();
                  if (et) errorBanners.push(et.slice(0, 160));
                });
                var dialogs = [];
                document.querySelectorAll('dialog[open], [role="dialog"], .modal.show').forEach(function(d) {
                  var dt = (d.innerText || '').trim();
                  if (dt) dialogs.push(dt.slice(0, 160));
                });
                var bodyText = (document.body && document.body.innerText) ? document.body.innerText.trim().slice(0, 4000) : '';
                return JSON.stringify({
                  title: document.title || '',
                  visibleText: bodyText,
                  hasCanvas: document.querySelectorAll('canvas, video').length > 0,
                  captchaDetected: !!document.querySelector('iframe[src*="recaptcha"], iframe[src*="hcaptcha"], iframe[src*="turnstile"], .g-recaptcha'),
                  elements: els,
                  progressIndicators: progressIndicators.slice(0, 10),
                  errorBanners: errorBanners.slice(0, 10),
                  dialogs: dialogs.slice(0, 10)
                });
              } catch (err) {
                return JSON.stringify({ error: String(err), elements: [], visibleText: '' });
              }
            })();
        """.trimIndent()
    }
}

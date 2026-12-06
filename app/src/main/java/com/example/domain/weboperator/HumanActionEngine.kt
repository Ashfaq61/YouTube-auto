package com.example.domain.weboperator

import org.json.JSONObject

/**
 * Playwright-style Human Browser Action Engine.
 *
 * Translates structured WebActionCommand objects into:
 * 1. Canonical Playwright-compatible JSON command payloads
 * 2. Safe escaped WebView JavaScript dispatch scripts (clicks, typing, keyboard keys, scroll, drag-and-drop, form fill)
 * 3. Human-like Android touch/swipe trajectory parameters
 * 4. Post-action visual/DOM verification comparing before/after snapshots and screenshot hashes
 */
class HumanActionEngine {

    fun toPlaywrightJson(command: WebActionCommand): String {
        val obj = JSONObject().put("action", command.actionName)
        when (command) {
            is WebActionCommand.Click -> {
                obj.put("selector", command.selectorOrLabel)
                obj.put("x", command.xPx.toDouble())
                obj.put("y", command.yPx.toDouble())
            }
            is WebActionCommand.DoubleClick -> {
                obj.put("selector", command.selectorOrLabel)
                obj.put("x", command.xPx.toDouble())
                obj.put("y", command.yPx.toDouble())
            }
            is WebActionCommand.TypeText -> {
                obj.put("selector", command.selectorOrLabel)
                obj.put("textLength", command.text.length)
                obj.put("clearFirst", command.clearFirst)
            }
            is WebActionCommand.PressKey -> {
                obj.put("key", command.key)
                obj.put("selector", command.selectorOrLabel)
            }
            is WebActionCommand.Swipe -> {
                obj.put("startX", command.startX.toDouble())
                obj.put("startY", command.startY.toDouble())
                obj.put("endX", command.endX.toDouble())
                obj.put("endY", command.endY.toDouble())
                obj.put("durationMs", command.durationMs)
            }
            is WebActionCommand.Scroll -> {
                obj.put("deltaX", command.deltaX)
                obj.put("deltaY", command.deltaY)
            }
            is WebActionCommand.DragAndDrop -> {
                obj.put("sourceSelector", command.sourceSelector)
                obj.put("targetSelector", command.targetSelector)
            }
            is WebActionCommand.SelectFile -> {
                obj.put("selector", command.selectorOrLabel)
                obj.put("fileName", command.localFilePath.substringAfterLast('/'))
            }
            is WebActionCommand.FillForm -> {
                obj.put("fieldCount", command.fields.size)
                obj.put("submitSelector", command.submitSelector)
            }
            is WebActionCommand.Navigate -> {
                obj.put("url", command.urlOrSearchQuery)
            }
            is WebActionCommand.WaitForLoad -> {
                obj.put("timeoutMs", command.timeoutMs)
                obj.put("expectedSelectorOrText", command.expectedSelectorOrText)
            }
            is WebActionCommand.VerifyScreenshot -> {
                obj.put("reason", command.reason)
            }
        }
        return obj.toString()
    }

    fun buildJsForCommand(command: WebActionCommand): String {
        return when (command) {
            is WebActionCommand.Click -> {
                val sel = JSONObject.quote(command.selectorOrLabel)
                val useCoords = command.xPx >= 0f && command.yPx >= 0f
                """
                (function() {
                  var target = null;
                  var q = $sel;
                  if (q) {
                    try { target = document.querySelector(q); } catch(e) {}
                    if (!target) {
                      var all = Array.from(document.querySelectorAll('button, a, [role="button"], input[type="submit"]'));
                      target = all.find(function(n){ return (n.innerText || n.value || n.getAttribute('aria-label') || '').toLowerCase().indexOf(q.toLowerCase()) >= 0; });
                    }
                  }
                  if (!target && $useCoords) {
                    target = document.elementFromPoint(${command.xPx}, ${command.yPx});
                  }
                  if (!target) return JSON.stringify({ ok: false, reason: 'target_not_found' });
                  target.scrollIntoView({ behavior: 'smooth', block: 'center' });
                  target.click();
                  return JSON.stringify({ ok: true, tag: target.tagName });
                })();
                """.trimIndent()
            }

            is WebActionCommand.DoubleClick -> {
                val sel = JSONObject.quote(command.selectorOrLabel)
                """
                (function() {
                  var target = null;
                  try { target = document.querySelector($sel); } catch(e) {}
                  if (!target && ${command.xPx >= 0f && command.yPx >= 0f}) {
                    target = document.elementFromPoint(${command.xPx}, ${command.yPx});
                  }
                  if (!target) return JSON.stringify({ ok: false, reason: 'target_not_found' });
                  target.dispatchEvent(new MouseEvent('dblclick', { bubbles: true, cancelable: true }));
                  return JSON.stringify({ ok: true });
                })();
                """.trimIndent()
            }

            is WebActionCommand.TypeText -> {
                val sel = JSONObject.quote(command.selectorOrLabel)
                val valStr = JSONObject.quote(command.text)
                """
                (function() {
                  var el = null;
                  var q = $sel;
                  if (q) {
                    try { el = document.querySelector(q); } catch(e) {}
                    if (!el) {
                      var inputs = Array.from(document.querySelectorAll('textarea, input'));
                      el = inputs.find(function(n){
                        var hint = (n.placeholder || n.name || n.getAttribute('aria-label') || '').toLowerCase();
                        return hint.indexOf(q.toLowerCase()) >= 0;
                      });
                    }
                  }
                  if (!el) el = document.querySelector('textarea, input[type="text"], input:not([type])');
                  if (!el) return JSON.stringify({ ok: false, reason: 'input_not_found' });
                  el.focus();
                  var proto = el.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                  var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                  var nextVal = ${if (command.clearFirst) valStr else "String(el.value || '') + " + valStr};
                  if (desc && desc.set) desc.set.call(el, nextVal); else el.value = nextVal;
                  el.dispatchEvent(new Event('input', { bubbles: true }));
                  el.dispatchEvent(new Event('change', { bubbles: true }));
                  return JSON.stringify({ ok: true, length: nextVal.length });
                })();
                """.trimIndent()
            }

            is WebActionCommand.PressKey -> {
                val keyQuoted = JSONObject.quote(command.key)
                val selQuoted = JSONObject.quote(command.selectorOrLabel)
                """
                (function() {
                  var el = ($selQuoted) ? (function(){ try { return document.querySelector($selQuoted); } catch(e){ return null; } })() : document.activeElement;
                  el = el || document.body;
                  el.dispatchEvent(new KeyboardEvent('keydown', { key: $keyQuoted, bubbles: true }));
                  el.dispatchEvent(new KeyboardEvent('keyup', { key: $keyQuoted, bubbles: true }));
                  return JSON.stringify({ ok: true, key: $keyQuoted });
                })();
                """.trimIndent()
            }

            is WebActionCommand.Scroll -> {
                """
                (function() {
                  var beforeY = window.scrollY;
                  window.scrollBy({ left: ${command.deltaX}, top: ${command.deltaY}, behavior: 'smooth' });
                  return JSON.stringify({ ok: true, fromY: beforeY, deltaY: ${command.deltaY} });
                })();
                """.trimIndent()
            }

            is WebActionCommand.DragAndDrop -> {
                val srcQ = JSONObject.quote(command.sourceSelector)
                val dstQ = JSONObject.quote(command.targetSelector)
                """
                (function() {
                  var src = document.querySelector($srcQ);
                  var dst = document.querySelector($dstQ);
                  if (!src || !dst) return JSON.stringify({ ok: false, reason: 'dnd_target_missing' });
                  var dt = new DataTransfer();
                  src.dispatchEvent(new DragEvent('dragstart', { bubbles: true, dataTransfer: dt }));
                  dst.dispatchEvent(new DragEvent('dragover', { bubbles: true, cancelable: true, dataTransfer: dt }));
                  dst.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: dt }));
                  src.dispatchEvent(new DragEvent('dragend', { bubbles: true, dataTransfer: dt }));
                  return JSON.stringify({ ok: true });
                })();
                """.trimIndent()
            }

            is WebActionCommand.FillForm -> {
                val fieldsJson = JSONObject(command.fields).toString()
                val submitQ = JSONObject.quote(command.submitSelector)
                """
                (function() {
                  var map = $fieldsJson;
                  var filled = 0;
                  Object.keys(map).forEach(function(k) {
                    var el = null;
                    try { el = document.querySelector(k); } catch(e) {}
                    if (!el) {
                      var inputs = Array.from(document.querySelectorAll('input, textarea, select'));
                      el = inputs.find(function(n){ return (n.name || n.id || n.placeholder || '').toLowerCase().indexOf(k.toLowerCase()) >= 0; });
                    }
                    if (el) {
                      el.value = map[k];
                      el.dispatchEvent(new Event('input', { bubbles: true }));
                      el.dispatchEvent(new Event('change', { bubbles: true }));
                      filled++;
                    }
                  });
                  if ($submitQ) {
                    var sub = document.querySelector($submitQ);
                    if (sub) sub.click();
                  }
                  return JSON.stringify({ ok: filled > 0, filled: filled });
                })();
                """.trimIndent()
            }

            else -> ""
        }
    }

    fun buildHumanSwipeWaypoints(command: WebActionCommand.Swipe, steps: Int = 6): List<Pair<Float, Float>> {
        val count = steps.coerceIn(2, 20)
        return (0..count).map { i ->
            val t = i.toFloat() / count.toFloat()
            // Ease-in-out cubic curve so gesture velocity mimics human touch rather than instantaneous jump
            val eased = if (t < 0.5f) 4f * t * t * t else 1f - Math.pow((-2f * t + 2f).toDouble(), 3.0).toFloat() / 2f
            val x = command.startX + (command.endX - command.startX) * eased
            val y = command.startY + (command.endY - command.startY) * eased
            x to y
        }
    }

    fun verifyActionOutcome(
        command: WebActionCommand,
        beforeSnapshot: ScreenUnderstandingSnapshot?,
        afterSnapshot: ScreenUnderstandingSnapshot
    ): Pair<Boolean, String> {
        if (afterSnapshot.captchaDetected) {
            return false to "Verification halted: CAPTCHA appeared after ${command.actionName}."
        }
        if (afterSnapshot.errorBanners.isNotEmpty()) {
            return false to "Error banner detected: ${afterSnapshot.errorBanners.first()}"
        }
        val screenshotChanged = beforeSnapshot != null &&
            beforeSnapshot.screenshotHash.isNotBlank() &&
            afterSnapshot.screenshotHash.isNotBlank() &&
            beforeSnapshot.screenshotHash != afterSnapshot.screenshotHash
        val domChanged = beforeSnapshot == null ||
            beforeSnapshot.url != afterSnapshot.url ||
            beforeSnapshot.visibleText != afterSnapshot.visibleText ||
            beforeSnapshot.elements.size != afterSnapshot.elements.size ||
            beforeSnapshot.progressIndicators != afterSnapshot.progressIndicators

        return when (command) {
            is WebActionCommand.WaitForLoad -> {
                val target = command.expectedSelectorOrText
                if (target.isBlank()) {
                    true to "Page load completed (${afterSnapshot.url})."
                } else {
                    val found = afterSnapshot.visibleText.contains(target, ignoreCase = true) ||
                        afterSnapshot.elements.any {
                            it.cssSelector.contains(target, ignoreCase = true) ||
                                it.text.contains(target, ignoreCase = true)
                        }
                    found to if (found) "Expected target '$target' visible." else "Timed out waiting for '$target'."
                }
            }
            is WebActionCommand.VerifyScreenshot -> {
                val changed = command.previousHash.isBlank() ||
                    (afterSnapshot.screenshotHash.isNotBlank() && command.previousHash != afterSnapshot.screenshotHash) ||
                    domChanged
                changed to if (changed) "Screenshot verified: visual state updated." else "Screenshot unchanged."
            }
            else -> {
                val changed = screenshotChanged || domChanged
                true to if (changed) {
                    "Action ${command.actionName} verified (UI updated)."
                } else {
                    "Action ${command.actionName} dispatched (no DOM delta observed yet)."
                }
            }
        }
    }
}

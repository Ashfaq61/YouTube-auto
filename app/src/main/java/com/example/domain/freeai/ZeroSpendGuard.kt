package com.example.domain.freeai

import com.example.domain.instinct.ActionPolicyGuard
import java.util.Locale

data class ZeroSpendDecision(
    val allowed: Boolean,
    val estimatedCostUsd: Double,
    val spendingLimitUsd: Double,
    val blockedReason: String,
    val requiresOwnerNotice: Boolean
)

/**
 * Enforces Zero-Spend Protection ($0.00 default limit) across all AI image/video/GPU jobs.
 * Never silently upgrades to a paid API or paid GPU tier when free quotas are exhausted.
 */
object ZeroSpendGuard {
    const val DEFAULT_SPENDING_LIMIT_USD = 0.0

    fun evaluateProviderDispatch(
        providerNameOrUrl: String,
        modelId: String,
        estimatedCostUsd: Double = 0.0,
        spendingLimitUsd: Double = DEFAULT_SPENDING_LIMIT_USD,
        freeAiModeEnabled: Boolean = true
    ): ZeroSpendDecision {
        if (FreeAiModelCatalog.isPaidProviderBlocked(providerNameOrUrl) || FreeAiModelCatalog.isPaidProviderBlocked(modelId)) {
            return ZeroSpendDecision(
                allowed = false,
                estimatedCostUsd = estimatedCostUsd.coerceAtLeast(0.01),
                spendingLimitUsd = spendingLimitUsd,
                blockedReason = "Zero-Spend Guard: '$providerNameOrUrl' is a paid subscription API (Runway/Kling/Veo/Midjourney blocked in Free AI Engine Mode).",
                requiresOwnerNotice = true
            )
        }

        val modelSpec = FreeAiModelCatalog.findModel(modelId)
        if (modelSpec != null && modelSpec.licenseVerdict == CommercialLicenseVerdict.PAID_OR_RESTRICTED_BLOCKED) {
            return ZeroSpendDecision(
                allowed = false,
                estimatedCostUsd = estimatedCostUsd,
                spendingLimitUsd = spendingLimitUsd,
                blockedReason = "License Guard: Model '$modelId' has a restricted/paid license (${modelSpec.licenseSpdx}).",
                requiresOwnerNotice = true
            )
        }

        if (freeAiModeEnabled && estimatedCostUsd > 0.0) {
            return ZeroSpendDecision(
                allowed = false,
                estimatedCostUsd = estimatedCostUsd,
                spendingLimitUsd = spendingLimitUsd,
                blockedReason = String.format(
                    Locale.US,
                    "Zero Paid API Mode active: non-zero spend ($%.2f) blocked; $0.00 free compute only.",
                    estimatedCostUsd
                ),
                requiresOwnerNotice = true
            )
        }

        if (estimatedCostUsd > spendingLimitUsd) {
            val policyCheck = ActionPolicyGuard.evaluateAction(
                action = ActionPolicyGuard.GuardedAction.SPEND_MONEY,
                source = ActionPolicyGuard.TriggerSource.USER_APPROVED,
                requestedSpendUsd = estimatedCostUsd,
                spendingLimitUsd = spendingLimitUsd
            )
            return ZeroSpendDecision(
                allowed = false,
                estimatedCostUsd = estimatedCostUsd,
                spendingLimitUsd = spendingLimitUsd,
                blockedReason = policyCheck.reasonUrdu,
                requiresOwnerNotice = true
            )
        }

        return ZeroSpendDecision(
            allowed = true,
            estimatedCostUsd = estimatedCostUsd,
            spendingLimitUsd = spendingLimitUsd,
            blockedReason = "",
            requiresOwnerNotice = false
        )
    }

    fun formatQuotaExhaustedNotice(provider: FreeGpuProviderType, retryAfterSec: Long): String {
        val retryHint = if (retryAfterSec > 0) "retry after ${retryAfterSec}s" else "wait for free quota reset"
        return "Free quota exhausted on ${provider.displayName} ($retryHint). Zero-Spend $0 guard prevented paid upgrade; falling back to next free provider or On-Device Rig Silent."
    }
}

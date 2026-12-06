package com.example.domain.weboperator

import com.example.data.local.AppDao
import com.example.data.local.VideoWebsiteDirectoryEntity
import com.example.data.local.WebOperatorAuditEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Autonomous Video Website Discovery Engine (Part D).
 *
 * Searches the web for free AI cartoon/T2V/I2V/animation/editing websites and evaluates:
 * - Free tier availability & daily/monthly limits
 * - Watermark status, export resolution & direct download availability
 * - Commercial usage rights & Terms of Service summary
 * - API & login requirements + quality scoring
 *
 * Strictly refuses to label paid-only services as free.
 */
class VideoWebsiteDiscoveryAgent(
    private val dao: AppDao,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val searchEndpointTemplate: String = "https://html.duckduckgo.com/html/?q=%s"
) {

    data class DiscoveryRunResult(
        val query: String,
        val inspectedCount: Int,
        val verifiedFreeCount: Int,
        val paidOnlyCount: Int,
        val unreachableCount: Int,
        val sites: List<VideoWebsiteDirectoryEntity>,
        val summary: String
    )

    suspend fun ensureDirectorySeeded() = withContext(Dispatchers.IO) {
        val existing = dao.getAllVideoWebsitesOnce()
        if (existing.isNotEmpty()) return@withContext
        CURATED_BASELINE_DIRECTORY.forEach { site ->
            dao.insertVideoWebsite(site)
        }
    }

    /**
     * Searches the web for free AI cartoon/video generation websites and inspects candidate pages.
     */
    suspend fun discoverAndEvaluateWebsites(
        query: String = "free AI cartoon animation video generator no watermark online",
        extraCandidateUrls: List<String> = emptyList(),
        maxInspect: Int = 8
    ): DiscoveryRunResult = withContext(Dispatchers.IO) {
        ensureDirectorySeeded()
        val discoveredUrls = linkedSetOf<String>()
        extraCandidateUrls.forEach { if (it.startsWith("http")) discoveredUrls.add(it) }

        val searchError = try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val searchUrl = searchEndpointTemplate.format(encoded)
            val req = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "Mozilla/5.0 ToonPilotDiscovery/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    extractCandidateUrlsFromHtml(html).forEach { discoveredUrls.add(it) }
                    ""
                } else {
                    "Search HTTP ${resp.code}"
                }
            }
        } catch (e: Exception) {
            e.localizedMessage ?: "Network search unavailable"
        }

        // Also inspect existing directory entries if search returned few URLs
        val existingSites = dao.getAllVideoWebsitesOnce()
        existingSites.forEach { site ->
            if (discoveredUrls.size < maxInspect && site.url.startsWith("http")) {
                discoveredUrls.add(site.url)
            }
        }

        var inspected = 0
        var verifiedFree = 0
        var paidOnly = 0
        var unreachable = 0
        val updatedSites = mutableListOf<VideoWebsiteDirectoryEntity>()

        for (candidateUrl in discoveredUrls.take(maxInspect)) {
            inspected++
            val evaluated = inspectAndClassifyWebsite(candidateUrl)
            val existing = dao.getVideoWebsiteByDomain(evaluated.domain)
            val toSave = if (existing != null) {
                evaluated.copy(id = existing.id, isUserPermitted = existing.isUserPermitted)
            } else {
                evaluated
            }
            dao.insertVideoWebsite(toSave)
            updatedSites.add(toSave)

            when (toSave.verificationStatus) {
                VideoWebsiteDirectoryEntity.VERIFY_FREE,
                VideoWebsiteDirectoryEntity.VERIFY_FREEMIUM -> if (toSave.freeTierAvailable) verifiedFree++ else paidOnly++
                VideoWebsiteDirectoryEntity.VERIFY_PAID_ONLY -> paidOnly++
                VideoWebsiteDirectoryEntity.VERIFY_UNAVAILABLE -> unreachable++
            }
        }

        dao.appendWebOperatorAudit(
            WebOperatorAuditEntity(
                actionType = "DISCOVERY_RUN",
                targetSelectorOrCoords = query,
                policyDecision = "ALLOWED",
                detail = "Inspected $inspected sites ($verifiedFree free/freemium, $paidOnly paid-only, $unreachable unreachable). ${searchError.ifBlank { "OK" }}"
            )
        )

        val allLatest = dao.getAllVideoWebsitesOnce()
        DiscoveryRunResult(
            query = query,
            inspectedCount = inspected,
            verifiedFreeCount = verifiedFree,
            paidOnlyCount = paidOnly,
            unreachableCount = unreachable,
            sites = allLatest,
            summary = if (searchError.isBlank()) {
                "Evaluated $inspected websites: $verifiedFree free/freemium, $paidOnly paid-only, $unreachable unavailable."
            } else {
                "Inspected $inspected candidate URLs ($verifiedFree free/freemium, $paidOnly paid-only, $unreachable offline; web search note: $searchError)."
            }
        )
    }

    /**
     * Fetches a live webpage and evaluates its free-tier eligibility, limits, watermark, commercial rights & TOS.
     */
    suspend fun inspectAndClassifyWebsite(url: String): VideoWebsiteDirectoryEntity = withContext(Dispatchers.IO) {
        val domain = WebOperatorPolicyFirewall.extractDomain(url)
        val now = System.currentTimeMillis()
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 ToonPilotDiscovery/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext VideoWebsiteDirectoryEntity(
                        domain = domain,
                        displayName = domain.substringBefore(".").replaceFirstChar { it.uppercase() },
                        url = url,
                        freeTierAvailable = false,
                        verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_UNAVAILABLE,
                        lastError = "HTTP ${resp.code}",
                        lastCheckedAt = now
                    )
                }
                val html = resp.body?.string().orEmpty()
                classifyHtmlDocument(url = url, html = html, checkedAtMs = now)
            }
        } catch (e: Exception) {
            VideoWebsiteDirectoryEntity(
                domain = domain,
                displayName = domain.substringBefore(".").replaceFirstChar { it.uppercase() },
                url = url,
                freeTierAvailable = false,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_UNAVAILABLE,
                lastError = e.localizedMessage ?: "Unreachable",
                lastCheckedAt = now
            )
        }
    }

    /**
     * Pure deterministic HTML & metadata analyzer enforcing strict anti-paid-mislabeling rules.
     */
    fun classifyHtmlDocument(
        url: String,
        html: String,
        checkedAtMs: Long = System.currentTimeMillis()
    ): VideoWebsiteDirectoryEntity {
        val domain = WebOperatorPolicyFirewall.extractDomain(url)
        val rawTitle = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.trim()
            ?.take(80)
            .orEmpty()
        val displayName = rawTitle.ifBlank { domain.substringBefore(".").replaceFirstChar { it.uppercase() } }

        val plainText = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(
            html.replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                .replace(Regex("<[^>]+>"), " "),
            maxChars = 12_000
        )
        val lower = plainText.lowercase(Locale.ROOT)

        // Paid-only detection: NEVER label paid services as free!
        val paidOnlyIndicators = listOf(
            "no free plan",
            "no free tier",
            "paid subscription required",
            "requires paid subscription",
            "credit card required to start",
            "starts at $",
            "subscribe to unlock video generation",
            "paid plans only"
        )
        val freeIndicators = listOf(
            "free tier",
            "free plan",
            "free credits",
            "free online",
            "no credit card required",
            "zerogpu",
            "open-source",
            "apache-2.0",
            "free forever"
        )

        val explicitlyPaidOnly = paidOnlyIndicators.any { lower.contains(it) } ||
            (lower.contains("pricing") && lower.contains("subscribe") && freeIndicators.none { lower.contains(it) })
        val hasFreeTier = !explicitlyPaidOnly && freeIndicators.any { lower.contains(it) }

        val hasWatermark = when {
            lower.contains("no watermark") || lower.contains("without watermark") -> false
            lower.contains("watermark") -> true
            else -> !lower.contains("open-source") && !lower.contains("apache-2.0")
        }

        val downloadAvailable = lower.contains("download mp4") ||
            lower.contains("download video") ||
            lower.contains("export mp4") ||
            lower.contains("download")

        val apiAvailable = lower.contains("api") || lower.contains("gradio") || lower.contains("rest endpoint")
        val loginRequired = lower.contains("sign in") || lower.contains("log in") || lower.contains("create account")

        val maxRes = when {
            lower.contains("1080p") || lower.contains("1920x1080") || lower.contains("1080x1920") -> "1080p"
            lower.contains("720p") -> "720p"
            lower.contains("480p") -> "480p"
            else -> "Unknown"
        }

        val category = when {
            lower.contains("character animation") || lower.contains("lip sync") || lower.contains("puppet") || lower.contains("rigging") -> "CHARACTER_ANIMATION"
            lower.contains("image-to-video") || lower.contains("image to video") || lower.contains("animate image") -> "I2V"
            lower.contains("cartoon") || lower.contains("2d animation") || lower.contains("toon") || lower.contains("anime") -> "AI_CARTOON"
            lower.contains("video editor") || lower.contains("video editing") || lower.contains("trim video") -> "VIDEO_EDITING"
            else -> "T2V"
        }

        val freeExportOptions = buildList {
            if (lower.contains("mp4") || downloadAvailable) add("MP4 export")
            if (lower.contains("webm")) add("WebM")
            if (lower.contains("gif")) add("GIF")
            if (maxRes != "Unknown") add(maxRes)
            add(if (hasWatermark) "Free tier watermarked" else "No watermark stated")
        }.joinToString(" • ")

        val limitMatch = Regex("(\\d+\\s+(free\\s+)?(credits|videos|generations)\\s*/\\s*(day|month|week))", RegexOption.IGNORE_CASE)
            .find(plainText)?.value
        val limitSummary = limitMatch ?: if (hasFreeTier) "Free tier detected (verify active quota in UI)" else "No free tier detected"

        val commercialRights = when {
            lower.contains("commercial use allowed") || lower.contains("commercial rights") || lower.contains("apache-2.0") ->
                "Commercial use permitted per stated terms/license"
            lower.contains("non-commercial") || lower.contains("personal use only") ->
                "Non-commercial / personal use only (check license before monetization)"
            else -> "Check site Terms of Service before monetizing on YouTube"
        }

        val tosSummary = when {
            explicitlyPaidOnly -> "Paid plan required; blocked under $0.00 Free Mode."
            lower.contains("terms of service") || lower.contains("terms") -> "Terms detected; owner approval required before accepting new TOS."
            else -> "Standard web platform terms; avoid prohibited automation."
        }

        val verificationStatus = when {
            explicitlyPaidOnly || !hasFreeTier -> VideoWebsiteDirectoryEntity.VERIFY_PAID_ONLY
            hasWatermark -> VideoWebsiteDirectoryEntity.VERIFY_FREEMIUM
            else -> VideoWebsiteDirectoryEntity.VERIFY_FREE
        }

        var score = 0
        if (hasFreeTier) score += 40
        if (!hasWatermark) score += 20
        if (downloadAvailable) score += 15
        if (maxRes == "1080p") score += 15 else if (maxRes == "720p") score += 10
        if (apiAvailable) score += 5
        if (!loginRequired) score += 5

        return VideoWebsiteDirectoryEntity(
            domain = domain,
            displayName = displayName,
            url = url,
            category = category,
            freeTierAvailable = hasFreeTier,
            freeTierLimitSummary = limitSummary,
            freeExportOptions = freeExportOptions,
            hasWatermark = hasWatermark,
            maxResolution = maxRes,
            downloadAvailable = downloadAvailable,
            commercialRightsNote = commercialRights,
            apiAvailable = apiAvailable,
            loginRequired = loginRequired,
            tosSummary = tosSummary,
            qualityScore = if (verificationStatus == VideoWebsiteDirectoryEntity.VERIFY_PAID_ONLY) 0 else score.coerceIn(10, 100),
            verificationStatus = verificationStatus,
            lastCheckedAt = checkedAtMs
        )
    }

    private fun extractCandidateUrlsFromHtml(html: String): List<String> {
        val urls = linkedSetOf<String>()
        val hrefRegex = Regex("href=[\"'](https?://[^\"'\\s>]+)[\"']", RegexOption.IGNORE_CASE)
        hrefRegex.findAll(html).forEach { match ->
            val u = match.groupValues[1]
            val lower = u.lowercase(Locale.ROOT)
            if (!lower.contains("duckduckgo.com") &&
                !lower.contains("w3.org") &&
                !lower.contains("schema.org") &&
                !lower.endsWith(".css") &&
                !lower.endsWith(".js") &&
                !lower.endsWith(".png")
            ) {
                urls.add(u.substringBefore("#"))
            }
        }
        return urls.take(15)
    }

    companion object {
        val CURATED_BASELINE_DIRECTORY = listOf(
            VideoWebsiteDirectoryEntity(
                domain = "huggingface.co",
                displayName = "Hugging Face ZeroGPU (Wan 2.2 / Z-Image)",
                url = "https://huggingface.co/spaces",
                category = "AI_CARTOON",
                freeTierAvailable = true,
                freeTierLimitSummary = "ZeroGPU shared free queue per day",
                freeExportOptions = "Direct MP4 download • 720p/1080p • No watermark",
                hasWatermark = false,
                maxResolution = "720p/1080p",
                downloadAvailable = true,
                commercialRightsNote = "Open-weight Apache-2.0 models (Wan2.2, Z-Image-Turbo)",
                apiAvailable = true,
                loginRequired = false,
                tosSummary = "Hugging Face Space TOS; subject to ZeroGPU queue quotas",
                qualityScore = 92,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_UNVERIFIED
            ),
            VideoWebsiteDirectoryEntity(
                domain = "pollinations.ai",
                displayName = "Pollinations AI Studio",
                url = "https://pollinations.ai",
                category = "T2V",
                freeTierAvailable = true,
                freeTierLimitSummary = "Rate-limited free community tier",
                freeExportOptions = "Direct media download • 1080p • No watermark",
                hasWatermark = false,
                maxResolution = "1080p",
                downloadAvailable = true,
                commercialRightsNote = "Verify active model license on endpoint",
                apiAvailable = true,
                loginRequired = false,
                tosSummary = "Subject to rate limits; free tier without card",
                qualityScore = 78,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_UNVERIFIED
            ),
            VideoWebsiteDirectoryEntity(
                domain = "app.klingai.com",
                displayName = "Kling AI (Free Daily Credits)",
                url = "https://app.klingai.com",
                category = "I2V",
                freeTierAvailable = true,
                freeTierLimitSummary = "Daily/monthly limited free credits",
                freeExportOptions = "MP4 download • 720p • Watermarked on free tier",
                hasWatermark = true,
                maxResolution = "720p",
                downloadAvailable = true,
                commercialRightsNote = "Check Kling TOS for free-tier monetization restrictions",
                apiAvailable = false,
                loginRequired = true,
                tosSummary = "Account login required; watermark on free outputs",
                qualityScore = 64,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_FREEMIUM
            ),
            VideoWebsiteDirectoryEntity(
                domain = "ltx.studio",
                displayName = "LTX Studio (Open/Free Starter)",
                url = "https://ltx.studio",
                category = "CHARACTER_ANIMATION",
                freeTierAvailable = true,
                freeTierLimitSummary = "Starter free compute allocation",
                freeExportOptions = "MP4 export • 720p • Free starter tier",
                hasWatermark = false,
                maxResolution = "720p",
                downloadAvailable = true,
                commercialRightsNote = "Verify LTX community/starter license terms",
                apiAvailable = false,
                loginRequired = true,
                tosSummary = "Login required; strict anti-abuse quota",
                qualityScore = 70,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_UNVERIFIED
            ),
            VideoWebsiteDirectoryEntity(
                domain = "clipchamp.com",
                displayName = "Clipchamp Web Video Editor",
                url = "https://app.clipchamp.com",
                category = "VIDEO_EDITING",
                freeTierAvailable = true,
                freeTierLimitSummary = "Free 1080p MP4 exports on standard assets",
                freeExportOptions = "MP4 export • 1080p • Free tier (no watermark on free assets)",
                hasWatermark = false,
                maxResolution = "1080p",
                downloadAvailable = true,
                commercialRightsNote = "Verify stock audio/asset licensing before monetization",
                apiAvailable = false,
                loginRequired = true,
                tosSummary = "Microsoft Clipchamp web terms; free tier excludes premium stock",
                qualityScore = 72,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_UNVERIFIED
            ),
            VideoWebsiteDirectoryEntity(
                domain = "runwayml.com",
                displayName = "Runway (Paid Subscription)",
                url = "https://runwayml.com/pricing",
                category = "T2V",
                freeTierAvailable = false,
                freeTierLimitSummary = "Paid subscription required beyond tiny trial",
                freeExportOptions = "Paid subscription required for regular export",
                hasWatermark = true,
                maxResolution = "1080p",
                downloadAvailable = true,
                commercialRightsNote = "Paid plans only for full commercial use",
                apiAvailable = true,
                loginRequired = true,
                tosSummary = "Blocked under $0.00 Free Mode",
                qualityScore = 0,
                verificationStatus = VideoWebsiteDirectoryEntity.VERIFY_PAID_ONLY
            )
        )
    }
}

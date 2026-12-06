package com.example.domain.freeai

import org.json.JSONArray
import org.json.JSONObject

enum class AiModelCategory {
    IMAGE_GENERATION,
    CHARACTER_PIPELINE,
    VIDEO_GENERATION,
    FRAME_INTERPOLATION
}

enum class CommercialLicenseVerdict {
    OPEN_COMMERCIAL_SAFE,
    COMMUNITY_LICENSE_CONDITIONAL,
    UNVERIFIED_VERIFY_BEFORE_COMMERCIAL,
    PAID_OR_RESTRICTED_BLOCKED
}

enum class FreeGpuProviderType(
    val id: String,
    val displayName: String,
    val freeQuotaNote: String,
    val costUsdPerRun: Double = 0.0
) {
    HF_ZEROGPU(
        id = "HF_ZEROGPU",
        displayName = "Hugging Face ZeroGPU",
        freeQuotaNote = "Free daily ZeroGPU seconds (respects 429 cooldown & queue limits)"
    ),
    KAGGLE_NOTEBOOK(
        id = "KAGGLE_NOTEBOOK",
        displayName = "Kaggle Notebooks (Free T4x2/P100)",
        freeQuotaNote = "Up to ~30 hrs/week free GPU quota, single active GPU session"
    ),
    GOOGLE_COLAB(
        id = "GOOGLE_COLAB",
        displayName = "Google Colab (Free T4 Bridge)",
        freeQuotaNote = "Dynamic free T4 runtime limits; exports runnable .ipynb + tunnel bridge"
    ),
    FREE_COMFYUI(
        id = "FREE_COMFYUI",
        displayName = "Free / Local ComfyUI Endpoint",
        freeQuotaNote = "$0.00 self-hosted or free Colab/Kaggle ComfyUI tunnel"
    ),
    LOCAL_RIG_SILENT(
        id = "LOCAL_RIG_SILENT",
        displayName = "On-Device 2D Cutout/Rig Fallback",
        freeQuotaNote = "100% offline $0.00 deterministic canvas + MediaCodec renderer"
    );

    companion object {
        fun fromId(id: String): FreeGpuProviderType? = entries.find { it.id.equals(id.trim(), ignoreCase = true) }
    }
}

data class AiModelSpec(
    val modelId: String,
    val displayName: String,
    val category: AiModelCategory,
    val sourceRepoUrl: String,
    val licenseSpdx: String,
    val licenseVerdict: CommercialLicenseVerdict,
    val minVramGb: Int,
    val supportedProviders: List<FreeGpuProviderType>,
    val comfyUiCompatible: Boolean,
    val evaluationNotes: String
)

object FreeAiModelCatalog {

    val PAID_SUBSCRIPTION_BLOCKLIST = setOf(
        "runway", "kling", "veo", "midjourney", "sora", "luma", "pika", "hailuo",
        "replicate_paid", "fal_paid", "openai_sora", "elevenlabs_paid"
    )

    val catalog: List<AiModelSpec> = listOf(
        // === FREE IMAGE GENERATION ===
        AiModelSpec(
            modelId = "Tongyi-MAI/Z-Image-Turbo",
            displayName = "Z-Image-Turbo (Default Free Image)",
            category = AiModelCategory.IMAGE_GENERATION,
            sourceRepoUrl = "https://huggingface.co/Tongyi-MAI/Z-Image-Turbo",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 8,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.KAGGLE_NOTEBOOK,
                FreeGpuProviderType.GOOGLE_COLAB
            ),
            comfyUiCompatible = true,
            evaluationNotes = "8-step distilled fast generation; fits free 15GB T4 & ZeroGPU; Apache-2.0 commercial safe."
        ),
        AiModelSpec(
            modelId = "black-forest-labs/FLUX.1-schnell",
            displayName = "FLUX.1-schnell (4-Step Apache-2.0)",
            category = AiModelCategory.IMAGE_GENERATION,
            sourceRepoUrl = "https://huggingface.co/black-forest-labs/FLUX.1-schnell",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 12,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.KAGGLE_NOTEBOOK
            ),
            comfyUiCompatible = true,
            evaluationNotes = "4-step fast diffusion with Apache-2.0 license; GGUF/FP8 fits T4/ZeroGPU."
        ),
        AiModelSpec(
            modelId = "black-forest-labs/FLUX.2-klein-4B",
            displayName = "FLUX.2-klein-4B (Lightweight 4B)",
            category = AiModelCategory.IMAGE_GENERATION,
            sourceRepoUrl = "https://huggingface.co/black-forest-labs/FLUX.2-klein-4B",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 8,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.KAGGLE_NOTEBOOK,
                FreeGpuProviderType.GOOGLE_COLAB
            ),
            comfyUiCompatible = true,
            evaluationNotes = "Compact 4B parameter rectified flow model suited to free 15GB T4 runtimes."
        ),
        AiModelSpec(
            modelId = "black-forest-labs/flux-3-image-klein",
            displayName = "FLUX.3 Image Klein (Verify License)",
            category = AiModelCategory.IMAGE_GENERATION,
            sourceRepoUrl = "https://huggingface.co/black-forest-labs/flux-3-image-klein",
            licenseSpdx = "VERIFY-UPSTREAM",
            licenseVerdict = CommercialLicenseVerdict.UNVERIFIED_VERIFY_BEFORE_COMMERCIAL,
            minVramGb = 10,
            supportedProviders = listOf(FreeGpuProviderType.HF_ZEROGPU, FreeGpuProviderType.FREE_COMFYUI),
            comfyUiCompatible = true,
            evaluationNotes = "Evaluated for availability; check Hugging Face repo card license before monetized YouTube use."
        ),
        AiModelSpec(
            modelId = "mor-o/comfyui-2d-character-pipeline",
            displayName = "ComfyUI 2D Character Pipeline",
            category = AiModelCategory.CHARACTER_PIPELINE,
            sourceRepoUrl = "https://github.com/mor-o/comfyui-2d-character-pipeline",
            licenseSpdx = "MIT",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 8,
            supportedProviders = listOf(
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.KAGGLE_NOTEBOOK,
                FreeGpuProviderType.GOOGLE_COLAB
            ),
            comfyUiCompatible = true,
            evaluationNotes = "MIT-licensed ComfyUI workflow generating consistent 2D character turnaround sheets & sprites."
        ),

        // === FREE OPEN-WEIGHT VIDEO & ANIMATION ===
        AiModelSpec(
            modelId = "Wan-AI/Wan2.2-TI2V-5B",
            displayName = "Wan 2.2 TI2V-5B (Free T4 Friendly)",
            category = AiModelCategory.VIDEO_GENERATION,
            sourceRepoUrl = "https://github.com/Wan-Video/Wan2.2",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 14,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.KAGGLE_NOTEBOOK,
                FreeGpuProviderType.GOOGLE_COLAB,
                FreeGpuProviderType.FREE_COMFYUI
            ),
            comfyUiCompatible = true,
            evaluationNotes = "5B hybrid Text+Image-to-Video; Apache-2.0 open-weight; runs on quantized T4/ZeroGPU."
        ),
        AiModelSpec(
            modelId = "Wan-AI/Wan2.2-Animate-2-14B",
            displayName = "Wan-Animate-2 14B (Character Motion)",
            category = AiModelCategory.VIDEO_GENERATION,
            sourceRepoUrl = "https://huggingface.co/Wan-AI/Wan2.2-Animate-2-14B",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 24,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.KAGGLE_NOTEBOOK,
                FreeGpuProviderType.FREE_COMFYUI
            ),
            comfyUiCompatible = true,
            evaluationNotes = "Character motion & expression transfer on illustrated 2D reference sheets; needs ZeroGPU or 2xT4."
        ),
        AiModelSpec(
            modelId = "Lightricks/LTX-2.5",
            displayName = "LTX-2.5 (Community License Check)",
            category = AiModelCategory.VIDEO_GENERATION,
            sourceRepoUrl = "https://huggingface.co/Lightricks/LTX-Video",
            licenseSpdx = "LTX-Community-License",
            licenseVerdict = CommercialLicenseVerdict.COMMUNITY_LICENSE_CONDITIONAL,
            minVramGb = 12,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.GOOGLE_COLAB
            ),
            comfyUiCompatible = true,
            evaluationNotes = "Fast keyframe-to-video; subject to LTX Community License revenue & acceptable-use terms."
        ),
        AiModelSpec(
            modelId = "zai-org/SCAIL-2",
            displayName = "SCAIL-2 (Character Animation)",
            category = AiModelCategory.VIDEO_GENERATION,
            sourceRepoUrl = "https://github.com/zai-org/SCAIL-2",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 16,
            supportedProviders = listOf(FreeGpuProviderType.FREE_COMFYUI, FreeGpuProviderType.KAGGLE_NOTEBOOK),
            comfyUiCompatible = true,
            evaluationNotes = "Consistent character pose-driven animation."
        ),
        AiModelSpec(
            modelId = "guoyww/AnimateDiff",
            displayName = "AnimateDiff (2D Motion Adapter)",
            category = AiModelCategory.VIDEO_GENERATION,
            sourceRepoUrl = "https://github.com/guoyww/AnimateDiff",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 10,
            supportedProviders = listOf(
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.KAGGLE_NOTEBOOK,
                FreeGpuProviderType.GOOGLE_COLAB
            ),
            comfyUiCompatible = true,
            evaluationNotes = "Lightweight motion module for 2D cartoon frame sequences on 12-15GB free T4."
        ),
        AiModelSpec(
            modelId = "ToonCrafter/ToonCrafter",
            displayName = "ToonCrafter (2D Keyframe Interp)",
            category = AiModelCategory.FRAME_INTERPOLATION,
            sourceRepoUrl = "https://github.com/ToonCrafter/ToonCrafter",
            licenseSpdx = "Apache-2.0",
            licenseVerdict = CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE,
            minVramGb = 16,
            supportedProviders = listOf(
                FreeGpuProviderType.HF_ZEROGPU,
                FreeGpuProviderType.FREE_COMFYUI,
                FreeGpuProviderType.KAGGLE_NOTEBOOK
            ),
            comfyUiCompatible = true,
            evaluationNotes = "Interpolates between start and end 2D cartoon illustrated keyframes cleanly."
        )
    )

    fun findModel(modelId: String): AiModelSpec? {
        val clean = modelId.trim()
        return catalog.firstOrNull { it.modelId.equals(clean, ignoreCase = true) }
    }

    fun isPaidProviderBlocked(providerOrEndpoint: String): Boolean {
        val norm = providerOrEndpoint.trim().lowercase()
        return PAID_SUBSCRIPTION_BLOCKLIST.any { norm.contains(it) }
    }

    fun selectBestFreeModel(
        category: AiModelCategory,
        preferredModelId: String? = null,
        availableVramGb: Int = 15,
        provider: FreeGpuProviderType? = null,
        allowConditionalCommunityLicense: Boolean = true
    ): AiModelSpec? {
        val candidates = catalog.filter { spec ->
            spec.category == category &&
                spec.minVramGb <= availableVramGb &&
                (provider == null || provider in spec.supportedProviders) &&
                spec.licenseVerdict != CommercialLicenseVerdict.PAID_OR_RESTRICTED_BLOCKED &&
                spec.licenseVerdict != CommercialLicenseVerdict.UNVERIFIED_VERIFY_BEFORE_COMMERCIAL &&
                (allowConditionalCommunityLicense || spec.licenseVerdict == CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE)
        }
        val preferred = preferredModelId?.let { id ->
            candidates.firstOrNull { it.modelId.equals(id, ignoreCase = true) }
        }
        return preferred ?: candidates.firstOrNull()
    }

    /**
     * Generates a portable ComfyUI API prompt graph for Z-Image-Turbo / FLUX.1-schnell / 2D Character Sheet.
     */
    fun buildComfyUiWorkflowJson(
        modelId: String,
        positivePrompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        steps: Int = 8
    ): String {
        val ckptName = when {
            modelId.contains("Z-Image-Turbo", ignoreCase = true) -> "z_image_turbo_bf16.safetensors"
            modelId.contains("FLUX.1-schnell", ignoreCase = true) -> "flux1-schnell-fp8.safetensors"
            modelId.contains("FLUX.2-klein", ignoreCase = true) -> "flux2-klein-4b.safetensors"
            else -> "z_image_turbo_bf16.safetensors"
        }
        val root = JSONObject()
        root.put("3", JSONObject().apply {
            put("class_type", "KSampler")
            put("inputs", JSONObject().apply {
                put("seed", seed)
                put("steps", steps.coerceIn(4, 30))
                put("cfg", 1.0)
                put("sampler_name", "euler")
                put("scheduler", "simple")
                put("denoise", 1.0)
                put("model", JSONArray(listOf("4", 0)))
                put("positive", JSONArray(listOf("6", 0)))
                put("negative", JSONArray(listOf("7", 0)))
                put("latent_image", JSONArray(listOf("5", 0)))
            })
        })
        root.put("4", JSONObject().apply {
            put("class_type", "CheckpointLoaderSimple")
            put("inputs", JSONObject().put("ckpt_name", ckptName))
        })
        root.put("5", JSONObject().apply {
            put("class_type", "EmptyLatentImage")
            put("inputs", JSONObject().apply {
                put("width", width)
                put("height", height)
                put("batch_size", 1)
            })
        })
        root.put("6", JSONObject().apply {
            put("class_type", "CLIPTextEncode")
            put("inputs", JSONObject().apply {
                put("text", positivePrompt)
                put("clip", JSONArray(listOf("4", 1)))
            })
        })
        root.put("7", JSONObject().apply {
            put("class_type", "CLIPTextEncode")
            put("inputs", JSONObject().apply {
                put("text", negativePrompt)
                put("clip", JSONArray(listOf("4", 1)))
            })
        })
        root.put("8", JSONObject().apply {
            put("class_type", "VAEDecode")
            put("inputs", JSONObject().apply {
                put("samples", JSONArray(listOf("3", 0)))
                put("vae", JSONArray(listOf("4", 2)))
            })
        })
        root.put("9", JSONObject().apply {
            put("class_type", "SaveImage")
            put("inputs", JSONObject().apply {
                put("filename_prefix", "toon_pilot_free")
                put("images", JSONArray(listOf("8", 0)))
            })
        })
        return root.toString(2)
    }

    /**
     * Generates a ComfyUI Wan 2.2 / LTX-2.5 image-to-video API prompt graph.
     */
    fun buildComfyUiWan22WorkflowJson(
        videoModelId: String,
        referenceImageFilename: String,
        positivePrompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        numFrames: Int = 49,
        fps: Int = 16,
        seed: Long = 2026L
    ): String {
        val ckptName = when {
            videoModelId.contains("Animate", ignoreCase = true) -> "wan2.2_animate_14B_fp8.safetensors"
            videoModelId.contains("LTX", ignoreCase = true) -> "ltx-2.5-fp8.safetensors"
            else -> "wan2.2_ti2v_5B_fp8_scaled.safetensors"
        }
        val root = JSONObject()
        root.put("1", JSONObject().apply {
            put("class_type", "CheckpointLoaderSimple")
            put("inputs", JSONObject().put("ckpt_name", ckptName))
        })
        root.put("2", JSONObject().apply {
            put("class_type", "LoadImage")
            put("inputs", JSONObject().put("image", referenceImageFilename))
        })
        root.put("3", JSONObject().apply {
            put("class_type", "CLIPTextEncode")
            put("inputs", JSONObject().apply {
                put("text", positivePrompt)
                put("clip", JSONArray(listOf("1", 1)))
            })
        })
        root.put("4", JSONObject().apply {
            put("class_type", "CLIPTextEncode")
            put("inputs", JSONObject().apply {
                put("text", negativePrompt)
                put("clip", JSONArray(listOf("1", 1)))
            })
        })
        root.put("5", JSONObject().apply {
            put("class_type", "WanImageToVideo")
            put("inputs", JSONObject().apply {
                put("positive", JSONArray(listOf("3", 0)))
                put("negative", JSONArray(listOf("4", 0)))
                put("vae", JSONArray(listOf("1", 2)))
                put("start_image", JSONArray(listOf("2", 0)))
                put("width", width)
                put("height", height)
                put("length", numFrames)
                put("batch_size", 1)
            })
        })
        root.put("6", JSONObject().apply {
            put("class_type", "KSampler")
            put("inputs", JSONObject().apply {
                put("seed", seed)
                put("steps", 20)
                put("cfg", 5.0)
                put("sampler_name", "uni_pc")
                put("scheduler", "simple")
                put("denoise", 1.0)
                put("model", JSONArray(listOf("1", 0)))
                put("positive", JSONArray(listOf("5", 0)))
                put("negative", JSONArray(listOf("5", 1)))
                put("latent_image", JSONArray(listOf("5", 2)))
            })
        })
        root.put("7", JSONObject().apply {
            put("class_type", "VAEDecode")
            put("inputs", JSONObject().apply {
                put("samples", JSONArray(listOf("6", 0)))
                put("vae", JSONArray(listOf("1", 2)))
            })
        })
        root.put("8", JSONObject().apply {
            put("class_type", "VHS_VideoCombine")
            put("inputs", JSONObject().apply {
                put("images", JSONArray(listOf("7", 0)))
                put("frame_rate", fps)
                put("format", "video/h264-mp4")
                put("filename_prefix", "toon_pilot_wan22")
                put("save_output", true)
            })
        })
        return root.toString(2)
    }
}

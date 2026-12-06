package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AgentSkillEntity
import com.example.data.local.AppDatabase
import com.example.data.local.ExperimentEntity
import com.example.data.local.InstinctEntity
import com.example.data.local.SkillProposalEntity
import com.example.data.local.VideoPostMortemEntity
import com.example.data.secure.SecurePrefs
import com.example.domain.experiments.ExperimentLab
import com.example.domain.instinct.InstinctMemoryEngine
import com.example.domain.skills.SkillEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class Phase7AViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)
    private val skillEngine = SkillEngine(application, dao)
    private val experimentLab = ExperimentLab(dao)
    private val instinctEngine = InstinctMemoryEngine(dao)

    private val _activeChannelId = MutableStateFlow(securePrefs.activeChannelId)

    val instincts: StateFlow<List<InstinctEntity>> = _activeChannelId
        .flatMapLatest { chId -> dao.getInstinctsForChannel(chId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val skills: StateFlow<List<AgentSkillEntity>> = dao.getAllSkills().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val proposals: StateFlow<List<SkillProposalEntity>> = dao.getAllSkillProposals().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val experiments: StateFlow<List<ExperimentEntity>> = dao.getAllExperiments().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val postMortems: StateFlow<List<VideoPostMortemEntity>> = dao.getAllPostMortems().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                if (securePrefs.isFeatureEnabled("feature_skill_engine", true)) {
                    skillEngine.seedStarterSkillsIfEmpty()
                    skillEngine.seedPartDSkillsIfMissing()
                }
            } catch (_: Exception) {}
        }
    }

    fun rebuildInstinctsFromMeasuredStats() {
        viewModelScope.launch {
            try {
                val chId = securePrefs.activeChannelId
                _activeChannelId.value = chId
                val built = instinctEngine.rebuildInstinctsFromMeasuredStats(chId)
                _statusMessage.value = if (built.isEmpty()) {
                    "No data: ابھی چینل #$chId کے لیے ماپے گئے views/watch time والے ویڈیو اسٹیٹس موجود نہیں۔"
                } else {
                    "صرف ماپے گئے نتائج سے ${built.size} Instincts اپڈیٹ ہو گئے۔"
                }
            } catch (e: Exception) {
                _statusMessage.value = "Instincts اپڈیٹ ناکام: ${e.localizedMessage}"
            }
        }
    }

    fun toggleSkillEnabled(skill: AgentSkillEntity, enabled: Boolean) {
        viewModelScope.launch {
            dao.updateSkill(skill.copy(enabled = enabled))
        }
    }

    fun editSkill(skill: AgentSkillEntity, newContentMd: String) {
        viewModelScope.launch {
            skillEngine.editSkillWithVersion(skill, newContentMd)
            _statusMessage.value = "${skill.skillSlug} ورژن ${skill.version + 1} محفوظ ہو گیا۔"
        }
    }

    fun rollbackSkill(skill: AgentSkillEntity) {
        viewModelScope.launch {
            val ok = skillEngine.rollbackSkill(skill)
            _statusMessage.value = if (ok) {
                "${skill.skillSlug} پچھلے ورژن پر واپس آ گیا۔"
            } else {
                "واپسی کے لیے پچھلا ورژن موجود نہیں۔"
            }
        }
    }

    fun importSkillFromUrl(url: String, channelId: Long, agentName: String, slug: String) {
        viewModelScope.launch {
            _statusMessage.value = "URL سے سکل ڈاؤنلوڈ ہو رہی ہے..."
            val result = skillEngine.fetchSkillFromUrlForReview(url, channelId, agentName, slug)
            _statusMessage.value = result.fold(
                onSuccess = { "سکل ریویو کے لیے تیار ہے۔ نیچے منظور (Approve) کرنے سے پہلے متن پڑھیں۔" },
                onFailure = { "امپورٹ ناکام: ${it.localizedMessage}" }
            )
        }
    }

    fun proposeUpgradeSkill(channelId: Long, agentName: String, slug: String, contentMd: String, abSummary: String) {
        viewModelScope.launch {
            dao.insertSkillProposal(
                SkillProposalEntity(
                    channelId = channelId,
                    agentName = agentName,
                    skillSlug = slug,
                    proposedBy = "AnalystAgent",
                    proposedContentMd = contentMd,
                    abSummary = abSummary,
                    status = "PendingReview"
                )
            )
            _statusMessage.value = "نئی سکل تجویز شامل ہو گئی (منظوری درکار ہے)۔"
        }
    }

    fun approveProposal(proposal: SkillProposalEntity) {
        viewModelScope.launch {
            skillEngine.approveProposal(proposal)
            _statusMessage.value = "سکل منظور اور فعال کر دی گئی!"
        }
    }

    fun rejectProposal(proposal: SkillProposalEntity) {
        viewModelScope.launch {
            skillEngine.rejectProposal(proposal)
            _statusMessage.value = "تجویز مسترد کر دی گئی۔"
        }
    }

    // Experiment Lab
    fun createExperiment(
        channelId: Long,
        type: String,
        hypothesis: String,
        variantA: String,
        variantB: String,
        pillar: String
    ) {
        viewModelScope.launch {
            dao.insertExperiment(
                ExperimentEntity(
                    channelId = channelId,
                    experimentType = type,
                    hypothesis = hypothesis,
                    variantA = variantA,
                    variantB = variantB,
                    contentPillar = pillar
                )
            )
            _statusMessage.value = "نیا بینڈٹ تجربہ شروع ہو گیا۔"
        }
    }

    fun recordImpressionsAndEvaluate(
        exp: ExperimentEntity,
        addImpA: Int,
        metricA: Double,
        addImpB: Int,
        metricB: Double
    ) {
        viewModelScope.launch {
            val updated = exp.copy(
                impressionsA = exp.impressionsA + addImpA,
                impressionsB = exp.impressionsB + addImpB,
                metricValueA = metricA,
                metricValueB = metricB
            )
            val evaluated = experimentLab.evaluateWithGuardrail(updated)
            dao.updateExperiment(evaluated)
            _statusMessage.value = evaluated.winnerNote
        }
    }

    fun getBanditPick(exp: ExperimentEntity): String = experimentLab.selectVariant(exp)

    fun runPostMortem(
        channelId: Long,
        videoTitle: String,
        contentType: String,
        views7Day: Long,
        retentionPct: Double
    ) {
        viewModelScope.launch {
            val pm = experimentLab.run7DayPostMortem(channelId, videoTitle, contentType, views7Day, retentionPct)
            _statusMessage.value = "پوسٹ مارٹم مکمل (${pm.outcome}): ${pm.probableCauseOrAction}"
        }
    }

    fun getEvergreenTarget(): Int = securePrefs.evergreenMixPercent

    fun setEvergreenTarget(pct: Int) {
        securePrefs.evergreenMixPercent = pct
    }

    fun recommendMix(list: List<VideoPostMortemEntity>): Pair<String, String> {
        return experimentLab.recommendNextContentPillar(list, securePrefs.evergreenMixPercent)
    }

    fun isSkillEngineEnabled(): Boolean = securePrefs.isFeatureEnabled("feature_skill_engine", true)
    fun isExperimentLabEnabled(): Boolean = securePrefs.isFeatureEnabled("feature_experiment_lab", true)
}

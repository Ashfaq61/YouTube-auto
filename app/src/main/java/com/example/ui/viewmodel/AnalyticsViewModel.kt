package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.analytics.ChannelAnalyticsRepository
import com.example.data.analytics.YouTubeAnalyticsParser
import com.example.data.analytics.YppProjection
import com.example.data.local.AnalystReportEntity
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelInsightMetricEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.VideoStatEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.analyst.AnalystAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val repository = ChannelAnalyticsRepository(application, dao, securePrefs, quotaManager)
    private val analystAgent = AnalystAgent()

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allSnapshots: StateFlow<List<ChannelSnapshotEntity>> = dao.getAllSnapshots().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val selectedChannelId: StateFlow<Long> = _selectedChannelId.asStateFlow()

    val snapshots: StateFlow<List<ChannelSnapshotEntity>> = _selectedChannelId.flatMapLatest { chId ->
        if (chId > 0L) dao.getSnapshotsForChannel(chId) else flowOf(emptyList())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val videos: StateFlow<List<VideoStatEntity>> = _selectedChannelId.flatMapLatest { chId ->
        if (chId > 0L) dao.getVideoStatsForChannel(chId) else flowOf(emptyList())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val insights: StateFlow<List<ChannelInsightMetricEntity>> = _selectedChannelId.flatMapLatest { chId ->
        if (chId > 0L) dao.getInsightsForChannel(chId) else flowOf(emptyList())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val reports: StateFlow<List<AnalystReportEntity>> = _selectedChannelId.flatMapLatest { chId ->
        if (chId > 0L) dao.getReportsForChannel(chId) else flowOf(emptyList())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _dateRangeDays = MutableStateFlow(28)
    val dateRangeDays: StateFlow<Int> = _dateRangeDays.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _retentionStatus = MutableStateFlow<String?>(null)
    val retentionStatus: StateFlow<String?> = _retentionStatus.asStateFlow()

    fun selectChannel(channelId: Long) {
        _selectedChannelId.value = channelId
        securePrefs.activeChannelId = channelId
    }

    fun setDateRangeDays(days: Int) {
        _dateRangeDays.value = days
    }

    fun filterSnapshotsByRange(list: List<ChannelSnapshotEntity>, days: Int): List<ChannelSnapshotEntity> {
        if (list.isEmpty()) return emptyList()
        val cutoff = LocalDate.now().minusDays(days.toLong()).toString()
        val filtered = list.filter { it.dateIso >= cutoff }
        return if (filtered.isNotEmpty()) filtered else list.takeLast(days)
    }

    fun computeYpp(snaps: List<ChannelSnapshotEntity>, vids: List<VideoStatEntity>): YppProjection {
        return YouTubeAnalyticsParser.computeYppProjection(snaps, vids)
    }

    fun summarizePortfolio(channelList: List<ChannelEntity>, snaps: List<ChannelSnapshotEntity>): String {
        val latestMap = snaps.groupBy { it.channelId }.mapValuesNotNull { (_, rows) ->
            rows.maxByOrNull { it.dateIso }
        }
        return analystAgent.summarizePortfolio(channelList, latestMap)
    }

    private fun <K, V, R : Any> Map<K, V>.mapValuesNotNull(transform: (Map.Entry<K, V>) -> R?): Map<K, R> {
        val out = LinkedHashMap<K, R>()
        for (entry in this) {
            val v = transform(entry)
            if (v != null) out[entry.key] = v
        }
        return out
    }

    fun syncChannel(channel: ChannelEntity?) {
        if (channel == null || _isSyncing.value) return
        selectChannel(channel.id)
        viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = "یوٹیوب سے اصل چینل ڈیٹا لایا جا رہا ہے..."
            try {
                val res = repository.syncChannel(channel)
                _syncMessage.value = "Data API: ${res.publicDataStatus}\nAnalytics API: ${res.analyticsApiStatus}"
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun syncAllChannels(channelList: List<ChannelEntity>) {
        if (channelList.isEmpty() || _isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = "${channelList.size} چینلز Sync ہو رہے ہیں..."
            try {
                val sb = StringBuilder()
                for (ch in channelList) {
                    val res = repository.syncChannel(ch)
                    sb.appendLine("${ch.name}: ${res.publicDataStatus}")
                }
                _syncMessage.value = sb.toString().trim()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun fetchRetentionForVideo(channel: ChannelEntity, video: VideoStatEntity) {
        viewModelScope.launch {
            _retentionStatus.value = "Retention Curve لوڈ ہو رہی ہے..."
            val res = repository.fetchVideoRetentionCurve(channel, video)
            _retentionStatus.value = if (res.isSuccess) {
                "Retention Curve لوڈ ہو گئی (${res.getOrNull()?.size ?: 0} پوائنٹس) — ڈراپ آف سبق BrainMemory میں محفوظ ہو گیا۔"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Retention ڈیٹا موصول نہیں ہوا۔"
            }
        }
    }

    suspend fun writeCsvExport(
        channel: ChannelEntity,
        snaps: List<ChannelSnapshotEntity>,
        vids: List<VideoStatEntity>
    ): File = withContext(Dispatchers.IO) {
        val csv = YouTubeAnalyticsParser.exportChannelAnalyticsCsv(channel, snaps, vids)
        val out = File(appContext.cacheDir, "toon_pilot_analytics_${channel.id}.csv")
        out.writeText(csv)
        out
    }

    suspend fun writeJsonExport(
        channel: ChannelEntity,
        snaps: List<ChannelSnapshotEntity>,
        vids: List<VideoStatEntity>,
        ins: List<ChannelInsightMetricEntity>
    ): File = withContext(Dispatchers.IO) {
        val json = YouTubeAnalyticsParser.exportChannelAnalyticsJson(channel, snaps, vids, ins)
        val out = File(appContext.cacheDir, "toon_pilot_analytics_${channel.id}.json")
        out.writeText(json)
        out
    }

    suspend fun renderChartPng(
        channel: ChannelEntity,
        snaps: List<ChannelSnapshotEntity>
    ): File = withContext(Dispatchers.IO) {
        val width = 1080
        val height = 620
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(18, 24, 38))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 40f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(176, 190, 197)
            textSize = 26f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(66, 165, 245)
            strokeWidth = 6f
            style = Paint.Style.STROKE
        }
        val gridPaint = Paint().apply {
            color = Color.argb(60, 255, 255, 255)
            strokeWidth = 2f
        }

        val latest = snaps.lastOrNull()
        canvas.drawText("Toon Pilot: ${channel.name}", 48f, 64f, titlePaint)
        canvas.drawText(
            "Subs: ${latest?.subscribers ?: 0} | Total Views: ${latest?.totalViews ?: 0} | Snapshots: ${snaps.size}",
            48f,
            108f,
            subPaint
        )

        val left = 64f
        val top = 150f
        val right = width - 64f
        val bottom = height - 80f

        for (g in 0..3) {
            val y = top + (bottom - top) * (g / 3f)
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        val values = snaps.map { it.dailyViews.takeIf { d -> d > 0L } ?: it.totalViews }
        if (values.size >= 2) {
            val minV = values.minOrNull()?.toFloat() ?: 0f
            val maxV = (values.maxOrNull()?.toFloat() ?: 1f).coerceAtLeast(minV + 1f)
            val path = Path()
            values.forEachIndexed { idx, v ->
                val x = left + (right - left) * (idx.toFloat() / (values.size - 1))
                val norm = (v.toFloat() - minV) / (maxV - minV)
                val y = bottom - norm * (bottom - top)
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)
        } else {
            canvas.drawText("Not enough daily points for trend line yet.", left + 20f, (top + bottom) / 2f, subPaint)
        }

        val outFile = File(appContext.cacheDir, "toon_pilot_chart_${channel.id}.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bitmap.recycle()
        outFile
    }
}

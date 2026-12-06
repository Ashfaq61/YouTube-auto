package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Channels
    @Query("SELECT * FROM channels")
    fun getAllChannels(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels")
    suspend fun getAllChannelsOnce(): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE id = :channelId")
    suspend fun getChannelById(channelId: Long): ChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannel(channel: ChannelEntity): Long

    @Update
    suspend fun updateChannel(channel: ChannelEntity)

    @Delete
    suspend fun deleteChannel(channel: ChannelEntity)

    // Story Bank
    @Query("SELECT * FROM story_bank WHERE channelId = :channelId")
    fun getStoriesForChannel(channelId: Long): Flow<List<StoryBankEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStory(story: StoryBankEntity)

    // Brain Memory
    @Query("SELECT * FROM brain_memory WHERE channelId = :channelId")
    fun getMemoriesForChannel(channelId: Long): Flow<List<BrainMemoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: BrainMemoryEntity)

    // Queue
    @Query("SELECT * FROM queue WHERE channelId = :channelId")
    fun getQueueForChannel(channelId: Long): Flow<List<QueueEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueue(queue: QueueEntity)

    @Update
    suspend fun updateQueue(queue: QueueEntity)

    // Council Sessions
    @Query("SELECT * FROM council_sessions ORDER BY timestamp DESC")
    fun getAllCouncilSessions(): Flow<List<CouncilSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCouncilSession(session: CouncilSessionEntity)

    // Logs
    @Query("SELECT * FROM app_logs ORDER BY timestamp DESC LIMIT 200")
    fun getRecentLogs(): Flow<List<LogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: LogEntity)

    // Phase 7A: Skill Engine
    @Query("SELECT * FROM agent_skills ORDER BY agentName ASC, skillSlug ASC")
    fun getAllSkills(): Flow<List<AgentSkillEntity>>

    @Query("SELECT * FROM agent_skills WHERE (channelId = :channelId OR channelId = 0) AND agentName = :agentName AND enabled = 1 AND isApproved = 1")
    suspend fun getActiveSkillsForAgent(channelId: Long, agentName: String): List<AgentSkillEntity>

    @Query("SELECT COUNT(*) FROM agent_skills")
    suspend fun getSkillCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkill(skill: AgentSkillEntity): Long

    @Update
    suspend fun updateSkill(skill: AgentSkillEntity)

    // Phase 7A: Skill Proposals
    @Query("SELECT * FROM skill_proposals ORDER BY createdAt DESC")
    fun getAllSkillProposals(): Flow<List<SkillProposalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkillProposal(proposal: SkillProposalEntity): Long

    @Update
    suspend fun updateSkillProposal(proposal: SkillProposalEntity)

    // Phase 7A: Experiment Lab
    @Query("SELECT * FROM experiments ORDER BY createdAt DESC")
    fun getAllExperiments(): Flow<List<ExperimentEntity>>

    @Query("SELECT * FROM experiments WHERE channelId = :channelId ORDER BY createdAt DESC")
    fun getExperimentsForChannel(channelId: Long): Flow<List<ExperimentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExperiment(experiment: ExperimentEntity): Long

    @Update
    suspend fun updateExperiment(experiment: ExperimentEntity)

    @Query("SELECT * FROM queue ORDER BY updatedAt DESC, scheduledTime DESC")
    fun getAllQueue(): Flow<List<QueueEntity>>

    @Query("SELECT * FROM queue ORDER BY updatedAt DESC, scheduledTime DESC")
    suspend fun getAllQueueOnce(): List<QueueEntity>

    @Query("SELECT * FROM queue WHERE id = :jobId")
    suspend fun getQueueJobById(jobId: Long): QueueEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueReturnId(queue: QueueEntity): Long

    // Pipeline Steps
    @Query("SELECT * FROM pipeline_steps WHERE jobId = :jobId ORDER BY stepOrder ASC")
    fun getStepsForJob(jobId: Long): Flow<List<PipelineStepEntity>>

    @Query("SELECT * FROM pipeline_steps WHERE jobId = :jobId ORDER BY stepOrder ASC")
    suspend fun getStepsForJobOnce(jobId: Long): List<PipelineStepEntity>

    @Query("SELECT * FROM pipeline_steps ORDER BY id DESC")
    fun getAllPipelineSteps(): Flow<List<PipelineStepEntity>>

    @Query("SELECT * FROM pipeline_steps WHERE status = 'FAILED' ORDER BY endedAt DESC LIMIT 1")
    suspend fun getLatestFailedPipelineStep(): PipelineStepEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPipelineStep(step: PipelineStepEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPipelineSteps(steps: List<PipelineStepEntity>)

    @Update
    suspend fun updatePipelineStep(step: PipelineStepEntity)

    @Query("SELECT * FROM app_logs ORDER BY timestamp DESC LIMIT 200")
    suspend fun getRecentLogsOnce(): List<LogEntity>

    // Compliance Audits
    @Query("SELECT * FROM compliance_audits ORDER BY checkedAt DESC")
    fun getAllComplianceAudits(): Flow<List<ComplianceAuditEntity>>

    @Query("SELECT * FROM compliance_audits WHERE channelId = :channelId ORDER BY checkedAt DESC")
    fun getComplianceAuditsForChannel(channelId: Long): Flow<List<ComplianceAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertComplianceAudit(audit: ComplianceAuditEntity): Long

    // Phase 7A: Video Post-Mortems
    @Query("SELECT * FROM video_post_mortems ORDER BY createdAt DESC")
    fun getAllPostMortems(): Flow<List<VideoPostMortemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPostMortem(postMortem: VideoPostMortemEntity): Long

    // Phase 8B: Channel Analytics Snapshots, Video Stats, Insights, Analyst Reports
    @Query("SELECT * FROM channel_snapshots WHERE channelId = :channelId ORDER BY dateIso ASC")
    fun getSnapshotsForChannel(channelId: Long): Flow<List<ChannelSnapshotEntity>>

    @Query("SELECT * FROM channel_snapshots WHERE channelId = :channelId ORDER BY dateIso ASC")
    suspend fun getSnapshotsForChannelOnce(channelId: Long): List<ChannelSnapshotEntity>

    @Query("SELECT * FROM channel_snapshots ORDER BY capturedAt DESC")
    fun getAllSnapshots(): Flow<List<ChannelSnapshotEntity>>

    @Query("DELETE FROM channel_snapshots WHERE channelId = :channelId AND dateIso = :dateIso AND source = :source")
    suspend fun deleteSnapshotByDate(channelId: Long, dateIso: String, source: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnapshot(snapshot: ChannelSnapshotEntity): Long

    @Query("SELECT * FROM video_stats WHERE channelId = :channelId ORDER BY views DESC")
    fun getVideoStatsForChannel(channelId: Long): Flow<List<VideoStatEntity>>

    @Query("SELECT * FROM video_stats WHERE channelId = :channelId ORDER BY views DESC")
    suspend fun getVideoStatsForChannelOnce(channelId: Long): List<VideoStatEntity>

    @Query("DELETE FROM video_stats WHERE channelId = :channelId")
    suspend fun clearVideoStatsForChannel(channelId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideoStats(videos: List<VideoStatEntity>)

    @Query("SELECT * FROM channel_insight_metrics WHERE channelId = :channelId ORDER BY valuePrimary DESC")
    fun getInsightsForChannel(channelId: Long): Flow<List<ChannelInsightMetricEntity>>

    @Query("DELETE FROM channel_insight_metrics WHERE channelId = :channelId AND category = :category")
    suspend fun clearInsightsForChannelCategory(channelId: Long, category: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInsightMetrics(metrics: List<ChannelInsightMetricEntity>)

    @Query("SELECT * FROM analyst_reports WHERE channelId = :channelId ORDER BY createdAt DESC")
    fun getReportsForChannel(channelId: Long): Flow<List<AnalystReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnalystReport(report: AnalystReportEntity): Long

    // Phase 9A: Watchlist Channels, Daily Watchlist Snapshots, Video Intelligence, Competitor Reports
    @Query("SELECT * FROM watchlist_channels WHERE channelId = :channelId ORDER BY lastSyncedAt DESC")
    fun getWatchlistForChannel(channelId: Long): Flow<List<WatchlistChannelEntity>>

    @Query("SELECT * FROM watchlist_channels ORDER BY lastSyncedAt DESC")
    suspend fun getAllWatchlistOnce(): List<WatchlistChannelEntity>

    @Query("SELECT * FROM watchlist_channels WHERE channelId = :channelId AND youtubeChannelId = :ytChannelId LIMIT 1")
    suspend fun getWatchlistByYoutubeId(channelId: Long, ytChannelId: String): WatchlistChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchlistChannel(item: WatchlistChannelEntity): Long

    @Update
    suspend fun updateWatchlistChannel(item: WatchlistChannelEntity)

    @Delete
    suspend fun deleteWatchlistChannel(item: WatchlistChannelEntity)

    @Query("SELECT * FROM watchlist_snapshots WHERE youtubeChannelId = :ytChannelId AND channelId = :channelId ORDER BY dateIso ASC")
    fun getWatchlistSnapshots(channelId: Long, ytChannelId: String): Flow<List<WatchlistSnapshotEntity>>

    @Query("SELECT * FROM watchlist_snapshots WHERE youtubeChannelId = :ytChannelId AND channelId = :channelId ORDER BY dateIso ASC")
    suspend fun getWatchlistSnapshotsOnce(channelId: Long, ytChannelId: String): List<WatchlistSnapshotEntity>

    @Query("DELETE FROM watchlist_snapshots WHERE channelId = :channelId AND youtubeChannelId = :ytChannelId AND dateIso = :dateIso")
    suspend fun deleteWatchlistSnapshotForDate(channelId: Long, ytChannelId: String, dateIso: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchlistSnapshot(snapshot: WatchlistSnapshotEntity): Long

    @Query("SELECT * FROM video_intelligence WHERE channelId = :channelId ORDER BY analyzedAt DESC")
    fun getVideoIntelligenceForChannel(channelId: Long): Flow<List<VideoIntelligenceEntity>>

    @Query("SELECT * FROM video_intelligence WHERE channelId = :channelId AND videoId = :videoId LIMIT 1")
    suspend fun getVideoIntelligenceByVideoId(channelId: Long, videoId: String): VideoIntelligenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideoIntelligence(item: VideoIntelligenceEntity): Long

    @Update
    suspend fun updateVideoIntelligence(item: VideoIntelligenceEntity)

    @Query("SELECT * FROM competitor_reports WHERE channelId = :channelId ORDER BY createdAt DESC")
    fun getCompetitorReportsForChannel(channelId: Long): Flow<List<CompetitorReportEntity>>

    @Query("SELECT * FROM competitor_reports WHERE channelId = :channelId ORDER BY createdAt DESC")
    suspend fun getCompetitorReportsOnce(channelId: Long): List<CompetitorReportEntity>

    @Query("SELECT * FROM watchlist_channels WHERE channelId = :channelId ORDER BY lastSyncedAt DESC")
    suspend fun getWatchlistForChannelOnce(channelId: Long): List<WatchlistChannelEntity>

    @Query("SELECT * FROM video_intelligence WHERE channelId = :channelId ORDER BY analyzedAt DESC")
    suspend fun getVideoIntelligenceOnce(channelId: Long): List<VideoIntelligenceEntity>

    @Query("SELECT * FROM analyst_reports WHERE channelId = :channelId ORDER BY createdAt DESC")
    suspend fun getAnalystReportsOnce(channelId: Long): List<AnalystReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCompetitorReport(report: CompetitorReportEntity): Long

    // Phase 9B: SEO Packages, AI Assistant Messages, Saved Reports
    @Query("SELECT * FROM seo_packages WHERE channelId = :channelId ORDER BY createdAt DESC")
    fun getSeoPackagesForChannel(channelId: Long): Flow<List<SeoPackageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSeoPackage(pkg: SeoPackageEntity): Long

    @Query("SELECT * FROM assistant_messages WHERE channelId = :channelId ORDER BY createdAt ASC")
    fun getAssistantMessages(channelId: Long): Flow<List<AssistantMessageEntity>>

    @Query("SELECT * FROM assistant_messages WHERE channelId = :channelId ORDER BY createdAt DESC LIMIT 12")
    suspend fun getRecentAssistantMessagesOnce(channelId: Long): List<AssistantMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAssistantMessage(msg: AssistantMessageEntity): Long

    @Query("DELETE FROM assistant_messages WHERE channelId = :channelId")
    suspend fun clearAssistantMessages(channelId: Long)

    @Query("SELECT * FROM saved_reports WHERE channelId = :channelId ORDER BY createdAt DESC")
    fun getSavedReportsForChannel(channelId: Long): Flow<List<SavedReportEntity>>

    @Query("SELECT * FROM saved_reports WHERE channelId = :channelId ORDER BY createdAt DESC")
    suspend fun getSavedReportsOnce(channelId: Long): List<SavedReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedReport(report: SavedReportEntity): Long

    // Phase 9C: Safe AI Tools Marketplace Review List
    @Query("SELECT * FROM saved_marketplace_tools WHERE channelId = :channelId ORDER BY savedAt DESC")
    fun getSavedMarketplaceTools(channelId: Long): Flow<List<SavedMarketplaceToolEntity>>

    @Query("SELECT * FROM saved_marketplace_tools WHERE channelId = :channelId ORDER BY savedAt DESC")
    suspend fun getSavedMarketplaceToolsOnce(channelId: Long): List<SavedMarketplaceToolEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedMarketplaceTool(tool: SavedMarketplaceToolEntity): Long

    @Delete
    suspend fun deleteSavedMarketplaceTool(tool: SavedMarketplaceToolEntity)

    // Part B: Asset Licenses, Cartoon Character Library, Append-Only Audit Log
    @Query("SELECT * FROM asset_licenses WHERE channelId = :channelId OR channelId = 0 ORDER BY recordedAt DESC")
    fun getAssetLicenses(channelId: Long): Flow<List<AssetLicenseEntity>>

    @Query("SELECT * FROM asset_licenses WHERE assetKey = :assetKey LIMIT 1")
    suspend fun getAssetLicenseByKey(assetKey: String): AssetLicenseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAssetLicense(license: AssetLicenseEntity): Long

    @Query("SELECT * FROM cartoon_characters WHERE channelId = :channelId OR channelId = 0 ORDER BY isBuiltIn DESC, id ASC")
    fun getCartoonCharacters(channelId: Long): Flow<List<CartoonCharacterEntity>>

    @Query("SELECT * FROM cartoon_characters WHERE channelId = :channelId OR channelId = 0 ORDER BY isBuiltIn DESC, id ASC")
    suspend fun getCartoonCharactersOnce(channelId: Long): List<CartoonCharacterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCartoonCharacter(character: CartoonCharacterEntity): Long

    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC LIMIT 300")
    fun getAuditLogs(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs WHERE channelId = :channelId ORDER BY createdAt DESC LIMIT 200")
    suspend fun getAuditLogsForChannelOnce(channelId: Long): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun appendAuditLog(entry: AuditLogEntity): Long

    // Part C: SupoClip clip_jobs and clips
    @Query("SELECT * FROM clip_jobs ORDER BY updatedAt DESC")
    fun getAllClipJobs(): Flow<List<ClipJobEntity>>

    @Query("SELECT * FROM clip_jobs WHERE channelId = :channelId ORDER BY updatedAt DESC")
    fun getClipJobsForChannel(channelId: Long): Flow<List<ClipJobEntity>>

    @Query("SELECT * FROM clip_jobs WHERE state IN ('QUEUED', 'UPLOADING_SOURCE', 'TASK_CREATED', 'PROCESSING') ORDER BY updatedAt ASC")
    suspend fun getResumableClipJobsOnce(): List<ClipJobEntity>

    @Query("SELECT * FROM clip_jobs WHERE id = :id LIMIT 1")
    suspend fun getClipJobById(id: Long): ClipJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClipJob(job: ClipJobEntity): Long

    @Update
    suspend fun updateClipJob(job: ClipJobEntity)

    @Query("SELECT * FROM clips ORDER BY viralityScore DESC, updatedAt DESC")
    fun getAllClips(): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clips WHERE channelId = :channelId ORDER BY viralityScore DESC, updatedAt DESC")
    fun getClipsForChannel(channelId: Long): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clips WHERE clipJobId = :clipJobId ORDER BY viralityScore DESC")
    suspend fun getClipsForJobOnce(clipJobId: Long): List<ClipEntity>

    @Query("SELECT * FROM clips WHERE remoteTaskId = :remoteTaskId AND remoteClipId = :remoteClipId LIMIT 1")
    suspend fun getClipByRemoteId(remoteTaskId: String, remoteClipId: String): ClipEntity?

    @Query("SELECT * FROM clips WHERE id = :id LIMIT 1")
    suspend fun getClipById(id: Long): ClipEntity?

    @Query("SELECT * FROM clips WHERE publishState IN ('APPROVED', 'FAILED_RETRY_QUEUED') ORDER BY updatedAt ASC")
    suspend fun getClipsPendingPublishOnce(): List<ClipEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClip(clip: ClipEntity): Long

    @Update
    suspend fun updateClip(clip: ClipEntity)

    // Part D: Instinct Memory & Synchronous BrainMemory Access
    @Query("SELECT * FROM brain_memory WHERE channelId = :channelId ORDER BY timestamp DESC")
    suspend fun getMemoriesForChannelOnce(channelId: Long): List<BrainMemoryEntity>

    @Query("SELECT * FROM instincts WHERE channelId = :channelId ORDER BY confidence DESC, totalMeasuredViews DESC")
    fun getInstinctsForChannel(channelId: Long): Flow<List<InstinctEntity>>

    @Query("SELECT * FROM instincts WHERE channelId = :channelId ORDER BY confidence DESC, totalMeasuredViews DESC")
    suspend fun getInstinctsForChannelOnce(channelId: Long): List<InstinctEntity>

    @Query("DELETE FROM instincts WHERE channelId = :channelId")
    suspend fun clearInstinctsForChannel(channelId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInstincts(instincts: List<InstinctEntity>)

    // Free AI Autonomous Job Manager & Model Download Cache (v12)
    @Query("SELECT * FROM free_ai_jobs ORDER BY updatedAt DESC LIMIT 100")
    fun getAllFreeAiJobs(): Flow<List<FreeAiJobEntity>>

    @Query("SELECT * FROM free_ai_jobs ORDER BY updatedAt DESC LIMIT 100")
    suspend fun getAllFreeAiJobsOnce(): List<FreeAiJobEntity>

    @Query("SELECT * FROM free_ai_jobs WHERE status IN ('QUEUED', 'FAILED_RETRYABLE', 'POLLING') ORDER BY createdAt ASC")
    suspend fun getPendingFreeAiJobsOnce(): List<FreeAiJobEntity>

    @Query("SELECT * FROM free_ai_jobs WHERE id = :jobId LIMIT 1")
    suspend fun getFreeAiJobById(jobId: Long): FreeAiJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFreeAiJob(job: FreeAiJobEntity): Long

    @Update
    suspend fun updateFreeAiJob(job: FreeAiJobEntity)

    @Query("SELECT * FROM free_ai_model_cache ORDER BY lastUsedAt DESC")
    fun getAllModelCacheEntries(): Flow<List<FreeAiModelCacheEntity>>

    @Query("SELECT * FROM free_ai_model_cache ORDER BY lastUsedAt ASC")
    suspend fun getAllModelCacheEntriesOnce(): List<FreeAiModelCacheEntity>

    @Query("SELECT * FROM free_ai_model_cache WHERE artifactKey = :artifactKey LIMIT 1")
    suspend fun getModelCacheEntryByKey(artifactKey: String): FreeAiModelCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertModelCacheEntry(entry: FreeAiModelCacheEntity): Long

    @Delete
    suspend fun deleteModelCacheEntry(entry: FreeAiModelCacheEntity)

    // AI Web Operator (v14)
    @Query("SELECT * FROM web_operator_bookmarks ORDER BY createdAt DESC")
    fun getAllBrowserBookmarks(): Flow<List<BrowserBookmarkEntity>>

    @Query("SELECT * FROM web_operator_bookmarks WHERE url = :url LIMIT 1")
    suspend fun getBrowserBookmarkByUrl(url: String): BrowserBookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBrowserBookmark(bookmark: BrowserBookmarkEntity): Long

    @Delete
    suspend fun deleteBrowserBookmark(bookmark: BrowserBookmarkEntity)

    @Query("SELECT * FROM web_operator_history ORDER BY visitedAt DESC LIMIT 150")
    fun getBrowserHistory(): Flow<List<BrowserHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBrowserHistory(item: BrowserHistoryEntity): Long

    @Query("DELETE FROM web_operator_history")
    suspend fun clearBrowserHistory()

    @Query("SELECT * FROM web_operator_downloads ORDER BY updatedAt DESC LIMIT 100")
    fun getAllBrowserDownloads(): Flow<List<BrowserDownloadEntity>>

    @Query("SELECT * FROM web_operator_downloads ORDER BY updatedAt DESC LIMIT 100")
    suspend fun getAllBrowserDownloadsOnce(): List<BrowserDownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBrowserDownload(download: BrowserDownloadEntity): Long

    @Update
    suspend fun updateBrowserDownload(download: BrowserDownloadEntity)

    @Query("SELECT * FROM web_operator_sites ORDER BY qualityScore DESC, lastCheckedAt DESC")
    fun getAllVideoWebsites(): Flow<List<VideoWebsiteDirectoryEntity>>

    @Query("SELECT * FROM web_operator_sites ORDER BY qualityScore DESC, lastCheckedAt DESC")
    suspend fun getAllVideoWebsitesOnce(): List<VideoWebsiteDirectoryEntity>

    @Query("SELECT * FROM web_operator_sites WHERE domain = :domain LIMIT 1")
    suspend fun getVideoWebsiteByDomain(domain: String): VideoWebsiteDirectoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideoWebsite(site: VideoWebsiteDirectoryEntity): Long

    @Update
    suspend fun updateVideoWebsite(site: VideoWebsiteDirectoryEntity)

    @Query("SELECT * FROM web_operator_tasks ORDER BY updatedAt DESC LIMIT 100")
    fun getAllWebOperatorTasks(): Flow<List<WebOperatorTaskEntity>>

    @Query("SELECT * FROM web_operator_tasks ORDER BY updatedAt DESC LIMIT 100")
    suspend fun getAllWebOperatorTasksOnce(): List<WebOperatorTaskEntity>

    @Query("SELECT * FROM web_operator_tasks WHERE status IN ('QUEUED', 'RUNNING', 'PAUSED') ORDER BY updatedAt ASC")
    suspend fun getResumableWebOperatorTasksOnce(): List<WebOperatorTaskEntity>

    @Query("SELECT * FROM web_operator_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getWebOperatorTaskById(taskId: Long): WebOperatorTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWebOperatorTask(task: WebOperatorTaskEntity): Long

    @Update
    suspend fun updateWebOperatorTask(task: WebOperatorTaskEntity)

    @Query("SELECT * FROM web_operator_audit ORDER BY createdAt DESC LIMIT 250")
    fun getWebOperatorAuditLogs(): Flow<List<WebOperatorAuditEntity>>

    @Query("SELECT * FROM web_operator_audit WHERE taskId = :taskId ORDER BY createdAt DESC LIMIT 200")
    suspend fun getWebOperatorAuditLogsForTaskOnce(taskId: Long): List<WebOperatorAuditEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun appendWebOperatorAudit(entry: WebOperatorAuditEntity): Long

    // AI Web Browser Video Library (v15)
    @Query("SELECT * FROM web_library_videos ORDER BY createdAt DESC LIMIT 100")
    fun getAllWebLibraryVideos(): Flow<List<WebLibraryVideoEntity>>

    @Query("SELECT * FROM web_library_videos ORDER BY createdAt DESC LIMIT 100")
    suspend fun getAllWebLibraryVideosOnce(): List<WebLibraryVideoEntity>

    @Query("SELECT * FROM web_library_videos WHERE id = :id LIMIT 1")
    suspend fun getWebLibraryVideoById(id: Long): WebLibraryVideoEntity?

    @Query("SELECT * FROM web_library_videos WHERE queueJobId = :queueJobId LIMIT 1")
    suspend fun getWebLibraryVideoByQueueJobId(queueJobId: Long): WebLibraryVideoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWebLibraryVideo(video: WebLibraryVideoEntity): Long

    @Update
    suspend fun updateWebLibraryVideo(video: WebLibraryVideoEntity)

    @Delete
    suspend fun deleteWebLibraryVideo(video: WebLibraryVideoEntity)

    // Cinematic Film Studio (v16)
    @Query("SELECT * FROM cinematic_projects ORDER BY updatedAt DESC LIMIT 100")
    fun getAllCinematicProjects(): Flow<List<CinematicProjectEntity>>

    @Query("SELECT * FROM cinematic_projects WHERE id = :id LIMIT 1")
    suspend fun getCinematicProjectById(id: Long): CinematicProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCinematicProject(project: CinematicProjectEntity): Long

    @Update
    suspend fun updateCinematicProject(project: CinematicProjectEntity)

    @Delete
    suspend fun deleteCinematicProject(project: CinematicProjectEntity)

    @Query("SELECT * FROM cinematic_assets WHERE projectId = :projectId")
    fun getAssetsForProject(projectId: Long): Flow<List<CinematicAssetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCinematicAsset(asset: CinematicAssetEntity): Long

    @Query("SELECT * FROM cinematic_sources WHERE projectId = :projectId")
    fun getSourcesForProject(projectId: Long): Flow<List<CinematicSourceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCinematicSource(source: CinematicSourceEntity): Long
}





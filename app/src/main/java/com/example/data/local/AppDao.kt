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

    // Phase 7A: Video Post-Mortems
    @Query("SELECT * FROM video_post_mortems ORDER BY createdAt DESC")
    fun getAllPostMortems(): Flow<List<VideoPostMortemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPostMortem(postMortem: VideoPostMortemEntity): Long
}

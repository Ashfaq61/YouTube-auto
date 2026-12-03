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
}

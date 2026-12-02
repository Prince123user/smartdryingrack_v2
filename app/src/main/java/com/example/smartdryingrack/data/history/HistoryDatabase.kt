package com.example.smartdryingrack.data.history

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.smartdryingrack.data.repository.decodeEvents
import com.example.smartdryingrack.data.repository.decodeTemperatureHistory
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackEvent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Entity(tableName = "events")
data class EventEntity(@PrimaryKey val id: Long, val type: String, val timestamp: Long, val read: Boolean)

@Entity(tableName = "climate")
data class ClimateEntity(@PrimaryKey val timestamp: Long, val celsius: Float, val humidity: Float?)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM events ORDER BY id DESC LIMIT :limit") fun events(limit: Int): List<EventEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun insertEvent(event: EventEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun insertEvents(events: List<EventEntity>)
    @Query("UPDATE events SET read = 1 WHERE id = :id") fun markRead(id: Long)
    @Query("UPDATE events SET read = 1") fun markAllRead()
    @Query("DELETE FROM events") fun clearEvents()
    @Query("DELETE FROM events WHERE timestamp < :olderThan OR id NOT IN (SELECT id FROM events ORDER BY id DESC LIMIT :keep)")
    fun pruneEvents(olderThan: Long, keep: Int)
    @Query("SELECT COUNT(*) FROM events") fun eventCount(): Int
    @Query("SELECT * FROM climate WHERE timestamp >= :since ORDER BY timestamp") fun samples(since: Long): List<ClimateEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun insertSample(sample: ClimateEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun insertSamples(samples: List<ClimateEntity>)
    @Query("DELETE FROM climate WHERE timestamp < :olderThan") fun pruneSamples(olderThan: Long)
    @Query("SELECT COUNT(*) FROM climate") fun sampleCount(): Int
}

@Database(entities = [EventEntity::class, ClimateEntity::class], version = 1, exportSchema = true)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun dao(): HistoryDao
}

/** Room-backed history. On first use it imports the 0.2.x SharedPreferences history once. */
@Singleton
class RoomHistoryStore @Inject constructor(@ApplicationContext private val context: Context) : HistoryStore {
    private val dao by lazy {
        Room.databaseBuilder(context, HistoryDatabase::class.java, "history.db").build().dao().also(::importLegacy)
    }

    private fun importLegacy(dao: HistoryDao) {
        val events = context.getSharedPreferences("rack_events", Context.MODE_PRIVATE)
        events.getString("events", null)?.let { json ->
            if (dao.eventCount() == 0) runCatching { decodeEvents(json) }.getOrNull()?.let { list -> dao.insertEvents(list.map { it.toEntity() }) }
            events.edit().remove("events").apply()
        }
        val climate = context.getSharedPreferences("rack_temperature", Context.MODE_PRIVATE)
        climate.getString("points", null)?.let { json ->
            if (dao.sampleCount() == 0) runCatching { decodeTemperatureHistory(json) }.getOrNull()
                ?.let { list -> dao.insertSamples(list.map { ClimateEntity(it.timestamp, it.celsius, null) }) }
            climate.edit().remove("points").apply()
        }
    }

    override fun loadEvents(limit: Int) = dao.events(limit).mapNotNull { it.toEvent() }
    override fun insertEvent(event: RackEvent) = dao.insertEvent(event.toEntity())
    override fun markRead(id: Long) = dao.markRead(id)
    override fun markAllRead() = dao.markAllRead()
    override fun clearEvents() = dao.clearEvents()
    override fun pruneEvents(olderThan: Long, keepNewest: Int) = dao.pruneEvents(olderThan, keepNewest)
    override fun loadSamples(since: Long) = dao.samples(since).map { ClimateSample(it.timestamp, it.celsius, it.humidity) }
    override fun insertSample(sample: ClimateSample) = dao.insertSample(ClimateEntity(sample.timestamp, sample.celsius, sample.humidity))
    override fun pruneSamples(olderThan: Long) = dao.pruneSamples(olderThan)
}

private fun RackEvent.toEntity() = EventEntity(id, type.name, timestamp, read)
// An event type removed in a later version is skipped rather than crashing the history.
private fun EventEntity.toEvent() = runCatching { RackEvent(id, EventType.valueOf(type), timestamp, read) }.getOrNull()

@Module
@InstallIn(SingletonComponent::class)
abstract class HistoryModule {
    @Binds abstract fun bindHistoryStore(impl: RoomHistoryStore): HistoryStore
}

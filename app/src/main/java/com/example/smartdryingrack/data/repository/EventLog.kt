package com.example.smartdryingrack.data.repository

import com.example.smartdryingrack.data.history.HistoryStore
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/** The 0.2.x SharedPreferences format, kept to import old history once. */
fun encodeEvents(events: List<RackEvent>): String = JSONArray().apply {
    events.forEach { event -> put(JSONObject().put("id", event.id).put("type", event.type.name)
        .put("timestamp", event.timestamp).put("read", event.read)) }
}.toString()

fun decodeEvents(value: String): List<RackEvent> {
    val array = JSONArray(value)
    return (0 until array.length()).map { index ->
        val item = array.getJSONObject(index)
        RackEvent(item.getLong("id"), EventType.valueOf(item.getString("type")), item.getLong("timestamp"), item.getBoolean("read"))
    }
}

/** Events kept: the newest [MAX_EVENTS], at most [RETENTION_MS] old. */
const val MAX_EVENTS = 2000
const val EVENT_RETENTION_MS = 365L * 24 * 60 * 60 * 1000

/**
 * Rack event history. The list is updated at once in memory; the database write happens on a
 * single background thread in the same order, so the UI never waits for storage.
 */
@Singleton
class EventLog internal constructor(
    private val store: HistoryStore,
    private val io: ExecutorService,
    private val clock: () -> Long
) {
    @Inject constructor(store: HistoryStore) : this(store, Executors.newSingleThreadExecutor(), System::currentTimeMillis)

    private val _events = MutableStateFlow(
        runCatching { io.submit<List<RackEvent>> { store.loadEvents(MAX_EVENTS) }.get() }.getOrDefault(emptyList())
    )
    val events = _events.asStateFlow()
    private var nextId = _events.value.maxOfOrNull { it.id } ?: 0L

    @Synchronized fun record(type: EventType) {
        val event = RackEvent(++nextId, type, clock())
        _events.value = (listOf(event) + _events.value).take(MAX_EVENTS)
        io.execute {
            store.insertEvent(event)
            store.pruneEvents(event.timestamp - EVENT_RETENTION_MS, MAX_EVENTS)
        }
    }
    @Synchronized fun markRead(id: Long) {
        _events.value = _events.value.map { if (it.id == id) it.copy(read = true) else it }
        io.execute { store.markRead(id) }
    }
    @Synchronized fun markAllRead() {
        _events.value = _events.value.map { it.copy(read = true) }
        io.execute { store.markAllRead() }
    }
    @Synchronized fun clear() {
        _events.value = emptyList()
        io.execute { store.clearEvents() }
    }
}

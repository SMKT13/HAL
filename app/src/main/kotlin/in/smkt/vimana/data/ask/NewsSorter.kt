package `in`.smkt.vimana.data.ask

import android.content.Context
import `in`.smkt.vimana.core.news.NewsLabel
import `in`.smkt.vimana.core.news.NewsSorting
import `in`.smkt.vimana.core.news.NewsType
import `in`.smkt.vimana.data.db.AnnouncementEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Optional labels for HAL headlines from Gemini Decision (off by default). Only headline text is sent, never positions.
 * Labels are a cache kept outside the database: they can always be asked for again, and are not in backups.
 * A headline without a label is treated exactly as before, so a failure here hides nothing.
 */
class NewsSorter(
    context: Context,
    private val db: VimanaDatabase,
    private val gemini: GeminiClient,
    /** The switch is on, Gemini may be used and a key is saved. */
    private val enabled: Flow<Boolean>,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val stored = MutableStateFlow(load())
    private val lock = Mutex()

    /** Labels by news id, or null while sorting is off. */
    val labels: Flow<Map<String, NewsLabel>?> = combine(enabled, stored) { on, l -> if (on) l else null }

    /** Labels recent headlines that have none yet. Returns how many were labelled; throws [GeminiException] on failure. */
    suspend fun update(nowMillis: Long = System.currentTimeMillis()): Int = lock.withLock {
        if (!enabled.first()) return 0
        val recent = db.announcements().observeTop(MAX_NEWS).first().filter { nowMillis - it.publishedAtMillis < KEEP_MS }
        val todo = recent.filter { it.id !in stored.value }
        var done = 0
        for (batch in todo.chunked(NewsSorting.BATCH)) {
            val found = ask(batch)
            // Old headlines drop out, so the cache stays small. Each batch is kept even if a later one fails.
            save((stored.value + found).filterKeys { id -> recent.any { it.id == id } })
            done += found.size
        }
        done
    }

    private suspend fun ask(batch: List<AnnouncementEntity>): Map<String, NewsLabel> {
        val labels = NewsSorting.parse(gemini.decide(NewsSorting.request(batch.map { it.title })), batch.size)
        return batch.zip(labels).mapNotNull { (n, l) -> l?.let { n.id to it } }.toMap()
    }

    private fun save(l: Map<String, NewsLabel>) {
        prefs.edit().clear().apply { l.forEach { (id, v) -> putString(id, "${v.type.name}|${v.importance}") } }.apply()
        stored.value = l
    }

    private fun load(): Map<String, NewsLabel> = prefs.all.mapNotNull { (id, v) ->
        val (type, p) = (v as? String)?.split('|')?.takeIf { it.size == 2 } ?: return@mapNotNull null
        val t = NewsType.entries.firstOrNull { it.name == type } ?: return@mapNotNull null
        p.toDoubleOrNull()?.let { id to NewsLabel(t, it) }
    }.toMap()

    companion object {
        private const val PREFS = "news_labels"
        private const val MAX_NEWS = 30
        private const val KEEP_MS = 7 * 24 * 3_600_000L
    }
}

/** News to show first: important items of the last week, then the rest in their usual order. Unsorted news keeps its order. */
fun materialFirst(news: List<AnnouncementEntity>, labels: Map<String, NewsLabel>?, count: Int): List<AnnouncementEntity> =
    (if (labels == null) news else news.sortedByDescending { labels[it.id]?.important == true }).take(count)

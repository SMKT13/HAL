package `in`.smkt.vimana.data.backup

import `in`.smkt.vimana.data.settings.DEFAULT_RISK_BPS
import android.content.ContentValues
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.backup.BackupCrypto
import `in`.smkt.vimana.core.backup.BackupException
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.SettingsRepository
import `in`.smkt.vimana.data.settings.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import android.database.sqlite.SQLiteDatabase
import java.time.LocalDate
import java.util.Base64
import kotlinx.serialization.json.JsonElement

/** What a backup file holds, shown to the user before anything is replaced. */
data class BackupPreview(val createdAtMillis: Long, val appVersion: String, val counts: Map<String, Int>)

/**
 * Backs up the user's own records (not market data, which can be downloaded again, and never
 * the Upstox token or Gemini key). Restore replaces those records in one database transaction
 * and adds an audit entry; it is only run after the user confirms the preview.
 */
class BackupRepository(private val db: VimanaDatabase, private val settings: SettingsRepository) {
    companion object {
        const val FORMAT = "vimana-backup"
        const val FORMAT_VERSION = 1
        /** Far above any real backup (records only, no market data); stops a wrong large file from filling memory. */
        const val MAX_BYTES = 50L * 1024 * 1024

        /** Reads a backup file, refusing anything over [max] bytes before it is all in memory. */
        fun readLimited(input: java.io.InputStream, max: Long = MAX_BYTES): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(BUFFER)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > max) throw BackupException("This file is too large to be a Vimana backup")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
        private const val BUFFER = 64 * 1024
        /** Order matters for restore (parents first). */
        val TABLES = listOf(
            "transactions", "realised_adjustments", "trade_plans", "journal_entries", "audit_log", "announcements", "chat_messages",
            "signals", "signal_takes", "price_alerts", "fee_schedule", "daily_mtm", "ai_briefings", "trade_tags",
        )
        val LABELS = mapOf(
            "transactions" to "Transactions", "realised_adjustments" to "Historical P&L entries", "trade_plans" to "Trade plans",
            "journal_entries" to "Journal notes", "audit_log" to "Audit entries", "announcements" to "News items", "chat_messages" to "Ask Vimana messages",
            "signals" to "Signal ledger", "signal_takes" to "Your signal trades",
            "price_alerts" to "Price alerts", "fee_schedule" to "Charge rates", "daily_mtm" to "Daily P&L history",
            "ai_briefings" to "AI briefings", "trade_tags" to "Journal tags",
        )
    }

    private val sql: SupportSQLiteDatabase get() = db.openHelper.writableDatabase

    suspend fun export(password: CharArray, appVersion: String): ByteArray = withContext(Dispatchers.IO) {
        val s = settings.settings.first()
        val json = buildJsonObject {
            put("format", FORMAT); put("formatVersion", FORMAT_VERSION); put("dbVersion", VimanaDatabase.VERSION)
            put("createdAt", System.currentTimeMillis()); put("appVersion", appVersion)
            put("settings", buildJsonObject {
                put("theme", s.theme.name); put("costMethod", s.costMethod.name)
                s.monthlyLossCapPaise?.let { put("monthlyLossCapPaise", it) }
                s.recoveryTargetEpochDay?.let { put("recoveryTargetEpochDay", it) }
                put("signalCostPaise", s.signalCostPaise)
                put("slippageTicks", s.slippageTicks)
                s.tradingCapitalPaise?.let { put("tradingCapitalPaise", it) }
                put("riskPerTradeBps", s.riskPerTradeBps)
                put("showExtras", s.showExtras)
                // Always written, empty when off, so a backup from before 1.21.0 can be told apart.
                put("closingLevels", buildJsonObject {
                    s.closingLevels?.let { l ->
                        l.exitBelow?.let { put("exitBelowPaise", it.value) }
                        l.stepUpAbove?.let { put("stepUpAbovePaise", it.value) }
                        l.exitAfterStepUp?.let { put("exitAfterStepUpPaise", it.value) }
                        put("setOnEpochDay", l.setOn.toEpochDay())
                        l.steppedUpOn?.let { put("steppedUpOnEpochDay", it.toEpochDay()) }
                    }
                })
                put("myRules", s.myRules.orEmpty())
            })
            put("tables", buildJsonObject { TABLES.forEach { t -> put(t, dumpTable(t)) } })
        }
        BackupCrypto.encrypt(json.toString().toByteArray(Charsets.UTF_8), password)
    }

    private fun dumpTable(table: String): JsonObject {
        sql.query("SELECT * FROM `$table`").use { c ->
            val cols = c.columnNames.toList()
            val rows = buildJsonArray {
                while (c.moveToNext()) add(buildJsonArray { cols.indices.forEach { i -> add(cell(c, i)) } })
            }
            return buildJsonObject { put("columns", JsonArray(cols.map { JsonPrimitive(it) })); put("rows", rows) }
        }
    }

    private fun cell(c: Cursor, i: Int) = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> JsonNull
        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
        Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
        Cursor.FIELD_TYPE_BLOB -> buildJsonObject { put("b64", Base64.getEncoder().encodeToString(c.getBlob(i))) }
        else -> JsonPrimitive(c.getString(i))
    }

    /** Decrypts and checks a backup without changing anything. */
    suspend fun read(data: ByteArray, password: CharArray): Pair<BackupPreview, JsonObject> = withContext(Dispatchers.Default) {
        val root = try { Json.parseToJsonElement(BackupCrypto.decrypt(data, password).toString(Charsets.UTF_8)).jsonObject } catch (e: BackupException) { throw e } catch (e: IllegalArgumentException) {
            throw BackupException("The backup content is not readable", e)
        }
        if (root["format"]?.jsonPrimitive?.contentOrNull != FORMAT) throw BackupException("This is not a Vimana backup file")
        val fv = root["formatVersion"]?.jsonPrimitive?.longOrNull ?: 0
        val dbv = root["dbVersion"]?.jsonPrimitive?.longOrNull ?: 0
        if (fv > FORMAT_VERSION || dbv > VimanaDatabase.VERSION) throw BackupException("This backup was made by a newer version of Vimana. Update the app first.")
        val tables = root["tables"]?.jsonObject ?: throw BackupException("Backup has no data")
        val counts = TABLES.associateWith { t -> (tables[t] as? JsonObject)?.get("rows")?.jsonArray?.size ?: 0 }
        BackupPreview(root["createdAt"]?.jsonPrimitive?.longOrNull ?: 0, root["appVersion"]?.jsonPrimitive?.contentOrNull ?: "?", counts) to root
    }

    /** Replaces the user's records with the backup's. All or nothing. */
    suspend fun restore(root: JsonObject) = withContext(Dispatchers.IO) {
        val tables = root["tables"]!!.jsonObject
        val w = sql
        w.beginTransaction()
        try {
            // This phone's own audit history is kept: entries the backup does not have are added back after it
            // (review finding 13; restore used to replace the whole log with the backup's).
            val ownAudit = auditRows(w)
            TABLES.reversed().forEach { w.execSQL("DELETE FROM `$it`") }
            TABLES.forEach { t ->
                val tbl = tables[t] as? JsonObject ?: return@forEach
                val existing = currentColumns(w, t)
                val cols = tbl["columns"]!!.jsonArray.map { it.jsonPrimitive.content }
                tbl["rows"]!!.jsonArray.forEach { row ->
                    val cv = ContentValues()
                    row.jsonArray.forEachIndexed { i, v -> if (cols[i] in existing) putValue(cv, cols[i], v) }
                    w.insert(t, SQLiteDatabase.CONFLICT_ABORT, cv)
                }
            }
            val restored = auditRows(w).toSet()
            ownAudit.filter { it !in restored }.forEach { a ->
                w.insert("audit_log", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                    put("atMillis", a.atMillis); put("entity", a.entity); put("entityId", a.entityId); put("action", a.action); put("detail", a.detail)
                })
            }
            val counts = TABLES.joinToString { t -> "${(tables[t] as? JsonObject)?.get("rows")?.jsonArray?.size ?: 0} $t" }
            w.insert("audit_log", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                put("atMillis", System.currentTimeMillis()); put("entity", "backup"); put("entityId", 0L); put("action", "RESTORE")
                put("detail", "Restored backup created ${root["createdAt"]?.jsonPrimitive?.longOrNull} (app ${root["appVersion"]?.jsonPrimitive?.contentOrNull}): $counts")
            })
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        // Room observers watch these tables; tell them the data changed underneath.
        db.invalidationTracker.refreshVersionsAsync()
        // Settings live outside the database, so they are written after the records are committed. If that fails,
        // say plainly that the records were restored and the settings were not, instead of "nothing changed".
        try {
            settingsWriter(root["settings"] as? JsonObject ?: JsonObject(emptyMap()))
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            throw BackupException("Records were restored, but settings could not be: ${e.javaClass.simpleName}. Check them in Settings.", e)
        }
    }

    private data class AuditRow(val atMillis: Long, val entity: String, val entityId: Long, val action: String, val detail: String)

    private fun auditRows(w: SupportSQLiteDatabase): List<AuditRow> =
        w.query("SELECT atMillis, entity, entityId, action, detail FROM audit_log ORDER BY atMillis, id").use { c ->
            val at = c.getColumnIndexOrThrow("atMillis"); val en = c.getColumnIndexOrThrow("entity"); val id = c.getColumnIndexOrThrow("entityId")
            val ac = c.getColumnIndexOrThrow("action"); val de = c.getColumnIndexOrThrow("detail")
            buildList { while (c.moveToNext()) add(AuditRow(c.getLong(at), c.getString(en), c.getLong(id), c.getString(ac), c.getString(de))) }
        }

    private fun currentColumns(w: SupportSQLiteDatabase, table: String): Set<String> =
        w.query("PRAGMA table_info(`$table`)").use { c -> buildSet { val n = c.getColumnIndexOrThrow("name"); while (c.moveToNext()) add(c.getString(n)) } }

    private fun putValue(cv: ContentValues, col: String, v: JsonElement) {
        when {
            v is JsonNull -> cv.putNull(col)
            v is JsonObject -> cv.put(col, Base64.getDecoder().decode(v["b64"]!!.jsonPrimitive.content))
            v is JsonPrimitive && v.isString -> cv.put(col, v.content)
            v is JsonPrimitive -> v.longOrNull?.let { cv.put(col, it) } ?: v.doubleOrNull?.let { cv.put(col, it) } ?: v.booleanOrNull?.let { cv.put(col, if (it) 1L else 0L) }
        }
    }

    /** Writes the backup's settings; tests replace it to check a failure after the records are committed. */
    @androidx.annotation.VisibleForTesting
    internal var settingsWriter: suspend (JsonObject) -> Unit = ::restoreSettings

    private suspend fun restoreSettings(s: JsonObject) {
        fun str(k: String) = s[k]?.jsonPrimitive?.contentOrNull
        str("theme")?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } }?.let { settings.setTheme(it) }
        str("costMethod")?.let { v -> CostMethod.entries.firstOrNull { it.name == v } }?.let { settings.setCostMethod(it) }
        // Absent means off in the backup, so it is cleared here: restore makes the settings match the backup.
        settings.setMonthlyLossCap(str("monthlyLossCapPaise")?.toLongOrNull())
        settings.setRecoveryTarget(str("recoveryTargetEpochDay")?.toLongOrNull())
        str("signalCostPaise")?.toLongOrNull()?.let { settings.setSignalCost(it) }
        str("slippageTicks")?.toIntOrNull()?.let { settings.setSlippageTicks(it) }
        // Older backups have neither: the capital is cleared and risk goes back to 1%, as for any absent setting.
        settings.setSizing(str("tradingCapitalPaise")?.toLongOrNull(), str("riskPerTradeBps")?.toIntOrNull() ?: DEFAULT_RISK_BPS)
        // Backups made before 1.13.1 don't have it: the switch stays as it is.
        // Nor these before 1.21.0: an old backup must not switch the closing-price alert off without a word.
        (s["closingLevels"] as? JsonObject)?.let { l ->
            fun long(k: String) = l[k]?.jsonPrimitive?.longOrNull
            settings.setClosingLevels(long("setOnEpochDay")?.let { on ->
                ClosingLevels(long("exitBelowPaise")?.let(::Paise), long("stepUpAbovePaise")?.let(::Paise),
                    long("exitAfterStepUpPaise")?.let(::Paise), LocalDate.ofEpochDay(on),
                    long("steppedUpOnEpochDay")?.let(LocalDate::ofEpochDay))
            })
        }
        str("myRules")?.let { settings.setMyRules(it) }
        str("showExtras")?.toBooleanStrictOrNull()?.let { settings.setShowExtras(it) }
    }
}

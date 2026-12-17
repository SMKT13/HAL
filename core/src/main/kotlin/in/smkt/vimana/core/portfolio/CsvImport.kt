package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.Transaction
import java.security.MessageDigest

/**
 * Imports transactions from CSV. Required header (any order, case-insensitive):
 * date,type,side,quantity,price — optional: underlying,expiry,strike,charges,lot_size,notes,ref.
 *
 * Every valid row gets a stable reference ([Row.ref]): the `ref` column if present (e.g. a broker
 * trade id), otherwise a hash of the row's content. The database rejects a reference it has
 * already stored, so importing the same file twice adds nothing.
 */
object CsvImport {
    data class Row(val line: Int, val transaction: Transaction, val ref: String)
    data class Error(val line: Int, val messages: List<String>)
    data class Result(val rows: List<Row>, val errors: List<Error>)

    const val TEMPLATE = "date,type,underlying,expiry,strike,side,quantity,price,charges,lot_size,notes,ref\n" +
        "2026-12-01,FUT,HAL,2026-12-29,,BUY,300,4927.35,0,150,Example futures entry,\n"

    fun parse(text: String): Result {
        val records = records(text).filter { (_, cells) -> cells.any { it.isNotBlank() } }
        if (records.isEmpty()) return Result(emptyList(), listOf(Error(0, listOf("File is empty"))))
        val (headerLine, headerCells) = records.first()
        val header = headerCells.map { it.trim().lowercase().replace(' ', '_') }
        val missing = listOf("date", "type", "side", "quantity", "price").filter { it !in header }
        if (missing.isNotEmpty()) return Result(emptyList(), listOf(Error(headerLine, listOf("Missing column(s): ${missing.joinToString()}"))))
        fun col(cells: List<String>, name: String) = header.indexOf(name).let { if (it < 0 || it >= cells.size) "" else cells[it].trim() }

        val rows = mutableListOf<Row>()
        val errors = mutableListOf<Error>()
        for ((line, cells) in records.drop(1)) {
            val draft = TransactionDraft(
                date = col(cells, "date"), type = col(cells, "type"),
                underlying = col(cells, "underlying").ifBlank { "HAL" },
                expiry = col(cells, "expiry"), strike = col(cells, "strike"), side = col(cells, "side"),
                quantity = col(cells, "quantity"), price = col(cells, "price"), charges = col(cells, "charges"),
                lotSize = col(cells, "lot_size"), notes = col(cells, "notes"),
            )
            when (val r = draft.validate()) {
                is TransactionDraft.Result.Ok -> {
                    val ref = col(cells, "ref").ifBlank { "row:" + hash(r.transaction) }
                    rows += Row(line, r.transaction, ref)
                }
                is TransactionDraft.Result.Invalid -> errors += Error(line, r.errors)
            }
        }
        // Identical rows inside one file are genuine separate fills; make their hashes distinct.
        val seen = HashMap<String, Int>()
        val unique = rows.map { r ->
            val n = seen.merge(r.ref, 1, Int::plus)!!
            if (n == 1 || !r.ref.startsWith("row:")) r else r.copy(ref = "${r.ref}#$n")
        }
        return Result(unique, errors)
    }

    private fun hash(t: Transaction): String {
        val s = listOf(t.date, t.instrument.key, t.side, t.quantity, t.price.value, t.charges.value, t.notes).joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }

    /**
     * Splits a whole file into records, each with the line number it starts on. A double-quoted cell may hold
     * commas, "" escapes and line breaks (spreadsheets write notes that way); CRLF and CR line ends are accepted.
     */
    fun records(text: String): List<Pair<Int, List<String>>> {
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = mutableListOf<Pair<Int, List<String>>>()
        var i = 0
        while (i < lines.size) {
            val start = i + 1
            var record = lines[i]
            // An odd number of quotes means a quoted cell continues on the next line.
            while (record.count { it == '"' } % 2 == 1 && i + 1 < lines.size) { i++; record += "\n" + lines[i] }
            out += start to split(record)
            i++
        }
        return out
    }

    /** Splits one CSV line, honouring double-quoted fields with embedded commas and "" escapes. */
    fun split(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                quoted && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { out += sb.toString(); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}

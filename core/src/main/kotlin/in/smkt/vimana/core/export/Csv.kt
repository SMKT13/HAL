package `in`.smkt.vimana.core.export

/**
 * Spreadsheet-safe CSV. The file starts with a UTF-8 byte-order mark (so Excel reads ₹ correctly) and uses
 * CRLF line endings. A cell that starts with = + - @ tab or carriage return is prefixed with an apostrophe so a
 * spreadsheet shows it as text instead of running it as a formula. Plain numbers such as "-1500.25" are left as
 * numbers. Cells containing a comma, quote or line break are quoted, with quotes doubled.
 */
object Csv {
    const val BOM = "\uFEFF"
    private const val EOL = "\r\n"
    private val NUMBER = Regex("""^-?\d+(\.\d+)?$""")
    private val RISKY = setOf('=', '+', '-', '@', '\t', '\r')
    private val QUOTE_IF = setOf(',', '"', '\n', '\r')

    fun cell(raw: String?): String {
        val s = raw.orEmpty()
        val safe = if (s.isNotEmpty() && s[0] in RISKY && !NUMBER.matches(s)) "'$s" else s
        return if (safe.any { it in QUOTE_IF }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun document(headers: List<String>, rows: List<List<String?>>): String = buildString {
        append(BOM)
        append(headers.joinToString(",") { cell(it) }).append(EOL)
        rows.forEach { r -> append(r.joinToString(",") { cell(it) }).append(EOL) }
    }
}

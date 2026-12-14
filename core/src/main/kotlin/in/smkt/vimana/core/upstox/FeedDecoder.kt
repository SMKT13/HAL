package `in`.smkt.vimana.core.upstox

import java.io.ByteArrayOutputStream

/**
 * Decoder for Upstox Market Data Feed V3 (MarketDataFeed.proto), limited to the fields Vimana
 * uses: last price, last trade time, previous close and open interest. Unknown fields are
 * skipped, so additions to the schema do not break it. Hand-written to avoid a protobuf
 * code-generation step.
 */
object FeedDecoder {
    enum class Type { INITIAL, LIVE, MARKET_INFO, UNKNOWN }
    data class Tick(val ltp: Double?, val lastTradeMillis: Long?, val previousClose: Double?, val oi: Double?)
    /** [segmentStatus] maps a segment such as NSE_EQ to its MarketStatus name (e.g. NORMAL_OPEN). */
    data class Response(val type: Type, val currentTs: Long?, val ticks: Map<String, Tick>, val segmentStatus: Map<String, String> = emptyMap())

    private val STATUS = listOf("PRE_OPEN_START", "PRE_OPEN_END", "NORMAL_OPEN", "NORMAL_CLOSE", "CLOSING_START", "CLOSING_END")

    class Reader(private val b: ByteArray, private var pos: Int = 0, private val end: Int = b.size) {
        fun atEnd() = pos >= end
        fun varint(): Long {
            var shift = 0; var r = 0L
            while (true) {
                if (pos >= end) throw IllegalArgumentException("truncated varint")
                val x = b[pos++].toInt()
                r = r or ((x and 0x7f).toLong() shl shift)
                if (x and 0x80 == 0) return r
                shift += 7
                if (shift > 63) throw IllegalArgumentException("varint too long")
            }
        }
        fun fixed64(): Long { require(pos + 8 <= end) { "truncated" }; var r = 0L; for (i in 0 until 8) r = r or ((b[pos + i].toLong() and 0xff) shl (8 * i)); pos += 8; return r }
        fun double() = java.lang.Double.longBitsToDouble(fixed64())
        fun bytes(): Reader { val n = varint().toInt(); require(n >= 0 && n <= end - pos) { "bad length" }; val r = Reader(b, pos, pos + n); pos += n; return r }
        fun string(): String { val n = varint().toInt(); require(n >= 0 && n <= end - pos); val s = String(b, pos, n, Charsets.UTF_8); pos += n; return s }
        fun skip(wire: Int) {
            val n = when (wire) {
                0 -> { varint(); 0L }
                1 -> 8L
                2 -> varint() // a negative or oversized length must never move pos backwards (audit H3)
                5 -> 4L
                else -> throw IllegalArgumentException("wire type $wire")
            }
            require(n >= 0 && n <= end - pos) { "truncated" }
            pos += n.toInt()
        }
        /** Iterates fields: (fieldNumber, wireType). */
        inline fun fields(f: (Int, Int) -> Unit) { while (!atEnd()) { val tag = varint().toInt(); f(tag ushr 3, tag and 7) } }
    }

    fun decode(bytes: ByteArray): Response {
        var type = Type.UNKNOWN; var ts: Long? = null
        val ticks = mutableMapOf<String, Tick>()
        val status = mutableMapOf<String, String>()
        val r = Reader(bytes)
        r.fields { n, w ->
            when {
                n == 1 && w == 0 -> type = when (r.varint().toInt()) { 0 -> Type.INITIAL; 1 -> Type.LIVE; 2 -> Type.MARKET_INFO; else -> Type.UNKNOWN }
                n == 2 && w == 2 -> { // map<string, Feed> entry
                    val e = r.bytes(); var key: String? = null; var tick: Tick? = null
                    e.fields { en, ew -> when { en == 1 && ew == 2 -> key = e.string(); en == 2 && ew == 2 -> tick = feed(e.bytes()); else -> e.skip(ew) } }
                    if (key != null && tick != null) ticks[key!!] = tick!!
                }
                n == 3 && w == 0 -> ts = r.varint()
                n == 4 && w == 2 -> { // MarketInfo
                    val mi = r.bytes()
                    mi.fields { mn, mw ->
                        if (mn == 1 && mw == 2) {
                            val e = mi.bytes(); var seg: String? = null; var st = 0
                            e.fields { en, ew -> when { en == 1 && ew == 2 -> seg = e.string(); en == 2 && ew == 0 -> st = e.varint().toInt(); else -> e.skip(ew) } }
                            seg?.let { status[it] = STATUS.getOrElse(st) { "UNKNOWN" } }
                        } else mi.skip(mw)
                    }
                }
                else -> r.skip(w)
            }
        }
        return Response(type, ts, ticks, status)
    }

    private fun feed(r: Reader): Tick? {
        var t: Tick? = null
        r.fields { n, w ->
            when {
                n == 1 && w == 2 -> t = ltpc(r.bytes(), null)
                n == 2 && w == 2 -> t = fullFeed(r.bytes())
                n == 3 && w == 2 -> t = withLtpcAndOi(r.bytes(), oiField = 5)
                else -> r.skip(w)
            }
        }
        return t
    }

    private fun fullFeed(r: Reader): Tick? {
        var t: Tick? = null
        r.fields { n, w ->
            when {
                n == 1 && w == 2 -> t = withLtpcAndOi(r.bytes(), oiField = 7) // MarketFullFeed
                n == 2 && w == 2 -> t = withLtpcAndOi(r.bytes(), oiField = -1) // IndexFullFeed
                else -> r.skip(w)
            }
        }
        return t
    }

    private fun withLtpcAndOi(r: Reader, oiField: Int): Tick? {
        var base: Tick? = null; var oi: Double? = null
        r.fields { n, w ->
            when {
                n == 1 && w == 2 -> base = ltpc(r.bytes(), null)
                n == oiField && w == 1 -> oi = r.double()
                else -> r.skip(w)
            }
        }
        return base?.copy(oi = oi)
    }

    private fun ltpc(r: Reader, oi: Double?): Tick {
        var ltp: Double? = null; var ltt: Long? = null; var cp: Double? = null
        r.fields { n, w ->
            when {
                n == 1 && w == 1 -> ltp = r.double()
                n == 2 && w == 0 -> ltt = r.varint()
                n == 4 && w == 1 -> cp = r.double()
                else -> r.skip(w)
            }
        }
        return Tick(ltp?.takeIf { it > 0 }, ltt?.takeIf { it > 0 }, cp?.takeIf { it > 0 }, oi)
    }

    /** Subscription request; Upstox requires it to be sent as a binary WebSocket frame. */
    fun subscribe(guid: String, keys: List<String>, mode: String = "ltpc"): ByteArray {
        val esc = { s: String -> s.replace("\\", "\\\\").replace("\"", "\\\"") }
        return """{"guid":"${esc(guid)}","method":"sub","data":{"mode":"$mode","instrumentKeys":[${keys.joinToString(",") { "\"${esc(it)}\"" }}]}}""".toByteArray()
    }
}

/** Minimal protobuf writer, used by tests to build feed messages. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()
    private fun varint(v: Long) { var x = v; while (true) { if (x and 0x7fL.inv() == 0L) { out.write(x.toInt()); return }; out.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 } }
    fun int(field: Int, v: Long) = apply { varint((field shl 3).toLong()); varint(v) }
    fun double(field: Int, v: Double) = apply {
        varint(((field shl 3) or 1).toLong()); val bits = java.lang.Double.doubleToRawLongBits(v); for (i in 0 until 8) out.write(((bits ushr (8 * i)) and 0xff).toInt())
    }
    fun bytes(field: Int, b: ByteArray) = apply { varint(((field shl 3) or 2).toLong()); varint(b.size.toLong()); out.write(b) }
    fun string(field: Int, s: String) = bytes(field, s.toByteArray())
    fun build(): ByteArray = out.toByteArray()
}

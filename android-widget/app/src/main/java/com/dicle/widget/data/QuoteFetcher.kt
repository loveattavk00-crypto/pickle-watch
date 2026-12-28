package com.dicle.widget.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * 공개 시세 소스만 사용한다 (개인정보·계좌 정보 없음):
 *  - CNBC quote 웹서비스: .VIX, .KSVKOSPI, 한국/미국 지수·미국주식·금·환율·10년물
 *  - Upbit (실패 시 Bithumb 보조): KRW-BTC, KRW-AVAX
 *  - Deribit 공개 API: BTC DVOL
 *  - TradingView 공개 스캐너: 한국주식 8종목 (KRX:코드)
 */
object QuoteFetcher {

    private const val UA = "Mozilla/5.0 (Linux; Android 14) DicleWidget/1.0"
    private const val CNBC_SYMBOLS = ".VIX|.KSVKOSPI|.KS11|.SOX|NVDA|SOXS|IONQ|EXC|HYG|ANT|@GC.1|US10Y|KRW="
    private const val TV_FIELDS = "close,change,change_abs,high,low,open,currency,price_52_week_high,price_52_week_low"

    private val CNBC_MAP = mapOf(
        ".VIX" to "VIX", ".KSVKOSPI" to "VKOSPI", ".KS11" to "KOSPI", ".SOX" to "SOX",
        "NVDA" to "NVDA", "SOXS" to "SOXS", "IONQ" to "IONQ", "EXC" to "EXC", "HYG" to "HYG",
        "ANT" to "ANT", "@GC.1" to "GOLD", "US10Y" to "TNX", "KRW=" to "USDKRW"
    )
    private val UPBIT_MAP = mapOf("KRW-BTC" to "UPBIT_BTC", "KRW-AVAX" to "UPBIT_AVAX")
    private val BITHUMB_MAP = mapOf("BTC_KRW" to "UPBIT_BTC", "AVAX_KRW" to "UPBIT_AVAX")

    fun get(url: String, timeoutMs: Int = 10000): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
            conn.setRequestProperty("Cache-Control", "no-cache")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun parseNum(v: Any?): Double? {
        if (v == null || v == JSONObject.NULL) return null
        if (v is Number) {
            val d = v.toDouble()
            return if (d.isFinite()) d else null
        }
        val s = v.toString().replace(",", "").replace("%", "").replace("+", "").trim()
        if (s.isEmpty() || s.equals("UNCH", ignoreCase = true) ||
            s.equals("N/A", ignoreCase = true) || s.equals("NA", ignoreCase = true)
        ) return null
        val d = s.toDoubleOrNull() ?: return null
        return if (d.isFinite()) d else null
    }

    /* ====================== CNBC ====================== */
    fun fetchCnbc(): Map<String, Quote> {
        val url = "https://quote.cnbc.com/quote-html-webservice/restQuote/symbolType/symbol?symbols=" +
            URLEncoder.encode(CNBC_SYMBOLS, "UTF-8") +
            "&requestMethod=itv&noform=1&partnerId=2&fund=1&exthrs=1&output=json&events=1"
        val body = get(url, 10000)
        val root = JSONObject(body)
        val res = root.optJSONObject("FormattedQuoteResult") ?: throw IOException("cnbc format")
        val fq = res.opt("FormattedQuote") ?: throw IOException("cnbc empty")
        val list: List<JSONObject> = when (fq) {
            is JSONArray -> (0 until fq.length()).mapNotNull { fq.optJSONObject(it) }
            is JSONObject -> listOf(fq)
            else -> emptyList()
        }
        val out = HashMap<String, Quote>()
        val now = System.currentTimeMillis() / 1000L
        for (o in list) {
            val key = CNBC_MAP[o.optString("symbol", "")] ?: continue
            val price = parseNum(o.opt("last")) ?: continue
            var prev = parseNum(o.opt("previous_day_closing"))
            var pct = parseNum(o.opt("change_pct"))
            if (pct == null && prev != null && prev > 0.0) pct = (price - prev) / prev * 100.0
            if (prev != null && pct != null && abs(pct) > 0.001 && abs(prev - price) < 1e-9) {
                prev = price / (1.0 + pct / 100.0)
            }
            val high = parseNum(o.opt("high"))?.takeIf { it > 0.0 }
            val low = parseNum(o.opt("low"))?.takeIf { it > 0.0 }
            out[key] = Quote(
                price = price, prev = prev, pct = pct, high = high, low = low,
                src = "CNBC", time = now, delayed = false
            )
        }
        if (out.isEmpty()) throw IOException("cnbc empty")
        return out
    }

    /* ====================== Upbit / Bithumb ====================== */
    fun fetchUpbit(): Map<String, Quote> {
        val body = get("https://api.upbit.com/v1/ticker?markets=KRW-BTC,KRW-AVAX", 8000)
        val arr = JSONArray(body)
        val out = HashMap<String, Quote>()
        val now = System.currentTimeMillis() / 1000L
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = UPBIT_MAP[o.optString("market", "")] ?: continue
            val price = parseNum(o.opt("trade_price")) ?: continue
            val prev = parseNum(o.opt("prev_closing_price"))
            val pct = parseNum(o.opt("signed_change_rate"))?.let { it * 100.0 }
            val high = parseNum(o.opt("high_price"))?.takeIf { it > 0.0 }
            val low = parseNum(o.opt("low_price"))?.takeIf { it > 0.0 }
            val tsRaw = parseNum(o.opt("trade_timestamp"))?.toLong() ?: (now * 1000L)
            val ts = if (tsRaw > 1_000_000_000_000L) tsRaw / 1000L else tsRaw
            out[key] = Quote(price, prev, pct, high, low, "Upbit", ts, false)
        }
        if (out.isEmpty()) throw IOException("upbit empty")
        return out
    }

    /** 업비트가 429 등으로 막힐 때 같은 원화 시세를 주는 보조 소스 */
    fun fetchBithumb(): Map<String, Quote> {
        val out = HashMap<String, Quote>()
        val now = System.currentTimeMillis() / 1000L
        for ((mkt, key) in BITHUMB_MAP) {
            try {
                val body = get("https://api.bithumb.com/public/ticker/$mkt", 8000)
                val root = JSONObject(body)
                if (root.optString("status", "") != "0000") continue
                val d = root.optJSONObject("data") ?: continue
                val price = parseNum(d.opt("closing_price")) ?: continue
                if (price <= 0.0) continue
                val prev = parseNum(d.opt("prev_closing_price"))
                val high = parseNum(d.opt("max_price"))?.takeIf { it > 0.0 }
                val low = parseNum(d.opt("min_price"))?.takeIf { it > 0.0 }
                val pct = if (prev != null && prev > 0.0) (price / prev - 1.0) * 100.0 else null
                val dateMs = parseNum(d.opt("date"))?.toLong() ?: (now * 1000L)
                out[key] = Quote(price, prev, pct, high, low, "Bithumb", dateMs / 1000L, false)
            } catch (_: Exception) {
            }
        }
        if (out.isEmpty()) throw IOException("bithumb empty")
        return out
    }

    /* ====================== Deribit BTC DVOL ====================== */
    fun fetchDvol(): Quote? {
        val nowMs = System.currentTimeMillis() / 1000L * 1000L
        val startMs = nowMs - 48L * 3600L * 1000L
        val url = "https://www.deribit.com/api/v2/public/get_volatility_index_data?currency=BTC" +
            "&start_timestamp=$startMs&end_timestamp=$nowMs&resolution=3600"
        val body = get(url, 9000)
        val root = JSONObject(body)
        val rows = root.optJSONObject("result")?.optJSONArray("data") ?: return null
        if (rows.length() == 0) return null
        val last = rows.optJSONArray(rows.length() - 1) ?: return null
        val price = last.optDouble(4, Double.NaN)
        if (!price.isFinite() || price <= 0.0) return null

        var prev: Double? = null
        val cut = nowMs - 24L * 3600L * 1000L
        for (i in 0 until rows.length()) {
            val row = rows.optJSONArray(i) ?: continue
            if (row.optLong(0) >= cut) {
                val p = row.optDouble(4, Double.NaN)
                if (p.isFinite() && p > 0.0) prev = p
                break
            }
        }
        var hi = Double.NEGATIVE_INFINITY
        var lo = Double.POSITIVE_INFINITY
        for (i in 0 until rows.length()) {
            val r = rows.optJSONArray(i) ?: continue
            val h = r.optDouble(2, Double.NaN)
            val l = r.optDouble(3, Double.NaN)
            if (h.isFinite()) hi = kotlin.math.max(hi, h)
            if (l.isFinite()) lo = kotlin.math.min(lo, l)
        }
        val pct = if (prev != null && prev > 0.0) (price / prev - 1.0) * 100.0 else null
        val ts = last.optLong(0, nowMs) / 1000L
        return Quote(
            price = price, prev = prev, pct = pct,
            high = if (hi.isFinite()) hi else null,
            low = if (lo.isFinite()) lo else null,
            src = "Deribit", time = ts, delayed = false
        )
    }

    /* ====================== TradingView 공개 스캐너 ====================== */
    fun tvSymbol(item: WatchItem): String? {
        if (item.source != "yahoo") return null
        val m = Regex("^(\\d{6})\\.(KS|KQ)$").matchEntire(item.symbol) ?: return null
        return "KRX:" + m.groupValues[1]
    }

    fun fetchTradingView(item: WatchItem, tvSym: String): Quote? {
        val url = "https://scanner.tradingview.com/symbol?symbol=" +
            URLEncoder.encode(tvSym, "UTF-8") + "&fields=" + TV_FIELDS
        val body = get(url, 9000)
        val o = JSONObject(body)
        val close = parseNum(o.opt("close"))?.takeIf { it > 0.0 } ?: return null
        val change = parseNum(o.opt("change"))
        val prev = if (change != null && change != -100.0) close / (1.0 + change / 100.0) else null
        val high = parseNum(o.opt("high"))?.takeIf { it > 0.0 }
        val low = parseNum(o.opt("low"))?.takeIf { it > 0.0 }
        return Quote(close, prev, change, high, low, "TradingView", System.currentTimeMillis() / 1000L, true)
    }
}

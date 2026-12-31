package com.dicle.widget.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

/**
 * 공개 시세 소스만 사용한다 (개인정보·계좌 정보 없음):
 *  - CNBC quote 웹서비스: .VIX, .KSVKOSPI, 한국/미국 지수·미국주식·금·환율·10년물
 *    (ExtendedMktQuote 로 프리/애프터마켓 실시간 가격·등락률 + PRE/AFT 배지)
 *  - Upbit (실패 시 Bithumb 보조): watchlist.json 의 source == "upbit" 종목을 동적으로 호출 (KRW-BTC, KRW-AVAX, KRW-XRP …)
 *  - Deribit 공개 API: BTC DVOL
 *  - TradingView 공개 스캐너: 한국주식 (KRX:코드)
 *  - Yahoo ^KS11 일봉: VKOSPI 보정용 HV20
 */
object QuoteFetcher {

    private const val UA = "Mozilla/5.0 (Linux; Android 14) DicleWidget/1.4"
    private const val CNBC_SYMBOLS = ".VIX|.KSVKOSPI|.KS11|.SOX|.IXIC|.SPX|NVDA|SOXS|IONQ|EXC|HYG|ANT|@GC.1|US10Y|KRW="
    private const val TV_FIELDS = "close,change,change_abs,high,low,open,currency,price_52_week_high,price_52_week_low"
    private const val KS11_CHART_URL = "https://query1.finance.yahoo.com/v8/finance/chart/%5EKS11?range=2mo&interval=1d"

    private val CNBC_MAP = mapOf(
        ".VIX" to "VIX", ".KSVKOSPI" to "VKOSPI", ".KS11" to "KOSPI", ".SOX" to "SOX",
        "NVDA" to "NVDA", "SOXS" to "SOXS", "IONQ" to "IONQ", "EXC" to "EXC", "HYG" to "HYG",
        "ANT" to "ANT", "@GC.1" to "GOLD", "US10Y" to "TNX", "KRW=" to "USDKRW",
        ".IXIC" to "NASDAQ", ".SPX" to "SP500"
    )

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
        val out = parseCnbc(body, System.currentTimeMillis() / 1000L)
        if (out.isEmpty()) throw IOException("cnbc empty")
        return out
    }

    /**
     * CNBC 응답 파싱. 정규장 외 세션(curmktstatus PRE_* / AFT·POST_*, 또는 last_timedate AM/PM 폴백)이고
     * ExtendedMktQuote.last 가 유효하면 프리/애프터 실시간 가격·등락률을 우선 표시하고 ext 배지를 단다.
     * (index.html loadCnbc 와 동일 규칙)
     */
    fun parseCnbc(body: String, now: Long): Map<String, Quote> {
        val root = JSONObject(body)
        val res = root.optJSONObject("FormattedQuoteResult") ?: throw IOException("cnbc format")
        val fq = res.opt("FormattedQuote") ?: throw IOException("cnbc empty")
        val list: List<JSONObject> = when (fq) {
            is JSONArray -> (0 until fq.length()).mapNotNull { fq.optJSONObject(it) }
            is JSONObject -> listOf(fq)
            else -> emptyList()
        }
        val out = HashMap<String, Quote>()
        for (o in list) {
            val key = CNBC_MAP[o.optString("symbol", "")] ?: continue
            var price = parseNum(o.opt("last")) ?: continue
            var prev = parseNum(o.opt("previous_day_closing"))
            var pct = parseNum(o.opt("change_pct"))
            var extBadge = ""
            var ts = parseCnbcTime(strOf(o, "last_time")) ?: now

            val ext = o.optJSONObject("ExtendedMktQuote")
            if (ext != null) {
                val extLast = parseNum(ext.opt("last"))?.takeIf { it > 0.0 }
                val session = extSession(
                    mktStatus = strOf(o, "curmktstatus").orEmpty(),
                    extType = strOf(ext, "type").orEmpty(),
                    lastTimedate = strOf(ext, "last_timedate").orEmpty()
                )
                if (session.isNotEmpty() && extLast != null) {
                    price = extLast
                    extBadge = session
                    prev = parseNum(o.opt("last"))   // 정규장 마감가 = 등락률 기준
                    pct = parseNum(ext.opt("change_pct"))
                    if (pct == null && prev != null && prev > 0.0) pct = (price - prev) / prev * 100.0
                    ts = parseCnbcTime(strOf(ext, "last_time"))
                        ?: parseCnbcTime(strOf(o, "last_time"))
                        ?: now
                }
            }
            if (pct == null && prev != null && prev > 0.0) pct = (price - prev) / prev * 100.0
            if (prev != null && pct != null && abs(pct) > 0.001 && abs(prev - price) < 1e-9) {
                prev = price / (1.0 + pct / 100.0)
            }
            val high = parseNum(o.opt("high"))?.takeIf { it > 0.0 }
            val low = parseNum(o.opt("low"))?.takeIf { it > 0.0 }
            out[key] = Quote(
                price = price, prev = prev, pct = pct, high = high, low = low,
                src = "CNBC", time = ts, delayed = false, ext = extBadge
            )
        }
        return out
    }

    /**
     * 정규장 외 세션 판별: PRE_* / AFT·POST_* → "PRE" / "AFT".
     * 상태 문자열이 REG 도 아니고 비어 계열이면 last_timedate 의 AM/PM 으로 폴백한다.
     */
    fun extSession(mktStatus: String, extType: String, lastTimedate: String): String {
        val statusStr = (if (mktStatus.isNotBlank()) mktStatus else extType).uppercase(Locale.US)
        if (statusStr.contains("PRE")) return "PRE"
        if (statusStr.contains("AFT") || statusStr.contains("POST")) return "AFT"
        if (!statusStr.contains("REG")) {
            val t = lastTimedate.uppercase(Locale.US)
            if (Regex("\\bAM\\b").containsMatchIn(t)) return "PRE"
            if (Regex("\\bPM\\b").containsMatchIn(t)) return "AFT"
        }
        return ""
    }

    /** CNBC last_time/last_timedate 문자열 → epoch 초 (날짜만 있으면 웹과 같이 UTC 14:00) */
    fun parseCnbcTime(lt: String?): Long? {
        val s = lt?.trim().orEmpty()
        if (s.isEmpty()) return null
        return try {
            if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) {
                LocalDate.parse(s).atTime(14, 0).toEpochSecond(ZoneOffset.UTC)
            } else {
                val norm = s.replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2")
                OffsetDateTime.parse(norm).toEpochSecond()
            }
        } catch (_: Exception) {
            null
        }
    }

    /* ====================== Upbit / Bithumb (watchlist 동적) ====================== */

    /** watchlist 에서 source == "upbit" 인 종목들의 Upbit 마켓 심볼 목록 (예: KRW-BTC, KRW-AVAX, KRW-XRP) */
    fun upbitMarkets(items: List<WatchItem>): List<String> =
        items.asSequence()
            .filter { it.source.equals("upbit", ignoreCase = true) && it.symbol.isNotBlank() }
            .map { it.symbol.trim().uppercase(Locale.US) }
            .distinct()
            .toList()

    /** Upbit 마켓 심볼 → Bithumb 티커 경로 (KRW-XRP → XRP_KRW) */
    fun bithumbMarket(symbol: String): String? {
        val p = symbol.trim().uppercase(Locale.US).split("-")
        if (p.size != 2 || p[0].isBlank() || p[1].isBlank()) return null
        return p[1] + "_" + p[0]
    }

    fun fetchUpbit(items: List<WatchItem>): Map<String, Quote> {
        val markets = upbitMarkets(items)
        if (markets.isEmpty()) return emptyMap()
        val keyByMarket = HashMap<String, String>()
        for (it in items) {
            if (it.source.equals("upbit", ignoreCase = true) && it.symbol.isNotBlank()) {
                keyByMarket.putIfAbsent(it.symbol.trim().uppercase(Locale.US), it.key)
            }
        }
        val body = get("https://api.upbit.com/v1/ticker?markets=" + markets.joinToString(","), 8000)
        val arr = JSONArray(body)
        val out = HashMap<String, Quote>()
        val now = System.currentTimeMillis() / 1000L
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val market = o.optString("market", "").uppercase(Locale.US)
            val key = keyByMarket[market] ?: continue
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

    /** 업비트가 429 등으로 막힐 때 같은 원화 시세를 주는 보조 소스 (동일 종목 목록을 동적으로 변환) */
    fun fetchBithumb(items: List<WatchItem>): Map<String, Quote> {
        val out = HashMap<String, Quote>()
        val now = System.currentTimeMillis() / 1000L
        for (item in items) {
            if (!item.source.equals("upbit", ignoreCase = true) || item.symbol.isBlank()) continue
            val mkt = bithumbMarket(item.symbol) ?: continue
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
                out[item.key] = Quote(price, prev, pct, high, low, "Bithumb", dateMs / 1000L, false)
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

    /* ====================== KOSPI HV20 (Yahoo ^KS11 일봉) ====================== */

    /** VKOSPI 보정용 HV20 — Yahoo ^KS11 일봉 → computeHv20. 실패 시 null (호출부에서 fallback 사용) */
    fun fetchHv20(): Double? {
        val body = get(KS11_CHART_URL, 9000)
        return parseHv20FromYahoo(body)
    }

    fun parseHv20FromYahoo(body: String): Double? {
        val trimmed = body.trimStart()
        val json = if (trimmed.startsWith("{")) trimmed else {
            val i = body.indexOf("{\"chart\"")
            if (i < 0) return null
            body.substring(i)
        }
        val root = JSONObject(json)
        val result = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val closes = result.optJSONObject("indicators")?.optJSONArray("quote")
            ?.optJSONObject(0)?.optJSONArray("close") ?: return null
        val list = ArrayList<Double>(closes.length())
        for (i in 0 until closes.length()) {
            val v = parseNum(closes.opt(i)) ?: continue
            if (v > 0.0) list.add(v)
        }
        return GaugeMath.computeHv20(list)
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

    /* ====================== v1.4 스파크라인 (Yahoo 일중 5분봉) ====================== */

    data class SparkSpec(val key: String, val symbol: String)

    /** 오른쪽 시장 패널에 선 차트를 그릴 지수·종목 6개 (삼성전자·앤트로픽만 개별 종목) */
    val SPARKS: List<SparkSpec> = listOf(
        SparkSpec("KOSPI", "^KS11"),
        SparkSpec("NASDAQ", "^IXIC"),
        SparkSpec("SP500", "^GSPC"),
        SparkSpec("VIX", "^VIX"),
        SparkSpec("SAMSUNG", "005930.KS"),
        SparkSpec("ANT", "ANT")
    )

    /** 스파크라인 포인트 상한 (JSON 저장·전송 크기 절약) */
    const val SPARK_MAX_POINTS = 64

    fun fetchSpark(symbol: String): SparkSeries? {
        val enc = URLEncoder.encode(symbol, "UTF-8")
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$enc?range=1d&interval=5m"
        val body = get(url, 9000)
        return parseSparkFromYahoo(body, System.currentTimeMillis())
    }

    /** Yahoo chart(1d/5m) 응답 → 일중 종가 목록 + 전일종가(기준선). 2점 미만이면 null */
    fun parseSparkFromYahoo(body: String, nowMs: Long): SparkSeries? {
        val trimmed = body.trimStart()
        val json = if (trimmed.startsWith("{")) trimmed else {
            val i = body.indexOf("{\"chart\"")
            if (i < 0) return null
            body.substring(i)
        }
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val result = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val meta = result.optJSONObject("meta")
        val prev = parseNum(meta?.opt("chartPreviousClose")) ?: parseNum(meta?.opt("previousClose"))
        val closes = result.optJSONObject("indicators")?.optJSONArray("quote")
            ?.optJSONObject(0)?.optJSONArray("close") ?: return null
        val list = ArrayList<Double>(closes.length())
        for (i in 0 until closes.length()) {
            val v = parseNum(closes.opt(i)) ?: continue
            if (v > 0.0) list.add(v)
        }
        if (list.size < 2) return null
        return SparkSeries(downsample(list, SPARK_MAX_POINTS), prev ?: Double.NaN, nowMs)
    }

    /** 선 차트용으로 균등 샘플링 (첫·마지막 점 유지) */
    fun downsample(points: List<Double>, maxPoints: Int): List<Double> {
        if (points.size <= maxPoints || maxPoints < 2) return ArrayList(points)
        val out = ArrayList<Double>(maxPoints)
        for (i in 0 until maxPoints) {
            val idx = Math.round(i * (points.size - 1).toDouble() / (maxPoints - 1).toDouble()).toInt()
                .coerceIn(0, points.size - 1)
            out.add(points[idx])
        }
        return out
    }

    /* ====================== v1.4 날씨 (Open-Meteo · 천안 고정 좌표) ====================== */

    /** 천안 성정동 좌표 (기기 위치 권한 없이 고정값 사용 — 주소·위치 정보 수집 없음) */
    const val CHEONAN_LAT = 36.815
    const val CHEONAN_LON = 127.114

    fun fetchWeather(): WeatherInfo? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$CHEONAN_LAT&longitude=$CHEONAN_LON" +
            "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min" +
            "&timezone=Asia%2FSeoul&forecast_days=1"
        val body = get(url, 9000)
        var pm10 = -1
        var pm25 = -1
        try {
            val aq = get(
                "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$CHEONAN_LAT&longitude=$CHEONAN_LON" +
                    "&current=pm10,pm2_5&timezone=Asia%2FSeoul",
                7000
            )
            val cur = JSONObject(aq).optJSONObject("current")
            pm10 = parseNum(cur?.opt("pm10"))?.let { Math.round(it).toInt() } ?: -1
            pm25 = parseNum(cur?.opt("pm2_5"))?.let { Math.round(it).toInt() } ?: -1
        } catch (_: Exception) {
        }
        return parseWeather(body, pm10, pm25, System.currentTimeMillis())
    }

    fun parseWeather(body: String, pm10: Int, pm25: Int, nowMs: Long): WeatherInfo? {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            return null
        }
        val cur = root.optJSONObject("current") ?: return null
        val temp = parseNum(cur.opt("temperature_2m")) ?: return null
        val code = parseNum(cur.opt("weather_code"))?.toInt() ?: -1
        val daily = root.optJSONObject("daily")
        val tmax = parseNum(daily?.optJSONArray("temperature_2m_max")?.opt(0)) ?: Double.NaN
        val tmin = parseNum(daily?.optJSONArray("temperature_2m_min")?.opt(0)) ?: Double.NaN
        return WeatherInfo(temp, code, tmax, tmin, pm10, pm25, nowMs)
    }

    /* ====================== v1.4 뉴스 헤드라인 (연합뉴스 RSS) ====================== */

    const val NEWS_URL = "https://www.yna.co.kr/rss/economy.xml"
    const val NEWS_FALLBACK_URL = "https://www.yna.co.kr/rss/news.xml"

    /**
     * 연합뉴스 경제 최신기사 헤드라인 (실패·부족 시 전체 최신기사로 폴백).
     * v1.6: [인사]·부고·동정·기부·채용 같은 잡뉴스를 제외하고 주식·경제·실적·공시·정책·기술 핵심 뉴스만 남긴다.
     * 필터 후 후보가 모자라지 않도록 원문은 limit 의 4배까지 받아 걸러낸 뒤 앞 limit 건을 쓴다.
     */
    fun fetchNews(limit: Int = 8): List<NewsItem> {
        val rawLimit = (limit * 4).coerceIn(limit, 40)
        val raw = ArrayList<NewsItem>()
        try {
            raw.addAll(parseRss(get(NEWS_URL, 9000), rawLimit))
        } catch (_: Exception) {
        }
        if (raw.size < 3) {
            try {
                val extra = parseRss(get(NEWS_FALLBACK_URL, 9000), rawLimit)
                for (n in extra) {
                    if (raw.size >= rawLimit) break
                    if (raw.none { it.title == n.title }) raw.add(n)
                }
            } catch (_: Exception) {
            }
        }
        return NewsFilter.filter(raw, limit)
    }

    /** RSS 2.0 XML → 제목·링크·게시시각 목록 (CDATA·엔티티 해석) */
    fun parseRss(xml: String, limit: Int): List<NewsItem> {
        val out = ArrayList<NewsItem>()
        if (xml.isBlank()) return out
        val itemRe = Regex("<item[^>]*>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
        val titleRe = Regex("<title[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
        val linkRe = Regex("<link[^>]*>(.*?)</link>", RegexOption.DOT_MATCHES_ALL)
        val dateRe = Regex("<pubDate[^>]*>(.*?)</pubDate>", RegexOption.DOT_MATCHES_ALL)
        for (m in itemRe.findAll(xml)) {
            val block = m.groupValues[1]
            val title = titleRe.find(block)?.groupValues?.get(1)?.let { cleanXmlText(it) } ?: continue
            val link = linkRe.find(block)?.groupValues?.get(1)?.let { cleanXmlText(it) } ?: continue
            if (title.isBlank() || !link.startsWith("http")) continue
            val pub = dateRe.find(block)?.groupValues?.get(1)?.let { cleanXmlText(it) }?.let { parseRfc1123(it) } ?: 0L
            out.add(NewsItem(title, link, pub))
            if (out.size >= limit) break
        }
        return out
    }

    fun cleanXmlText(s: String): String {
        var t = s.trim()
        if (t.startsWith("<![CDATA[") && t.endsWith("]]>")) t = t.substring(9, t.length - 3)
        t = t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    fun parseRfc1123(s: String): Long {
        return try {
            val fmt = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US)
            fmt.parse(s.trim())?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}

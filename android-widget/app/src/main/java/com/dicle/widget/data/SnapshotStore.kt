package com.dicle.widget.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 마지막 정상 스냅샷을 SharedPreferences 에 캐싱한다.
 * - watchlist_json  : GitHub watchlist.json 원문 (마지막 정상본)
 * - levels_json     : GitHub levels.json 원문 (마지막 정상본)
 * - quotes_json     : 키별 마지막 정상 시세
 * - saved_at        : 마지막으로 시세를 받은 시각 (epoch ms)
 * - last_attempt / last_ok / last_msg : 최근 갱신 시도 상태
 */
object SnapshotStore {
    private const val PREFS = "dicle_widget_prefs"

    const val KEY_WATCHLIST = "watchlist_json"
    const val KEY_LEVELS = "levels_json"
    const val KEY_QUOTES = "quotes_json"
    const val KEY_SAVED_AT = "saved_at"
    const val KEY_LAST_ATTEMPT = "last_attempt"
    const val KEY_LAST_OK = "last_ok"
    const val KEY_LAST_MSG = "last_msg"
    const val KEY_HV20 = "hv20_value"
    // v1.4 — 스파크라인 시계열 · 날씨 · 뉴스 헤드라인 캐시
    const val KEY_SPARKS = "sparks_json"
    const val KEY_WEATHER = "weather_json"
    const val KEY_NEWS = "news_json"

    fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadSnapshot(ctx: Context): Snapshot {
        val app = ctx.applicationContext
        val p = prefs(app)
        val wlRaw = p.getString(KEY_WATCHLIST, null) ?: readAsset(app, "default_watchlist.json")
        val lvRaw = p.getString(KEY_LEVELS, null) ?: readAsset(app, "default_levels.json")

        var wl = try {
            parseWatchlist(wlRaw)
        } catch (_: Exception) {
            emptyList()
        }
        if (wl.isEmpty()) {
            val fallback = readAsset(app, "default_watchlist.json")
            wl = try {
                parseWatchlist(fallback)
            } catch (_: Exception) {
                emptyList()
            }
        }
        val levels = try {
            parseLevels(lvRaw)
        } catch (_: Exception) {
            Levels()
        }
        val hv20 = p.getString(KEY_HV20, null)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        return Snapshot(
            watchlist = wl,
            levels = levels,
            quotes = loadQuotes(app),
            savedAt = p.getLong(KEY_SAVED_AT, 0L),
            hv20 = hv20,
            sparks = loadSparks(p.getString(KEY_SPARKS, null)),
            weather = parseWeather(p.getString(KEY_WEATHER, null)),
            news = parseNews(p.getString(KEY_NEWS, null))
        )
    }

    /* ====================== v1.4 스파크라인 / 날씨 / 뉴스 ====================== */

    fun loadSparks(raw: String?): Map<String, SparkSeries> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = HashMap<String, SparkSeries>()
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = root.optJSONObject(k) ?: continue
                val arr = o.optJSONArray("closes") ?: continue
                val closes = ArrayList<Double>(arr.length())
                for (i in 0 until arr.length()) {
                    val c = try { arr.getDouble(i) } catch (_: Exception) { Double.NaN }
                    if (c.isFinite() && c > 0.0) closes.add(c)
                }
                if (closes.size < 2) continue
                out[k] = SparkSeries(closes, optAny(o, "prevClose") ?: Double.NaN, o.optLong("savedAt", 0L))
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun encodeSparks(sparks: Map<String, SparkSeries>): String {
        val root = JSONObject()
        for ((k, s) in sparks) {
            if (s.closes.size < 2) continue
            val o = JSONObject()
            val arr = JSONArray()
            for (v in s.closes) arr.put(v)
            o.put("closes", arr)
            if (s.prevClose.isFinite() && s.prevClose > 0.0) o.put("prevClose", s.prevClose)
            o.put("savedAt", s.savedAt)
            root.put(k, o)
        }
        return root.toString()
    }

    fun parseWeather(raw: String?): WeatherInfo? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = JSONObject(raw)
            val temp = o.optDouble("tempC", Double.NaN)
            if (!temp.isFinite()) return null
            WeatherInfo(
                tempC = temp,
                code = o.optInt("code", -1),
                tmax = o.optDouble("tmax", Double.NaN),
                tmin = o.optDouble("tmin", Double.NaN),
                pm10 = o.optInt("pm10", -1),
                pm25 = o.optInt("pm25", -1),
                savedAt = o.optLong("savedAt", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodeWeather(w: WeatherInfo): String {
        val o = JSONObject()
        if (w.tempC.isFinite()) o.put("tempC", w.tempC)
        o.put("code", w.code)
        if (w.tmax.isFinite()) o.put("tmax", w.tmax)
        if (w.tmin.isFinite()) o.put("tmin", w.tmin)
        o.put("pm10", w.pm10)
        o.put("pm25", w.pm25)
        o.put("savedAt", w.savedAt)
        return o.toString()
    }

    fun parseNews(raw: String?): List<NewsItem> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<NewsItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                val link = o.optString("link", "").trim()
                if (title.isEmpty() || !link.startsWith("http")) continue
                out.add(NewsItem(title, link, o.optLong("pubDate", 0L)))
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun encodeNews(items: List<NewsItem>): String {
        val arr = JSONArray()
        for (n in items) {
            if (n.title.isBlank() || !n.link.startsWith("http")) continue
            val o = JSONObject()
            o.put("title", n.title)
            o.put("link", n.link)
            o.put("pubDate", n.pubDate)
            arr.put(o)
        }
        return arr.toString()
    }

    fun readAsset(ctx: Context, name: String): String = try {
        ctx.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        ""
    }

    fun parseWatchlist(raw: String): List<WatchItem> {
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        val out = ArrayList<WatchItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key", "")
            if (key.isEmpty()) continue
            out.add(
                WatchItem(
                    key = key,
                    name = o.optString("name", key),
                    source = o.optString("source", ""),
                    symbol = o.optString("symbol", ""),
                    unit = o.optString("unit", ""),
                    target = optPositive(o, "target"),
                    stop = optPositive(o, "stop"),
                    breakout = optPositive(o, "breakout"),
                    alertPctBelow = optAny(o, "alert_pct_below"),
                    invertWave = o.optBoolean("invert_wave", false),
                    waveMode = o.optString("wave_mode", "")
                )
            )
        }
        return out
    }

    fun parseLevels(raw: String): Levels {
        if (raw.isBlank()) return Levels()
        val root = JSONObject(raw)
        val map = HashMap<String, Double>()
        val br = root.optJSONObject("breakout")
        if (br != null) {
            val keys = br.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = try {
                    br.getDouble(k)
                } catch (_: Exception) {
                    continue
                }
                if (v.isFinite() && v > 0.0) map[k] = v
            }
        }
        val theme = try {
            ThemePalette.fromJson(root.optJSONObject("theme"))
        } catch (_: Exception) {
            ThemePalette.DEFAULT
        }
        val tileExclude = try {
            parseTileExclude(root)
        } catch (_: Exception) {
            Levels.DEFAULT_TILE_EXCLUDE
        }
        val signals = try {
            SignalConfig.fromJson(root.optJSONObject("signals"))
        } catch (_: Exception) {
            SignalConfig.DEFAULT
        }
        return Levels(map, theme, tileExclude, signals)
    }

    /** levels.json 의 tile_exclude(배열) — 없거나 배열이 아니면 기본 ["VIX", "VKOSPI"] */
    fun parseTileExclude(root: JSONObject): Set<String> {
        val arr = root.optJSONArray("tile_exclude") ?: return Levels.DEFAULT_TILE_EXCLUDE
        val out = HashSet<String>()
        for (i in 0 until arr.length()) {
            if (arr.isNull(i)) continue
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    fun loadQuotes(ctx: Context): Map<String, Quote> {
        val raw = prefs(ctx).getString(KEY_QUOTES, null) ?: return emptyMap()
        val out = HashMap<String, Quote>()
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = root.optJSONObject(k) ?: continue
                val price = optPositive(o, "price") ?: continue
                out[k] = Quote(
                    price = price,
                    prev = optPositive(o, "prev"),
                    pct = optAny(o, "pct"),
                    high = optPositive(o, "high"),
                    low = optPositive(o, "low"),
                    src = o.optString("src", ""),
                    time = o.optLong("time", 0L),
                    delayed = o.optBoolean("delayed", false),
                    ext = strOf(o, "ext") ?: ""
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun encodeQuotes(quotes: Map<String, Quote>): String {
        val root = JSONObject()
        for ((k, q) in quotes) {
            val o = JSONObject()
            o.put("price", q.price)
            q.prev?.let { o.put("prev", it) }
            q.pct?.let { o.put("pct", it) }
            q.high?.let { o.put("high", it) }
            q.low?.let { o.put("low", it) }
            o.put("src", q.src)
            o.put("time", q.time)
            o.put("delayed", q.delayed)
            if (q.ext.isNotEmpty()) o.put("ext", q.ext)
            root.put(k, o)
        }
        return root.toString()
    }

    private fun optPositive(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = try {
            o.getDouble(key)
        } catch (_: Exception) {
            return null
        }
        return if (v.isFinite() && v > 0.0) v else null
    }

    private fun optAny(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = try {
            o.getDouble(key)
        } catch (_: Exception) {
            return null
        }
        return if (v.isFinite()) v else null
    }
}

package com.dicle.widget.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

data class WatchItem(
    val key: String,
    val name: String,
    val source: String = "",
    val symbol: String = "",
    val unit: String = "",
    val target: Double? = null,
    val stop: Double? = null,
    val breakout: Double? = null,
    val alertPctBelow: Double? = null,
    val invertWave: Boolean = false,
    val waveMode: String = ""
)

data class Quote(
    val price: Double,
    val prev: Double? = null,
    val pct: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val src: String = "",
    val time: Long = 0L,
    val delayed: Boolean = false,
    /** 프리/애프터마켓 실시간(CNBC ExtendedMktQuote) 표시일 때 "PRE" | "AFT", 아니면 "" */
    val ext: String = ""
)

data class Levels(
    val breakout: Map<String, Double> = emptyMap(),
    val theme: ThemePalette = ThemePalette(),
    val tileExclude: Set<String> = DEFAULT_TILE_EXCLUDE,
    val signals: SignalConfig = SignalConfig()
) {
    companion object {
        /** levels.json 에 tile_exclude 가 없거나 잘못됐을 때 하단 타일에서 제외할 키 (상단 신호등과 중복) */
        val DEFAULT_TILE_EXCLUDE: Set<String> = setOf("VIX", "VKOSPI")
    }
}

/**
 * levels.json 의 theme 블록 — 4색 온도계의 색·구간 기준·자동 점등 여부·목표치 세로선 색을
 * JSON 데이터만으로 원격 변경한다. 값이 없거나 잘못된 hex·구간이면 기본값으로 폴백한다.
 */
data class ThemePalette(
    val lightAuto: Boolean = true,
    val dangerPct: Int = 20,
    val warnPct: Int = 40,
    val calmPct: Int = 80,
    val dangerBg: Int = 0xFF991b1b.toInt(),
    val dangerBorder: Int = 0xFFf87171.toInt(),
    val warnBg: Int = 0xFFd9461a.toInt(),
    val warnBorder: Int = 0xFFfda47a.toInt(),
    val calmBg: Int = 0xFF166534.toInt(),
    val calmBorder: Int = 0xFF4ade80.toInt(),
    val overBg: Int = 0xFF075985.toInt(),
    val overBorder: Int = 0xFF38bdf8.toInt(),
    /** 게이지 100% 목표치 세로선 색 (levels.json theme.target_marker · 기본 핫핑크 #f472b6) */
    val targetMarker: Int = 0xFFf472b6.toInt()
) {
    companion object {
        val DEFAULT = ThemePalette()
        private val HEX_RE = Regex("^#[0-9a-fA-F]{6}$")

        /** "#rrggbb" 만 허용(대소문자 무관). 잘못된 값이면 fallback. */
        fun parseHex(hex: String?, fallback: Int): Int {
            val s = hex?.trim() ?: return fallback
            if (!HEX_RE.matches(s)) return fallback
            return try {
                (0xFF000000L or s.substring(1).toLong(16)).toInt()
            } catch (_: Exception) {
                fallback
            }
        }

        fun fromJson(theme: JSONObject?): ThemePalette {
            if (theme == null) return DEFAULT
            val d = DEFAULT
            var danger = d.dangerPct
            var warn = d.warnPct
            var calm = d.calmPct
            theme.optJSONObject("thresholds")?.let { th ->
                val dg = intOf(th, "danger")
                val wn = intOf(th, "warn")
                val cm = intOf(th, "calm")
                if (dg != null && wn != null && cm != null && dg >= 1 && dg < wn && wn < cm && cm <= 100) {
                    danger = dg
                    warn = wn
                    calm = cm
                }
            }
            val colors = theme.optJSONObject("colors")
            fun pairOf(name: String, bgDef: Int, borderDef: Int): Pair<Int, Int> {
                val o = colors?.optJSONObject(name) ?: return bgDef to borderDef
                return parseHex(strOf(o, "bg"), bgDef) to parseHex(strOf(o, "border"), borderDef)
            }
            val (dbg, dbr) = pairOf("danger", d.dangerBg, d.dangerBorder)
            val (wbg, wbr) = pairOf("warn", d.warnBg, d.warnBorder)
            val (cbg, cbr) = pairOf("calm", d.calmBg, d.calmBorder)
            val (obg, obr) = pairOf("over", d.overBg, d.overBorder)
            val lightAuto = if (theme.opt("light_auto") is Boolean) {
                theme.optBoolean("light_auto", d.lightAuto)
            } else {
                d.lightAuto
            }
            val targetMarker = parseHex(strOf(theme, "target_marker"), d.targetMarker)
            return ThemePalette(
                lightAuto = lightAuto,
                dangerPct = danger, warnPct = warn, calmPct = calm,
                dangerBg = dbg, dangerBorder = dbr,
                warnBg = wbg, warnBorder = wbr,
                calmBg = cbg, calmBorder = cbr,
                overBg = obg, overBorder = obr,
                targetMarker = targetMarker
            )
        }

        private fun intOf(o: JSONObject, key: String): Int? {
            if (!o.has(key) || o.isNull(key)) return null
            val v = try {
                o.getDouble(key)
            } catch (_: Exception) {
                return null
            }
            if (!v.isFinite() || v != floor(v)) return null
            return v.toInt()
        }
    }
}

/** 5단 신호등 구간 1개 (levels.json signals.bands / dvol_bands 원소) */
data class SignalBand(
    val max: Double,
    val label: String,
    val emoji: String,
    val bg: Int,
    val border: Int
)

/**
 * levels.json 의 signals 블록 — 3대 신호등의 5단 구간 경계·라벨·색과 VKOSPI HV20 보정 설정.
 * 잘못된 값(구간 역전·잘못된 hex·타입 오류)은 항목별로 기본값으로 폴백한다.
 */
data class SignalConfig(
    val vkospiHv20Norm: Boolean = true,
    val vkospiHv20Fallback: Double = 38.54,
    val bands: List<SignalBand> = DEFAULT_BANDS,
    val dvolBands: List<SignalBand> = DEFAULT_DVOL_BANDS
) {
    companion object {
        /** VIX · VKOSPI(보정값) 5단 기본값: 15 / 20 / 24 / 29 / 999 */
        val DEFAULT_BANDS: List<SignalBand> = listOf(
            SignalBand(15.0, "과방심", "🟣", 0xFF6b21a8.toInt(), 0xFFc084fc.toInt()),
            SignalBand(20.0, "정상", "🟢", 0xFF166534.toInt(), 0xFF4ade80.toInt()),
            SignalBand(24.0, "경계초입", "🟡", 0xFF854d0e.toInt(), 0xFFfacc15.toInt()),
            SignalBand(29.0, "고경계", "🟠", 0xFF9a3412.toInt(), 0xFFfb923c.toInt()),
            SignalBand(999.0, "공포극단", "🔴", 0xFF991b1b.toInt(), 0xFFf87171.toInt())
        )

        /** BTC DVOL 5단 기본값: 45 / 60 / 68 / 75 / 999 */
        val DEFAULT_DVOL_BANDS: List<SignalBand> = listOf(
            SignalBand(45.0, "과방심", "🟣", 0xFF6b21a8.toInt(), 0xFFc084fc.toInt()),
            SignalBand(60.0, "정상", "🟢", 0xFF166534.toInt(), 0xFF4ade80.toInt()),
            SignalBand(68.0, "경계초입", "🟡", 0xFF854d0e.toInt(), 0xFFfacc15.toInt()),
            SignalBand(75.0, "고경계", "🟠", 0xFF9a3412.toInt(), 0xFFfb923c.toInt()),
            SignalBand(999.0, "공포극단", "🔴", 0xFF991b1b.toInt(), 0xFFf87171.toInt())
        )

        val DEFAULT = SignalConfig()

        fun fromJson(signals: JSONObject?): SignalConfig {
            val d = DEFAULT
            if (signals == null) return d
            val norm = if (signals.has("vkospi_hv20_norm") && signals.opt("vkospi_hv20_norm") is Boolean) {
                signals.optBoolean("vkospi_hv20_norm", d.vkospiHv20Norm)
            } else {
                d.vkospiHv20Norm
            }
            var fallback = d.vkospiHv20Fallback
            val fb = optNum(signals, "vkospi_hv20_fallback")
            if (fb != null && fb >= 5.0 && fb <= 200.0) fallback = fb
            val bands = parseBandList(signals.optJSONArray("bands"), DEFAULT_BANDS) ?: d.bands
            val dvol = parseBandList(signals.optJSONArray("dvol_bands"), DEFAULT_DVOL_BANDS) ?: d.dvolBands
            return SignalConfig(
                vkospiHv20Norm = norm,
                vkospiHv20Fallback = fallback,
                bands = bands,
                dvolBands = dvol
            )
        }

        private fun parseBandList(arr: JSONArray?, def: List<SignalBand>): List<SignalBand>? {
            if (arr == null || arr.length() < 2 || arr.length() > 8) return null
            val out = ArrayList<SignalBand>(arr.length())
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: return null
                val max = optNum(b, "max") ?: return null
                if (max <= 0.0) return null
                if (i > 0 && !(max > out[i - 1].max)) return null
                val bgHex = strOf(b, "bg")
                val borderHex = strOf(b, "border")
                if (!THEME_HEX_RE.matches(bgHex.orEmpty()) || !THEME_HEX_RE.matches(borderHex.orEmpty())) return null
                val d = def[minOf(i, def.size - 1)]
                val label = strOf(b, "label")?.trim()?.takeIf { it.isNotEmpty() } ?: d.label
                val emojiRaw = strOf(b, "emoji")
                val emoji = if (emojiRaw != null) emojiRaw.trim() else d.emoji
                out.add(
                    SignalBand(
                        max = max,
                        label = label,
                        emoji = emoji,
                        bg = ThemePalette.parseHex(bgHex, d.bg),
                        border = ThemePalette.parseHex(borderHex, d.border)
                    )
                )
            }
            return out
        }

        private fun optNum(o: JSONObject, key: String): Double? {
            if (!o.has(key) || o.isNull(key)) return null
            val v = try {
                o.getDouble(key)
            } catch (_: Exception) {
                return null
            }
            return if (v.isFinite()) v else null
        }
    }
}

/** JSON 값이 실제 문자열일 때만 꺼낸다 (null·다른 타입은 null). */
internal fun strOf(o: JSONObject, key: String): String? {
    if (!o.has(key) || o.isNull(key)) return null
    val v = o.opt(key) ?: return null
    return if (v is String) v else null
}

internal val THEME_HEX_RE = Regex("^#[0-9a-fA-F]{6}$")

data class GaugeModel(
    val mode: String,
    val pct: Double,
    val pos: Double,
    val stopPos: Double? = null,
    val targetPos: Double? = null,
    val brkPos: Double? = null,
    val autoLabel: String? = null,
    val stop: Double? = null,
    val target: Double? = null,
    val brk: Double? = null,
    val price: Double = 0.0
)

data class Snapshot(
    val watchlist: List<WatchItem>,
    val levels: Levels,
    val quotes: Map<String, Quote>,
    val savedAt: Long = 0L,
    /** Yahoo ^KS11 일봉으로 계산한 20일 역사적 변동성(연환산 %) — 실패/null 이면 signals.vkospi_hv20_fallback 사용 */
    val hv20: Double? = null,
    /** v1.4 스파크라인: key(KOSPI·NASDAQ·SP500·VIX·SAMSUNG·ANT)별 일중 종가 시계열 */
    val sparks: Map<String, SparkSeries> = emptyMap(),
    /** v1.4 왼쪽 날씨 블록 (Open-Meteo · 천안 고정 좌표) */
    val weather: WeatherInfo? = null,
    /** v1.4 하단 뉴스 헤드라인 (연합뉴스 경제 RSS) — 제목·원문 URL만 */
    val news: List<NewsItem> = emptyList()
)

/** v1.4 날씨 1건 — Open-Meteo 공개 API. 기기 위치 권한 없이 천안 성정동 좌표 고정 사용 */
data class WeatherInfo(
    val tempC: Double = Double.NaN,
    val code: Int = -1,
    val tmax: Double = Double.NaN,
    val tmin: Double = Double.NaN,
    val pm10: Int = -1,
    val pm25: Int = -1,
    val savedAt: Long = 0L
)

/** v1.4 뉴스 헤드라인 1건 (제목 + 원문 URL + 게시 시각) */
data class NewsItem(
    val title: String = "",
    val link: String = "",
    val pubDate: Long = 0L
)

/** v1.4 스파크라인용 일중 종가 시계열 (Yahoo chart range=1d&interval=5m) */
data class SparkSeries(
    val closes: List<Double> = emptyList(),
    /** 전일 종가(기준선) — 값이 없으면 NaN */
    val prevClose: Double = Double.NaN,
    val savedAt: Long = 0L
)

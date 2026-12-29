package com.dicle.widget.data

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
    val delayed: Boolean = false
)

data class Levels(
    val breakout: Map<String, Double> = emptyMap(),
    val theme: ThemePalette = ThemePalette()
)

/**
 * levels.json 의 theme 블록 — 4색 온도계의 색·구간 기준·자동 점등 여부를 JSON 데이터만으로 원격 변경한다.
 * 값이 없거나 잘못된 hex·구간이면 4색 온도계 기본값으로 폴백한다.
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
    val overBorder: Int = 0xFF38bdf8.toInt()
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
                return parseHex(o.optString("bg", ""), bgDef) to parseHex(o.optString("border", ""), borderDef)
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
            return ThemePalette(
                lightAuto = lightAuto,
                dangerPct = danger, warnPct = warn, calmPct = calm,
                dangerBg = dbg, dangerBorder = dbr,
                warnBg = wbg, warnBorder = wbr,
                calmBg = cbg, calmBorder = cbr,
                overBg = obg, overBorder = obr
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
    val savedAt: Long = 0L
)

package com.dicle.widget.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Dicle 상황판 v5 (index.html) 의 신호등·게이지 계산 규칙을 그대로 옮긴 순수 계산 모음.
 */
object GaugeMath {

    data class SignalSpec(
        val key: String,
        val label: String,
        val t1: Double,
        val t2: Double,
        val lo: Double,
        val hi: Double
    )

    /** 3대 신호등 기준 (index.html SIGNALS 와 동일) */
    val SIGNALS: List<SignalSpec> = listOf(
        SignalSpec("VIX", "VIX", 20.0, 30.0, 10.0, 45.0),
        SignalSpec("VKOSPI", "VKOSPI", 30.0, 50.0, 15.0, 75.0),
        SignalSpec("BTC_DVOL", "BTC DVOL", 50.0, 70.0, 25.0, 105.0)
    )

    /** 웹 상황판과 같은 짧은 표시 이름 */
    val SHORT_NAMES: Map<String, String> = mapOf(
        "UPBIT_BTC" to "비트코인",
        "UPBIT_AVAX" to "아발란체",
        "VIX" to "VIX 공포",
        "TNX" to "미 10년물",
        "NVDA" to "엔비디아",
        "SAMSUNG" to "삼성전자",
        "SAMSUNG_PREF" to "삼성전자우",
        "KOSPI" to "코스피",
        "SOX" to "SOX 반도체",
        "GOLD" to "금 선물",
        "USDKRW" to "원/달러",
        "HYG" to "HYG 회사채",
        "ALTEOGEN" to "알테오젠",
        "SOXS" to "SOXS",
        "IONQ" to "아이온큐",
        "ANT" to "앤트로픽",
        "KBANK" to "케이뱅크",
        "KODEX_INVERSE" to "KODEX 인버스",
        "EXC" to "엑셀론",
        "APR" to "에이피알",
        "LASERCELL" to "레이저쎌",
        "LS_ELECTRIC" to "LS ELECTRIC"
    )

    fun clamp(v: Double, lo: Double, hi: Double): Double = if (v < lo) lo else if (v > hi) hi else v

    fun clampInt(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (v > hi) hi else v

    /** 공포 온도 게이지 위치 0~100 (왼쪽 안정 0, 오른쪽 공포 100) */
    fun fearPos(v: Double, s: SignalSpec): Double {
        if (v <= s.t1) return clamp(50.0 * (v - s.lo) / (s.t1 - s.lo), 0.0, 50.0)
        if (v <= s.t2) return 50.0 + 30.0 * (v - s.t1) / (s.t2 - s.t1)
        return 80.0 + 20.0 * clamp((v - s.t2) / (s.hi - s.t2), 0.0, 1.0)
    }

    private fun getNum(v: Double?): Double? = if (v != null && v.isFinite() && v > 0) v else null

    fun breakoutFor(item: WatchItem, levels: Levels): Double? {
        getNum(item.breakout)?.let { return it }
        return getNum(levels.breakout[item.key])
    }

    /**
     * index.html computeGauge() 포팅.
     * mode: "3color" | "target" | "break" | "2r" | "auto"
     */
    fun computeGauge(item: WatchItem, q: Quote, levels: Levels): GaugeModel {
        val stop = getNum(item.stop)
        val target = getNum(item.target)
        val brk = getNum(breakoutFor(item, levels))
        val price = q.price

        // 1) 손절 0% ~ 목표 100% (돌파선이 목표 위면 100% 오른쪽 확장 구간)
        if (stop != null && target != null && target > stop) {
            val p = (price - stop) / (target - stop) * 100.0
            if (brk != null && brk > target) {
                val bp = (brk - stop) / (target - stop) * 100.0
                val x = if (p <= 100.0) {
                    clamp(p, 0.0, 100.0) * 0.8
                } else {
                    80.0 + 20.0 * clamp((p - 100.0) / (bp - 100.0), 0.0, 1.0)
                }
                return GaugeModel(
                    mode = "3color", pct = p, pos = x,
                    stopPos = 0.0, targetPos = 80.0, brkPos = 100.0,
                    stop = stop, target = target, brk = brk, price = price
                )
            }
            return GaugeModel(
                mode = "target", pct = p, pos = clamp(p, 0.0, 100.0),
                stopPos = 0.0, targetPos = 100.0,
                brkPos = if (brk != null && brk > stop) {
                    clamp((brk - stop) / (target - stop) * 100.0, 0.0, 100.0)
                } else null,
                stop = stop, target = target, brk = brk, price = price
            )
        }

        // 2) 손절 0% ~ 돌파선 100% (목표가 없고 돌파선만 있는 지수·코인)
        if (stop != null && brk != null && brk > stop) {
            val p2 = (price - stop) / (brk - stop) * 100.0
            return GaugeModel(
                mode = "break", pct = p2, pos = clamp(p2, 0.0, 100.0),
                stopPos = 0.0, brkPos = 100.0,
                stop = stop, target = target, brk = brk, price = price
            )
        }

        // 3) 손절만 있는 종목: 손절 0% ~ 2R(현재가 기준) 100% 자동 눈금
        if (stop != null && target == null && brk == null) {
            val upper = if (price > stop) stop + 2.0 * (price - stop) else stop * 1.08
            val p3 = (price - stop) / (upper - stop) * 100.0
            return GaugeModel(
                mode = "2r", pct = p3, pos = clamp(p3, 0.0, 100.0),
                stopPos = 0.0,
                stop = stop, target = target, brk = brk, price = price
            )
        }

        // 4) 목표·손절 없는 지수·종목: 자동 범위 (당일 저~고, 없으면 전일 ±2%)
        val low = q.low
        val high = q.high
        val span = if (high != null && low != null) high - low else 0.0
        val lo: Double
        val hi: Double
        var label = "자동"
        if (low != null && high != null && low > 0.0 && high > 0.0 &&
            span >= price * 0.008 && span <= price * 0.15 &&
            price >= low * 0.9 && price <= high * 1.1
        ) {
            lo = low
            hi = high
            label = "당일"
        } else if (q.prev != null && q.prev > 0.0) {
            lo = min(q.prev * 0.98, price * 0.99)
            hi = max(q.prev * 1.02, price * 1.01)
            label = "전일±2%"
        } else {
            lo = price * 0.97
            hi = price * 1.03
            label = "±3%"
        }
        val p4 = if (hi > lo) (price - lo) / (hi - lo) * 100.0 else 50.0
        return GaugeModel(
            mode = "auto", pct = p4, pos = clamp(p4, 0.0, 100.0),
            stopPos = if (stop != null) (stop - lo) / (hi - lo) * 100.0 else null,
            autoLabel = label,
            stop = stop, target = target, brk = brk, price = price
        )
    }

    fun fmtNum(v: Double, dec: Int): String {
        if (v.isNaN() || v.isInfinite()) return "–"
        val neg = v < 0
        val s = String.format(Locale.US, "%,.${dec}f", abs(v))
        return if (neg) "-$s" else s
    }

    fun fmtPrice(v: Double?, unit: String, key: String): String {
        if (v == null || v.isNaN() || v.isInfinite()) return "–"
        return when (unit) {
            "$" -> "$" + fmtNum(v, 2)
            "%" -> fmtNum(v, 3) + "%"
            "원" -> when {
                key == "USDKRW" -> fmtNum(v, 2) + "원"
                v >= 1_000_000.0 -> fmtNum(v / 10000.0, 0) + "만원"
                else -> fmtNum(v, if (v < 100.0) 1 else 0) + "원"
            }
            else -> fmtNum(v, 2)
        }
    }

    data class Chg(val text: String, val cls: String)

    fun chg(pct: Double?, withSpace: Boolean = true): Chg {
        if (pct == null || pct.isNaN() || pct.isInfinite()) return Chg("─", "flat")
        if (abs(pct) < 0.005) return Chg("0.00%", "flat")
        val sign = if (pct > 0) "▲" else "▼"
        val sp = if (withSpace) " " else ""
        return Chg(sign + sp + String.format(Locale.US, "%.2f%%", abs(pct)), if (pct > 0) "up" else "down")
    }
}

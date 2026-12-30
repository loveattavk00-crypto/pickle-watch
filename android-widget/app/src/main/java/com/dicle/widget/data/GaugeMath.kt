package com.dicle.widget.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Dicle 상황판 v7 (index.html) 의 신호등·게이지 계산 규칙을 그대로 옮긴 순수 계산 모음.
 */
object GaugeMath {

    data class SignalSpec(
        val key: String,
        val label: String,
        /** levels.json signals 안에서 사용할 구간 목록 키: "bands" | "dvol_bands" */
        val bandsKey: String,
        /** 게이지 왼쪽 끝(0%) 스케일 값 */
        val lo: Double,
        /** 게이지 오른쪽 끝(100%) 스케일 값 */
        val hi: Double
    )

    /** 3대 신호등 기준 (index.html SIGNALS 와 동일) */
    val SIGNALS: List<SignalSpec> = listOf(
        SignalSpec("VIX", "VIX", "bands", 10.0, 40.0),
        SignalSpec("VKOSPI", "VKOSPI", "bands", 10.0, 40.0),
        SignalSpec("BTC_DVOL", "BTC DVOL", "dvol_bands", 30.0, 90.0)
    )

    /** 웹 상황판과 같은 짧은 표시 이름 */
    val SHORT_NAMES: Map<String, String> = mapOf(
        "UPBIT_BTC" to "비트코인",
        "UPBIT_AVAX" to "아발란체",
        "UPBIT_XRP" to "리플",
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
        "SOXS" to "SOXS",
        "IONQ" to "아이온큐",
        "ANT" to "앤트로픽",
        "KODEX_INVERSE" to "KODEX 인버스",
        "EXC" to "엑셀론",
        "CHEIL" to "제일기획",
        "MACQUARIE" to "맥쿼리인프라",
        "KBFG" to "KB금융",
        "LGES" to "LG에너지솔루션",
        "HANMI" to "한미약품",
        "FARMSTORY" to "팜스토리",
        "NAVER" to "네이버"
    )

    fun clamp(v: Double, lo: Double, hi: Double): Double = if (v < lo) lo else if (v > hi) hi else v

    fun clampInt(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (v > hi) hi else v

    /* ====================== 3대 신호등 (5단 원격 구간) ====================== */

    fun bandsFor(spec: SignalSpec, cfg: SignalConfig): List<SignalBand> =
        if (spec.bandsKey == "dvol_bands") cfg.dvolBands else cfg.bands

    /** 판정값이 속한 구간 인덱스: v <= bands[i].max 인 첫 구간 */
    fun bandIndex(v: Double, bands: List<SignalBand>): Int {
        for (i in bands.indices) {
            if (v <= bands[i].max) return i
        }
        return bands.size - 1
    }

    /**
     * 구간 경계(bands[0..n-2].max)를 20%·40%·60%·80% 에, 양 끝 lo·hi 를 0%·100% 에 맞춘
     * 구간별 선형 눈금 (index.html sigPos 와 동일).
     */
    fun sigPos(v: Double, spec: SignalSpec, bands: List<SignalBand>): Double {
        val n = bands.size
        val ptsV = ArrayList<Double>(n + 1)
        val ptsP = ArrayList<Double>(n + 1)
        ptsV.add(spec.lo)
        ptsP.add(0.0)
        for (i in 0 until n - 1) {
            ptsV.add(bands[i].max)
            ptsP.add((i + 1) * 100.0 / n)
        }
        ptsV.add(spec.hi)
        ptsP.add(100.0)
        if (v <= ptsV[0]) return 0.0
        for (j in 1 until ptsV.size) {
            if (v <= ptsV[j]) {
                val dv = ptsV[j] - ptsV[j - 1]
                if (dv <= 0.0) return ptsP[j - 1]
                return ptsP[j - 1] + (ptsP[j] - ptsP[j - 1]) * (v - ptsV[j - 1]) / dv
            }
        }
        return 100.0
    }

    /** VKOSPI 보정 판정값 = (VKOSPI / HV20) * 15 (HV20 없으면 signals.vkospi_hv20_fallback) */
    fun vkospiAdjusted(v: Double, hv20: Double?, cfg: SignalConfig): Double {
        val h = if (hv20 != null && hv20.isFinite() && hv20 > 0.0) hv20 else cfg.vkospiHv20Fallback
        return v / h * 15.0
    }

    /**
     * ^KS11 일봉 종가 → 20일 역사적 변동성(연환산 %).
     * 마지막 21개 종가의 20개 로그수익률 표본표준편차 × √252 × 100 (index.html computeHv20FromChart 와 동일).
     */
    fun computeHv20(closes: List<Double>): Double? {
        val c = closes.filter { it.isFinite() && it > 0.0 }
        if (c.size < 21) return null
        val last = c.subList(c.size - 21, c.size)
        val rets = DoubleArray(last.size - 1) { i -> ln(last[i + 1] / last[i]) }
        val mean = rets.sum() / rets.size
        var ss = 0.0
        for (r in rets) ss += (r - mean) * (r - mean)
        val sd = sqrt(ss / (rets.size - 1))
        val hv = sd * sqrt(252.0) * 100.0
        if (!hv.isFinite() || hv <= 1.0 || hv >= 300.0) return null
        return Math.round(hv * 100.0) / 100.0
    }

    /* ====================== 종목 게이지 ====================== */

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

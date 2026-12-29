package com.dicle.widget.widget

import com.dicle.widget.data.GaugeMath
import com.dicle.widget.data.GaugeModel
import com.dicle.widget.data.Quote
import com.dicle.widget.data.Snapshot

/** 위젯 그리기에 필요한 종목 1개의 표시 모델 (index.html renderGauge 규칙 포팅) */
data class GaugeView(
    val key: String,
    val name: String,
    val unit: String,
    val order: Int,
    val quote: Quote?,
    val model: GaugeModel?,
    val badge: String,
    val pctClass: String,
    val cellStyle: String, // "" | red | amber | green | cyan
    val tag: String,
    val rp: Int
)

/** 3대 신호등 카드 1개의 표시 모델 */
data class SignalView(
    val key: String,
    val label: String,
    val quote: Quote?,
    val stateCls: String,  // green | yellow | red | gray
    val stateText: String, // 안정 | 주의 | 경계 | 대기
    val valueText: String,
    val chgText: String,
    val chgCls: String,    // up | down | flat
    val pos: Double        // 0~100
)

object WidgetModels {

    fun buildGaugeViews(snap: Snapshot): List<GaugeView> {
        val palette = snap.levels.theme
        val out = ArrayList<GaugeView>(snap.watchlist.size)
        for ((idx, item) in snap.watchlist.withIndex()) {
            val shortName = GaugeMath.SHORT_NAMES[item.key]
                ?: item.name.replace(Regex("\\s*\\([^)]*\\)\\s*"), "").trim().ifEmpty { item.key }
            val q = snap.quotes[item.key]
            if (q == null || !q.price.isFinite() || q.price <= 0.0) {
                out.add(GaugeView(item.key, shortName, item.unit, idx, null, null, "–", "c-wait", "", "", 0))
                continue
            }

            val m = GaugeMath.computeGauge(item, q, snap.levels)
            val rp = Math.round(m.pct).toInt()
            var badge: String
            var pctClass: String
            var cellStyle = ""
            var tag = ""

            // 4색 온도계 규칙 (PC 오이 v11.5 · index.html renderGauge 와 100% 동일)
            //   🔴 danger 미만 / 손절! → red · 🧡 warn 미만 → amber · 🟢 calm 미만(평온) → green · 🩵 calm 이상 / 목표✓ / 돌파! → cyan
            //   구간 기준·자동 점등(light_auto)·색은 levels.json theme 에서 원격으로 바뀔 수 있다(기본 20·40·80 · true).
            //   자동/2R 배지는 그대로 유지하고, 자동 범위 하단은 실제 손절가가 아니므로 '손절!' 대신 숫자 % + 빨강으로 표시.
            fun band(r: Int): Pair<String, String> = when {
                r < palette.dangerPct -> "red" to "c-stop"
                r < palette.warnPct -> "amber" to "c-mid"
                r < palette.calmPct -> "green" to "c-good"
                else -> "cyan" to "c-brk"
            }

            if (m.mode == "auto") {
                tag = "자동"
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                if (palette.lightAuto) {
                    val b = band(rp)
                    cellStyle = b.first
                    pctClass = b.second
                } else {
                    cellStyle = ""
                    pctClass = "c-auto"
                }
            } else if (m.mode == "2r") {
                tag = "2R"
                if (m.stop != null && m.price <= m.stop) {
                    badge = "손절!"
                    pctClass = "c-stop"
                    cellStyle = "red"
                } else if (palette.lightAuto) {
                    badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                    val b = band(rp)
                    cellStyle = b.first
                    pctClass = b.second
                } else {
                    badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                    cellStyle = ""
                    pctClass = "c-auto"
                }
            } else if (m.stop != null && m.price <= m.stop) {
                badge = "손절!"
                pctClass = "c-stop"
                cellStyle = "red"
            } else if (m.brk != null && m.price >= m.brk) {
                badge = "돌파!"
                pctClass = "c-brk"
                cellStyle = "cyan"
            } else if (m.pct >= 100.0) {
                badge = "목표✓"
                pctClass = "c-brk"
                cellStyle = "cyan"
            } else if (m.mode == "break") {
                tag = "자동"
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                val b = band(rp)
                cellStyle = b.first
                pctClass = b.second
            } else {
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                val b = band(rp)
                cellStyle = b.first
                pctClass = b.second
            }

            if (item.key.startsWith("UPBIT_") && q.src == "Bithumb") tag = "Bithumb"

            out.add(
                GaugeView(
                    key = item.key,
                    name = shortName,
                    unit = item.unit,
                    order = idx,
                    quote = q,
                    model = m,
                    badge = badge,
                    pctClass = pctClass,
                    cellStyle = cellStyle,
                    tag = tag,
                    rp = rp
                )
            )
        }
        return out
    }

    /**
     * 4×2 컴팩트 위젯용 핵심 4종목:
     * 위험(red <20%·손절!) → 주의(amber 20~39%) → 목표·과열(cyan 80%+·돌파!) → 평온(green 40~79%) → 미수신(neutral) 순.
     */
    fun priorityGroup(v: GaugeView): Int = when (v.cellStyle) {
        "red" -> 0
        "amber" -> 1
        "cyan" -> 2
        "green" -> 3
        else -> 4
    }

    private fun urgency(v: GaugeView): Double {
        val pct = v.model?.pct ?: 0.0
        return when (priorityGroup(v)) {
            0, 1 -> pct          // 위험·주의: 손절에 가까운 순
            2, 3 -> -pct         // 목표·과열·평온: 목표에 가까운 순
            else -> v.order.toDouble()
        }
    }

    fun selectCompact(views: List<GaugeView>): List<GaugeView> {
        val quoted = views.filter { it.quote != null && it.model != null }
        val sorted = quoted.sortedWith(
            compareBy<GaugeView> { priorityGroup(it) }.thenBy { urgency(it) }
        )
        val picked = ArrayList<GaugeView>(4)
        for (v in sorted) {
            if (picked.size >= 4) break
            picked.add(v)
        }
        if (picked.size < 4) {
            val have = picked.map { it.key }.toSet()
            for (v in views) {
                if (picked.size >= 4) break
                if (v.key !in have) picked.add(v)
            }
        }
        return picked
    }

    fun buildSignalViews(snap: Snapshot): List<SignalView> {
        val out = ArrayList<SignalView>(GaugeMath.SIGNALS.size)
        for (spec in GaugeMath.SIGNALS) {
            val q = snap.quotes[spec.key]
            val v = q?.price?.takeIf { it.isFinite() && it > 0.0 }

            var stateCls = "gray"
            var stateText = "대기"
            if (v != null) {
                if (v >= spec.t2) {
                    stateCls = "red"
                    stateText = "경계"
                } else if (v >= spec.t1) {
                    stateCls = "yellow"
                    stateText = "주의"
                } else {
                    stateCls = "green"
                    stateText = "안정"
                }
            }

            val valueText = if (v == null) "–" else GaugeMath.fmtNum(v, 2)
            val chg = GaugeMath.chg(q?.pct, withSpace = false)
            val chgText = if (v == null) "" else chg.text
            val pos = if (v == null) 0.0 else GaugeMath.clamp(GaugeMath.fearPos(v, spec), 0.0, 100.0)

            out.add(
                SignalView(
                    key = spec.key,
                    label = spec.label,
                    quote = q,
                    stateCls = stateCls,
                    stateText = stateText,
                    valueText = valueText,
                    chgText = chgText,
                    chgCls = chg.cls,
                    pos = pos
                )
            )
        }
        return out
    }
}

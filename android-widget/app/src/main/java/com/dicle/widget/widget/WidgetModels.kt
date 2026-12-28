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

            // index.html renderGauge 의 전광판 신호등 규칙 그대로
            if (m.mode == "auto") {
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                pctClass = "c-auto"
                tag = "자동"
            } else if (m.mode == "2r") {
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                pctClass = "c-auto"
                tag = "2R"
                if (m.stop != null && m.price <= m.stop) {
                    badge = "손절!"
                    pctClass = "c-stop"
                    cellStyle = "red"
                }
            } else if (m.stop != null && m.price <= m.stop) {
                badge = "손절!"
                pctClass = "c-stop"
                cellStyle = "red"
            } else if (m.brk != null && m.price >= m.brk) {
                badge = "돌파!"
                pctClass = "c-brk"
                cellStyle = "cyan"
            } else if (m.mode == "break") {
                tag = "자동"
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                when {
                    rp < 20 -> {
                        pctClass = "c-stop"
                        cellStyle = "red"
                    }
                    rp < 40 -> {
                        pctClass = "c-mid"
                        cellStyle = "amber"
                    }
                    rp >= 80 -> {
                        pctClass = "c-good"
                        cellStyle = "green"
                    }
                    else -> {
                        pctClass = "c-auto"
                        cellStyle = ""
                    }
                }
            } else if (m.pct >= 100.0) {
                badge = if (m.brk != null) "100%↑" else "목표✓"
                pctClass = "c-good"
                cellStyle = "green"
            } else {
                badge = "${GaugeMath.clampInt(rp, 0, 100)}%"
                when {
                    rp < 20 -> {
                        pctClass = "c-stop"
                        cellStyle = "red"
                    }
                    rp < 40 -> {
                        pctClass = "c-mid"
                        cellStyle = "amber"
                    }
                    rp >= 80 -> {
                        pctClass = "c-good"
                        cellStyle = "green"
                    }
                    else -> {
                        pctClass = "c-neutral"
                        cellStyle = ""
                    }
                }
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
     * 위험(손절 근접 red) → 경계(amber) → 목표 근접(green 80%+) → 돌파(cyan) → 일반 → 자동/2R 순.
     */
    fun priorityGroup(v: GaugeView): Int = when (v.cellStyle) {
        "red" -> 0
        "amber" -> 1
        "green" -> 2
        "cyan" -> 3
        else -> if (v.tag == "자동" || v.tag == "2R") 5 else 4
    }

    private fun urgency(v: GaugeView): Double {
        val pct = v.model?.pct ?: 0.0
        return when (priorityGroup(v)) {
            0, 1 -> pct          // 위험·경계: 손절에 가까운 순
            2, 3 -> -pct         // 목표·돌파 근접: 목표에 가까운 순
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

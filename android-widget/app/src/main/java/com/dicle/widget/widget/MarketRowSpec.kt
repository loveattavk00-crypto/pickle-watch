package com.dicle.widget.widget

import kotlin.math.max
import kotlin.math.min

/**
 * v1.6.1 시세 카드 1줄(종목명 · 등락률 · 현재가 · 보조값(VKOSPI) · 스파크라인)의 배치 계산 — 순수 로직.
 *
 * v1.4/v1.6 은 카드 높이만 보고 글자 크기를 정하고(`h / 33dp`), 스파크라인이 카드 폭의 36%를 먹은 뒤
 * 이름·등락률을 각각 같은 x 영역에 그려 폴드 4×4 위젯처럼 좁은 카드(오른쪽 패널 ≈ 210dp)에서
 *   `코1.. 16%`, `5,17…` 처럼 겹치고 잘렸다.
 *
 * v1.6.1 은
 *  1) 텍스트 열([textLeft, textRight])과 스파크라인 열([sparkLeft, sparkRight])을 완전히 분리하고
 *  2) 스파크라인 폭을 카드 폭의 30% 이하로 줄이고
 *  3) 한 줄의 두 텍스트(이름+등락률 / 현재가+보조값) 폭 합이 텍스트 열을 넘으면 글자 크기를
 *     비례 축소(fit)해 절대 겹치거나 `…` 로 잘리지 않게 한다.
 *
 * 안드로이드 API 없이 JVM 단위 테스트로 겹침·잘림 0건을 검증한다.
 */
object MarketRowSpec {

    /** 자동 축소 하한 배율 (기본 글자 크기 대비). 이 아래로 넘치면 렌더러가 마지막 안전 축소를 한 번 더 한다. */
    const val MIN_FIT = 0.42f

    /** 카드 폭에서 스파크라인이 차지하는 최대 비율 (v1.4 0.36 → v1.6.1 0.30) */
    const val SPARK_FRAC = 0.30f
    /** 스파크라인 최대 폭 = 카드 높이 × 이 값 */
    const val SPARK_ASPECT = 1.9f
    const val SPARK_HEIGHT_FRAC = 0.70f

    /** 기본 글자 크기(em) — 행 높이 기준 단위 unit(h,d) 에 곱한다 */
    const val NAME_EM = 11.5f
    const val CHG_EM = 10.5f
    const val VALUE_EM = 12.8f
    const val SUB_EM = 8.8f

    /** 두 줄의 세로 중심(행 높이 대비 비율) */
    const val LINE1_FRAC = 0.29f
    const val LINE2_FRAC = 0.73f

    /** 기존 v1.4 와 같은 '행 높이 33dp = 배율 1' 기준 (0.62 ~ 2.2 배) */
    fun unit(h: Float, d: Float): Float {
        if (d <= 0f) return 1f
        return d * (h / (33f * d)).coerceIn(0.62f, 2.2f)
    }

    fun nameBasePx(h: Float, d: Float): Float = NAME_EM * unit(h, d)
    fun chgBasePx(h: Float, d: Float): Float = CHG_EM * unit(h, d)
    fun valueBasePx(h: Float, d: Float): Float = VALUE_EM * unit(h, d)
    fun subBasePx(h: Float, d: Float): Float = SUB_EM * unit(h, d)

    data class Metrics(
        val textLeft: Float,
        val textRight: Float,
        val textWidth: Float,
        val sparkLeft: Float,
        val sparkRight: Float,
        val sparkTop: Float,
        val sparkBottom: Float,
        val barLeft: Float,
        val barRight: Float,
        val line1Cy: Float,
        val line2Cy: Float,
        val gap: Float,
        val fit: Float,
        val nameFontPx: Float,
        val chgFontPx: Float,
        val valueFontPx: Float,
        val subFontPx: Float
    ) {
        val sparkWidth: Float get() = sparkRight - sparkLeft
        val sparkHeight: Float get() = sparkBottom - sparkTop

        /** 이름이 차지할 수 있는 최대 폭(등락률과 gap 을 뺀 나머지) */
        fun nameMaxW(chgW: Float): Float =
            if (chgW > 0f) (textWidth - chgW - gap).coerceAtLeast(1f) else textWidth

        /** 현재가가 차지할 수 있는 최대 폭(보조값과 gap 을 뺀 나머지) */
        fun valueMaxW(subW: Float): Float =
            if (subW > 0f) (textWidth - subW - gap).coerceAtLeast(1f) else textWidth
    }

    /**
     * @param nameW·chgW·valueW·subW 각 텍스트를 기본 글자 크기(nameBasePx 등)로 쟀을 때의 폭(px). 없으면 0.
     */
    fun compute(
        x: Float, y: Float, w: Float, h: Float, d: Float,
        nameW: Float, chgW: Float, valueW: Float, subW: Float
    ): Metrics {
        val barLeft = x + h * 0.10f
        val barWidth = (h * 0.09f).coerceIn(2.2f * d, 4.8f * d)
        val textLeft = barLeft + barWidth + max(2.2f * d, h * 0.075f)

        val sparkRight = x + w - max(1.8f * d, h * 0.10f)
        val sparkW = min(w * SPARK_FRAC, h * SPARK_ASPECT).coerceAtLeast(1f)
        val sparkLeft = sparkRight - sparkW
        val textRight = sparkLeft - max(1.8f * d, h * 0.075f)
        val textWidth = (textRight - textLeft).coerceAtLeast(1f)
        val gap = max(1.2f * d, h * 0.045f)

        var fit = 1f
        // 1줄: 이름(좌) + 등락률(우)
        when {
            chgW > 0f && nameW + gap + chgW > textWidth ->
                fit = min(fit, ((textWidth - gap) / (nameW + chgW)).coerceAtLeast(0f))
            chgW <= 0f && nameW > textWidth ->
                fit = min(fit, textWidth / nameW)
        }
        // 2줄: 현재가(좌) + 보조값(우)
        when {
            subW > 0f && valueW + gap + subW > textWidth ->
                fit = min(fit, ((textWidth - gap) / (valueW + subW)).coerceAtLeast(0f))
            subW <= 0f && valueW > textWidth ->
                fit = min(fit, textWidth / valueW)
        }
        fit = fit.coerceIn(MIN_FIT, 1f)

        return Metrics(
            textLeft = textLeft,
            textRight = textRight,
            textWidth = textWidth,
            sparkLeft = sparkLeft,
            sparkRight = sparkRight,
            sparkTop = y + h * (1f - SPARK_HEIGHT_FRAC) / 2f,
            sparkBottom = y + h * (1f + SPARK_HEIGHT_FRAC) / 2f,
            barLeft = barLeft,
            barRight = barLeft + barWidth,
            line1Cy = y + h * LINE1_FRAC,
            line2Cy = y + h * LINE2_FRAC,
            gap = gap,
            fit = fit,
            nameFontPx = nameBasePx(h, d) * fit,
            chgFontPx = chgBasePx(h, d) * fit,
            valueFontPx = valueBasePx(h, d) * fit,
            subFontPx = subBasePx(h, d) * fit
        )
    }
}

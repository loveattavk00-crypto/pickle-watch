package com.dicle.widget.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.dicle.widget.data.SparkSeries
import com.dicle.widget.data.WeatherInfo
import com.dicle.widget.data.WidgetSettings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v1.4 대시보드 렌더러 (4×4 위젯 + v1.6.1 전체화면 탁상시계 앱 공용).
 *
 *  - 왼쪽 날씨 블록: Open-Meteo(천안) 현재 기온·날씨·최고/최저·미세먼지 → Canvas Bitmap
 *  - 오른쪽 시장 패널: 코스피·나스닥·S&P500·VIX(+VKOSPI)·삼성전자·앤트로픽 6줄.
 *    각 줄 = 현재가·등락률 + 일중 스파크라인(이어지는 선 차트) + 3색 상태.
 *  - v1.6.1 겹침·잘림 수정: 줄 배치는 [MarketRowSpec] 이 텍스트 열과 스파크라인 열을 완전히 분리하고
 *    폭이 모자라면 글자 크기를 자동 축소한다. `…` 말줄임으로 잘라내지 않는다.
 *  - 3색 직관 규칙: 좋음(안정) = 초록 #22C55E/#4ADE80 · 불장(강세/상승) = 빨강 #EF4444/#FF5C5C ·
 *    나쁨(하락/위험) = 파랑 #3B82F6/#60A5FA — 배경 틴트·테두리·강조 바·차트선·등락률 글자에 연동.
 *  - 고휘도: 모든 글자는 순백 #FFFFFF 또는 고휘도 3색(밝은 쪽 hex)만 사용한다 — 회색 없음.
 */
object DashboardRenderer {

    const val C_WHITE = 0xFFFFFFFF.toInt()
    const val C_GOOD = 0xFF22C55E.toInt()
    const val C_GOOD_HI = 0xFF4ADE80.toInt()
    const val C_HOT = 0xFFEF4444.toInt()
    const val C_HOT_HI = 0xFFFF5C5C.toInt()
    const val C_COLD = 0xFF3B82F6.toInt()
    const val C_COLD_HI = 0xFF60A5FA.toInt()

    private const val C_PANEL_BG = 0xFF0B1426.toInt()
    private const val C_PANEL_LINE = 0xFF2A3F68.toInt()
    private const val C_ROW_BASE = 0xFF0A1322.toInt()
    private const val C_SPARK_BOX = 0xFF060D1A.toInt()

    fun statusBase(status: Int): Int = when (status) {
        WidgetModels.STATUS_HOT -> C_HOT
        WidgetModels.STATUS_COLD -> C_COLD
        else -> C_GOOD
    }

    fun statusBright(status: Int): Int = when (status) {
        WidgetModels.STATUS_HOT -> C_HOT_HI
        WidgetModels.STATUS_COLD -> C_COLD_HI
        else -> C_GOOD_HI
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        val a = (Color.alpha(color) * alpha.coerceIn(0, 255)) / 255
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    fun blend(base: Int, top: Int, amount: Float): Int {
        val a = amount.coerceIn(0f, 1f)
        val r = (Color.red(base) * (1f - a) + Color.red(top) * a).roundToInt()
        val g = (Color.green(base) * (1f - a) + Color.green(top) * a).roundToInt()
        val b = (Color.blue(base) * (1f - a) + Color.blue(top) * a).roundToInt()
        return Color.rgb(r, g, b)
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun strokePaint(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        strokeWidth = width
    }

    internal fun textPaint(
        color: Int,
        sizePx: Float,
        bold: Boolean,
        mono: Boolean,
        align: Paint.Align = Paint.Align.LEFT
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = max(sizePx, 1f)
        typeface = when {
            mono && bold -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            mono -> Typeface.MONOSPACE
            bold -> Typeface.create("sans-serif", Typeface.BOLD)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        textAlign = align
        isSubpixelText = true
    }

    internal fun baselineFor(centerY: Float, p: Paint): Float =
        centerY - (p.ascent() + p.descent()) / 2f

    private fun fillRoundRect(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int) {
        if (r <= l || b <= t) return
        val rr = min(rad, min((r - l) / 2f, (b - t) / 2f)).coerceAtLeast(0f)
        c.drawRoundRect(RectF(l, t, r, b), rr, rr, fillPaint(color))
    }

    private fun strokeRoundRect(
        c: Canvas, l: Float, t: Float, r: Float, b: Float,
        rad: Float, color: Int, w: Float
    ) {
        if (r <= l || b <= t) return
        val half = w / 2f
        val innerW = (r - l) - w
        val innerH = (b - t) - w
        if (innerW <= 0f || innerH <= 0f) return
        val rr = min(rad, min(innerW, innerH) / 2f).coerceAtLeast(0f)
        c.drawRoundRect(RectF(l + half, t + half, r - half, b - half), rr, rr, strokePaint(color, w))
    }

    /** v1.6.1: 폭이 모자라면 글자 크기를 줄여서라도 전체 문장을 그린다 — 말줄임(`…`) 없음. */
    internal fun shrinkFontToFit(p: Paint, text: String, maxW: Float, minPx: Float = 1f) {
        if (maxW <= 0f || text.isEmpty()) return
        var guard = 0
        while (p.measureText(text) > maxW && p.textSize > minPx && guard++ < 120) {
            p.textSize = max(minPx, p.textSize * 0.95f)
        }
    }

    private fun drawShrinkText(
        c: Canvas, text: String, left: Float, right: Float,
        centerY: Float, p: Paint, align: Paint.Align, minPx: Float = 1f
    ) {
        val maxW = right - left
        if (maxW <= 0f) return
        shrinkFontToFit(p, text, maxW, minPx)
        val x = when (align) {
            Paint.Align.RIGHT -> right
            Paint.Align.CENTER -> (left + right) / 2f
            else -> left
        }
        c.drawText(text, x, baselineFor(centerY, p), p)
    }

    /** 대시보드 패널 공통 배경(둥근 모서리 + 테두리) — 카드 투명도 반영 */
    fun drawPanelBg(
        c: Canvas, x: Float, y: Float, w: Float, h: Float, d: Float,
        style: WidgetSettings.State = WidgetSettings.State()
    ) {
        if (w <= 1f || h <= 1f) return
        fillRoundRect(c, x, y, x + w, y + h, 10f * d, withAlpha(C_PANEL_BG, style.cardAlpha))
        strokeRoundRect(c, x, y, x + w, y + h, 10f * d, withAlpha(C_PANEL_LINE, style.cardAlpha), 1.2f * d)
    }

    /* ====================== 날씨 ====================== */

    fun fmtTemp(v: Double): String {
        val r = Math.round(v).toInt()
        return (if (r > 0) "+$r°" else "$r°")
    }

    fun weatherLabel(code: Int): String = when (code) {
        0, 1 -> "맑음"
        2 -> "구름조금"
        3 -> "흐림"
        45, 48 -> "안개"
        51, 53, 55 -> "이슬비"
        56, 57 -> "어는 비"
        61, 63, 65 -> "비"
        66, 67 -> "어는 비"
        71, 73, 75, 77 -> "눈"
        80, 81, 82 -> "소나기"
        85, 86 -> "눈소나기"
        95, 96, 99 -> "뇌우"
        else -> ""
    }

    fun weatherEmoji(code: Int): String = when (code) {
        0 -> "☀️"
        1 -> "🌤️"
        2 -> "⛅"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 56, 57 -> "🌦️"
        61, 63, 65, 66, 67, 80, 81, 82 -> "🌧️"
        71, 73, 75, 77, 85, 86 -> "🌨️"
        95, 96, 99 -> "⛈️"
        else -> "🌡️"
    }

    fun pmGrade10(pm10: Int): String = when {
        pm10 <= 30 -> "좋음"
        pm10 <= 80 -> "보통"
        pm10 <= 150 -> "나쁨"
        else -> "매우나쁨"
    }

    fun pmGrade25(pm25: Int): String = when {
        pm25 <= 15 -> "좋음"
        pm25 <= 35 -> "보통"
        pm25 <= 75 -> "나쁨"
        else -> "매우나쁨"
    }

    /**
     * v1.6.1 날씨 블록: 4줄 구성으로 바꿔 좁은 폭에서도 절대 잘리지 않는다.
     *  1줄: 큰 아이콘 + 현재 기온(+ 남는 자리에 날씨 이름)
     *  2줄: 천안 최고 +4° · 최저 -5°
     *  3줄: 미세 11 좋음
     *  4줄: 초미세 9 좋음
     * 각 줄은 폭을 넘으면 글자 크기를 자동 축소한다(말줄임 없음).
     */
    fun drawWeather(
        c: Canvas, x: Float, y: Float, w: Float, h: Float,
        weather: WeatherInfo?, d: Float,
        style: WidgetSettings.State = WidgetSettings.State(),
        withPanel: Boolean = true
    ) {
        if (w <= 1f || h <= 1f) return
        if (withPanel) drawPanelBg(c, x, y, w, h, d, style)

        val left = x + w * 0.055f
        val right = x + w * 0.945f
        if (right <= left) return

        if (weather == null || !weather.tempC.isFinite()) {
            val p = textPaint(C_WHITE, h * 0.22f, true, false, Paint.Align.CENTER)
            drawShrinkText(c, "날씨 불러오는 중…", left, right, y + h * 0.5f, p, Paint.Align.CENTER, minPx = max(1f, h * 0.07f))
            return
        }

        // 1줄: 날씨 아이콘 + 현재 기온
        val cy1 = y + h * 0.26f
        val iconP = textPaint(C_WHITE, h * 0.30f, false, false)
        val icon = weatherEmoji(weather.code)
        val iconW = iconP.measureText(icon)
        val iconGap = w * 0.03f
        val tempText = fmtTemp(weather.tempC)
        val tempP = textPaint(C_WHITE, h * 0.40f, true, true)
        val tempAvail = max(1f, (right - left) - iconW - iconGap)
        shrinkFontToFit(tempP, tempText, tempAvail, minPx = max(1f, h * 0.13f))
        var tempW = tempP.measureText(tempText)
        if (tempW > tempAvail) {
            // 기온이 하한까지 줄여도 남으면 아이콘까지 함께 줄인다
            val k = (tempAvail / tempW).coerceIn(0.3f, 1f)
            iconP.textSize *= k
            tempP.textSize *= k
            tempW = tempP.measureText(tempText)
        }
        val drawnIconW = iconP.measureText(icon)
        c.drawText(icon, left, baselineFor(cy1, iconP), iconP)
        val tempLeft = left + drawnIconW + iconGap
        c.drawText(tempText, tempLeft, baselineFor(cy1, tempP), tempP)

        // 남는 자리에만 날씨 이름(맑음·흐림…)을 조용히 덧붙인다 — 자리가 없으면 생략(겹침 금지)
        val label = weatherLabel(weather.code)
        if (label.isNotEmpty()) {
            val lx = tempLeft + tempW + w * 0.035f
            val room = right - lx
            val labelP = textPaint(C_WHITE, h * 0.17f, true, false, Paint.Align.RIGHT)
            if (room >= labelP.measureText(label) * 0.62f) {
                shrinkFontToFit(labelP, label, room, minPx = max(1f, h * 0.06f))
                c.drawText(label, right, baselineFor(cy1, labelP), labelP)
            }
        }

        // 2줄: 천안 최고 / 최저 — 폭이 좁으면 '천안'을 빼고 더 크게 그린다(잘림 없음)
        if (weather.tmax.isFinite() && weather.tmin.isFinite()) {
            val p2 = textPaint(C_WHITE, h * 0.175f, true, false)
            val maxW2 = right - left
            val lo = "최고 ${fmtTemp(weather.tmax)} · 최저 ${fmtTemp(weather.tmin)}"
            val full = "천안 $lo"
            // '천안'까지 넣어도 글자 크기를 60% 이상 유지할 때만 전체 문장을 쓴다
            val line2 = if (p2.measureText(full) * 0.60f <= maxW2) full else lo
            drawShrinkText(c, line2, left, right, y + h * 0.555f, p2, Paint.Align.LEFT, minPx = max(1f, h * 0.055f))
        }

        // 3줄: 미세먼지 (수신된 경우만)
        if (weather.pm10 >= 0) {
            val p3 = textPaint(C_WHITE, h * 0.16f, true, false)
            drawShrinkText(
                c, "미세 ${weather.pm10} ${pmGrade10(weather.pm10)}",
                left, right, y + h * 0.755f, p3, Paint.Align.LEFT, minPx = max(1f, h * 0.05f)
            )
        }

        // 4줄: 초미세먼지
        if (weather.pm25 >= 0) {
            val p4 = textPaint(C_WHITE, h * 0.16f, true, false)
            drawShrinkText(
                c, "초미세 ${weather.pm25} ${pmGrade25(weather.pm25)}",
                left, right, y + h * 0.925f, p4, Paint.Align.LEFT, minPx = max(1f, h * 0.05f)
            )
        }
    }

    fun renderWeather(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        weather: WeatherInfo?,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): Bitmap {
        val w = max(1, widthPx)
        val h = max(1, heightPx)
        val d = ctx.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawWeather(c, 0f, 0f, w.toFloat(), h.toFloat(), weather, d, style, withPanel = true)
        return bmp
    }

    /* ====================== 시장 패널 (지수 4 + 종목 2 + 스파크라인) ====================== */

    fun renderMarketPanel(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        rows: List<WidgetModels.MarketRowView>,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): Bitmap {
        val w = max(1, widthPx)
        val h = max(1, heightPx)
        val d = ctx.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawMarketPanel(c, 0f, 0f, w.toFloat(), h.toFloat(), rows, d, style)
        return bmp
    }

    /** 시장 패널 6줄을 임의의 Canvas 영역에 그린다(위젯 Bitmap · 앱 전체화면 공용) */
    fun drawMarketPanel(
        c: Canvas, x: Float, y: Float, w: Float, h: Float,
        rows: List<WidgetModels.MarketRowView>, d: Float,
        style: WidgetSettings.State = WidgetSettings.State()
    ) {
        if (w <= 1f || h <= 1f) return
        drawPanelBg(c, x, y, w, h, d, style)

        val pad = 3f * d
        val gap = 2.5f * d
        val n = rows.size.coerceAtLeast(1)
        val rowH = ((h - 2f * pad - gap * (n - 1)) / n).coerceAtLeast(6f)
        for ((i, row) in rows.withIndex()) {
            val top = y + pad + i * (rowH + gap)
            drawMarketRow(c, x + pad, top, w - 2f * pad, rowH, row, d, style)
        }
    }

    private fun drawMarketRow(
        c: Canvas, x: Float, y: Float, w: Float, h: Float,
        row: WidgetModels.MarketRowView, d: Float, style: WidgetSettings.State
    ) {
        if (w <= 1f || h <= 1f) return
        val base = statusBase(row.status)
        val hi = statusBright(row.status)
        val rad = h * 0.24f

        // 3색 상태 배경 틴트 + 테두리
        fillRoundRect(c, x, y, x + w, y + h, rad, withAlpha(blend(C_ROW_BASE, base, 0.17f), style.cardAlpha))
        strokeRoundRect(c, x, y, x + w, y + h, rad, withAlpha(base, (200 * style.cardAlpha) / 255), 1.2f * d)

        val nameP = textPaint(C_WHITE, MarketRowSpec.nameBasePx(h, d), true, false)
        val chgP = textPaint(hi, MarketRowSpec.chgBasePx(h, d), true, true, Paint.Align.RIGHT)
        val valP = textPaint(C_WHITE, MarketRowSpec.valueBasePx(h, d), true, true)
        val subP = textPaint(C_WHITE, MarketRowSpec.subBasePx(h, d), true, true, Paint.Align.RIGHT)

        val nameW = nameP.measureText(row.name)
        val chgW = if (row.chgText.isEmpty()) 0f else chgP.measureText(row.chgText)
        val valW = valP.measureText(row.valueText)
        val subW = if (row.subText.isEmpty()) 0f else subP.measureText(row.subText)

        val m = MarketRowSpec.compute(x, y, w, h, d, nameW, chgW, valW, subW)
        nameP.textSize = m.nameFontPx
        chgP.textSize = m.chgFontPx
        valP.textSize = m.valueFontPx
        subP.textSize = m.subFontPx

        // 실제 폰트 측정 기준 마지막 안전 조정 — 두 텍스트 폭 합이 텍스트 열을 넘으면 함께 더 줄인다
        var guard = 0
        while (guard++ < 8) {
            val nw = nameP.measureText(row.name)
            val cw = if (row.chgText.isEmpty()) 0f else chgP.measureText(row.chgText)
            val vw = valP.measureText(row.valueText)
            val sw = if (row.subText.isEmpty()) 0f else subP.measureText(row.subText)
            val need1 = if (cw > 0f) nw + m.gap + cw else nw
            val need2 = if (sw > 0f) vw + m.gap + sw else vw
            if (need1 <= m.textWidth + 0.01f && need2 <= m.textWidth + 0.01f) break
            var k = 1f
            if (need1 > m.textWidth + 0.01f) k = min(k, m.textWidth / need1)
            if (need2 > m.textWidth + 0.01f) k = min(k, m.textWidth / need2)
            k = k.coerceIn(0.5f, 0.98f)
            nameP.textSize *= k
            chgP.textSize *= k
            valP.textSize *= k
            subP.textSize *= k
        }

        // 왼쪽 3색 강조 바
        fillRoundRect(c, m.barLeft, y + h * 0.17f, m.barRight, y + h * 0.83f, (m.barRight - m.barLeft) / 2f, hi)

        // 1줄: 종목명(좌) · 등락률(우) — 등락률 폭을 뺀 자리에 이름을 맞춘다(겹침·말줄임 0)
        val chgFinalW = if (row.chgText.isEmpty()) 0f else chgP.measureText(row.chgText)
        shrinkFontToFit(nameP, row.name, m.nameMaxW(chgFinalW))
        c.drawText(row.name, m.textLeft, baselineFor(m.line1Cy, nameP), nameP)
        if (row.chgText.isNotEmpty()) {
            c.drawText(row.chgText, m.textRight, baselineFor(m.line1Cy, chgP), chgP)
        }

        // 2줄: 현재가(좌) + 보조 VKOSPI(우)
        val subFinalW = if (row.subText.isEmpty()) 0f else subP.measureText(row.subText)
        shrinkFontToFit(valP, row.valueText, m.valueMaxW(subFinalW))
        val valueFinalW = valP.measureText(row.valueText)
        c.drawText(row.valueText, m.textLeft, baselineFor(m.line2Cy, valP), valP)
        if (row.subText.isNotEmpty()) {
            shrinkFontToFit(subP, row.subText, m.textWidth - valueFinalW - m.gap)
            c.drawText(row.subText, m.textRight, baselineFor(m.line2Cy, subP), subP)
        }

        drawSparkline(c, m.sparkLeft, m.sparkTop, m.sparkWidth, m.sparkHeight, row.spark, hi, d)
    }

    private fun drawSparkline(
        c: Canvas, left: Float, top: Float, w: Float, h: Float,
        series: SparkSeries?, hi: Int, d: Float
    ) {
        fillRoundRect(c, left, top, left + w, top + h, h * 0.18f, C_SPARK_BOX)
        val closes = series?.closes
        if (closes == null || closes.size < 2 || w <= 2f || h <= 2f) return

        var mn = Double.MAX_VALUE
        var mx = -Double.MAX_VALUE
        for (v in closes) {
            if (!v.isFinite()) continue
            if (v < mn) mn = v
            if (v > mx) mx = v
        }
        if (!mn.isFinite() || !mx.isFinite()) return
        val prev = series.prevClose
        if (prev.isFinite() && prev > 0.0) {
            if (prev < mn) mn = prev
            if (prev > mx) mx = prev
        }
        if (mx - mn < 1e-9) {
            mx += 1.0
            mn -= 1.0
        }

        val padX = w * 0.07f
        val padY = h * 0.16f
        val plotW = (w - padX * 2f).coerceAtLeast(1f)
        val plotH = (h - padY * 2f).coerceAtLeast(1f)
        val last = (closes.size - 1).toFloat()

        fun px(i: Int): Float = left + padX + plotW * i / last
        fun py(v: Double): Float = top + padY + plotH * (1.0 - (v - mn) / (mx - mn)).toFloat()

        // 아래로 갈수록 사라지는 3색 그라디언트 채움
        val area = Path()
        val baseY = top + h - padY * 0.35f
        area.moveTo(px(0), baseY)
        for (i in closes.indices) area.lineTo(px(i), py(closes[i]))
        area.lineTo(px(closes.size - 1), baseY)
        area.close()
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, top, 0f, top + h,
                Color.argb(115, Color.red(hi), Color.green(hi), Color.blue(hi)),
                Color.argb(0, Color.red(hi), Color.green(hi), Color.blue(hi)),
                Shader.TileMode.CLAMP
            )
        }
        c.drawPath(area, fillP)

        // 전일 종가 기준선 (흰 점선 — 회색 아님)
        if (prev.isFinite() && prev > 0.0 && prev >= mn && prev <= mx) {
            val yPrev = py(prev)
            val dashP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.argb(150, 255, 255, 255)
                strokeWidth = 1f * d
                pathEffect = DashPathEffect(floatArrayOf(2.2f * d, 2.2f * d), 0f)
            }
            c.drawLine(left + padX, yPrev, left + w - padX, yPrev, dashP)
        }

        // 이어지는 가격 선 (굵은 고휘도 3색)
        val line = Path()
        line.moveTo(px(0), py(closes[0]))
        for (i in 1 until closes.size) line.lineTo(px(i), py(closes[i]))
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = hi
            strokeWidth = max(2.2f * d, h * 0.085f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        c.drawPath(line, lineP)

        // 현재가 점 (흰 테두리 + 3색 중심)
        val ex = px(closes.size - 1)
        val ey = py(closes.last())
        c.drawCircle(ex, ey, max(3.0f * d, h * 0.11f), fillPaint(C_WHITE))
        c.drawCircle(ex, ey, max(1.8f * d, h * 0.065f), fillPaint(hi))
    }
}

/**
 * 4×4 대시보드 레이아웃 수치 — 위젯 비트맵 크기·TextClock 글자 크기를 위젯 dp 크기에서 계산한다.
 * (widget_full.xml 의 weight 비율과 같은 값 유지)
 *
 * v1.6.1: 폴드처럼 좁은 4×4 위젯에서 오른쪽 시세 6줄이 숨 쉴 수 있도록
 *  - 왼쪽 패널 비중 0.42 → 0.35 (오른쪽 0.65)
 *  - 왼쪽 패널은 날씨 4줄(0.36) + 시계(0.56) + 날짜(0.08) 로 재배분
 */
object DashboardLayout {
    const val PAD_DP = 5f
    const val HEADER_DP = 16f
    const val BODY_MARGIN_TOP_DP = 2f
    const val NEWS_MARGIN_TOP_DP = 3f
    const val GAP_DP = 4f
    const val LEFT_WEIGHT = 0.35f
    const val RIGHT_WEIGHT = 0.65f
    const val WEATHER_FRAC = 0.36f
    const val CLOCK_FRAC = 0.56f
    const val DATE_FRAC = 0.08f
    const val BODY_WEIGHT = 1f
    const val NEWS_WEIGHT = 0.44f
    const val NEWS_ROWS = 4
    const val CLOCK_PANEL_PAD_DP = 2f

    /** v1.6 가로 한 줄 "HH:mm" 폭: Roboto Condensed Bold 실측 2.19em + letterSpacing -0.02em → 여유분 포함 2.25em */
    const val CLOCK_EM = 2.25f
    const val CLOCK_FILL = 0.97f

    /**
     * v1.6 한 줄 시계 "HH:mm" 글자 크기(dp).
     * 예전 2줄(HH\nmm) 크기 공식(leftW*0.80)은 가로 폭을 넘어 한 줄로 두면 '14:25'가 잘렸다.
     * 이제 시계 칸의 안쪽 가로 폭 안에 5글자가 꽉 차는 크기를 계산한다.
     */
    fun clockFontDpFor(leftW: Float, clockBoxH: Float): Float {
        val innerW = (leftW - 2f * CLOCK_PANEL_PAD_DP).coerceAtLeast(20f)
        val byWidth = innerW * CLOCK_FILL / CLOCK_EM
        return min(clockBoxH * 0.62f, byWidth).coerceIn(16f, 120f)
    }

    data class Metrics(
        val wDp: Float,
        val hDp: Float,
        val contentW: Float,
        val topH: Float,
        val leftW: Float,
        val rightW: Float,
        val weatherH: Float,
        val clockH: Float,
        val dateH: Float,
        val newsH: Float,
        val clockFontDp: Float,
        val newsRowH: Float,
        val newsFontDp: Float,
        val newsTitleFontDp: Float
    )

    fun metrics(wDpIn: Float, hDpIn: Float): Metrics {
        val wDp = wDpIn.coerceIn(160f, 640f)
        val hDp = hDpIn.coerceIn(200f, 960f)
        val contentW = (wDp - 2f * PAD_DP).coerceAtLeast(120f)
        val bodyAvail = (hDp - 2f * PAD_DP - HEADER_DP - BODY_MARGIN_TOP_DP - NEWS_MARGIN_TOP_DP).coerceAtLeast(100f)
        val newsH = bodyAvail * NEWS_WEIGHT / (BODY_WEIGHT + NEWS_WEIGHT)
        val topH = (bodyAvail - newsH).coerceAtLeast(60f)
        val colAvail = (contentW - GAP_DP).coerceAtLeast(80f)
        val leftW = colAvail * LEFT_WEIGHT
        val rightW = colAvail * RIGHT_WEIGHT
        val weatherH = topH * WEATHER_FRAC
        val clockH = topH * CLOCK_FRAC
        val dateH = topH * DATE_FRAC
        // 왼쪽 패널 padding 2dp×2 를 뺀 실제 시계 칸 크기로 글자를 맞춘다(v1.6.1)
        val clockBoxH = (clockH - 4f * CLOCK_FRAC - 2f * CLOCK_PANEL_PAD_DP).coerceAtLeast(20f)
        val clockFontDp = clockFontDpFor(leftW - 4f, clockBoxH)
        val newsRowH = ((newsH - 4f - 12f) / NEWS_ROWS).coerceAtLeast(8f)
        val newsFontDp = (newsRowH * 0.66f).coerceIn(8f, 20f)
        val newsTitleFontDp = (newsFontDp * 0.82f).coerceIn(7f, 15f)
        return Metrics(
            wDp, hDp, contentW, topH, leftW, rightW,
            weatherH, clockH, dateH, newsH,
            clockFontDp, newsRowH, newsFontDp, newsTitleFontDp
        )
    }
}

/**
 * v1.6.1 전체화면 탁상시계 앱 왼쪽 패널(날씨 + 초대형 한 줄 시계 + 날짜)의 순수 레이아웃 계산.
 * 태블릿 가로(1024×600 · 1280×800)에서 화면을 꽉 채우는 크기를 뽑는다.
 */
object ClockPanelLayout {
    const val WEATHER_FRAC = 0.36f
    const val CLOCK_FRAC = 0.56f
    const val DATE_FRAC = 0.08f
    /** "HH:mm" 한 줄 폭(em, sans-serif-condensed Bold 실측 여유분 포함) */
    const val CLOCK_EM = 2.25f
    /** 옆에 작게 붙는 ":ss" 글자 크기 배율 */
    const val SEC_SCALE = 0.30f
    const val SEC_GAP_EM = 0.08f
    const val SEC_CHAR_EM = 0.60f
    /** "HH:mm" + gap + ":ss"(작은 글씨 3자) 합친 폭(em, 주 시계 글자 크기 기준) */
    const val TOTAL_EM = CLOCK_EM + SEC_GAP_EM + 3f * SEC_CHAR_EM * SEC_SCALE
    const val SIDE_PAD_FRAC = 0.03f
    const val V_PAD_DP = 2f

    data class Metrics(
        val wDp: Float,
        val hDp: Float,
        val weatherH: Float,
        val clockH: Float,
        val dateH: Float,
        val clockFontDp: Float,
        val dateFontDp: Float
    )

    fun metrics(wDpIn: Float, hDpIn: Float): Metrics {
        val wDp = wDpIn.coerceIn(80f, 2400f)
        val hDp = hDpIn.coerceIn(80f, 1600f)
        val weatherH = hDp * WEATHER_FRAC
        val clockH = hDp * CLOCK_FRAC
        val dateH = hDp * DATE_FRAC
        val innerW = (wDp * (1f - 2f * SIDE_PAD_FRAC)).coerceAtLeast(20f)
        val byWidth = innerW / TOTAL_EM
        val byHeight = (clockH - 2f * V_PAD_DP).coerceAtLeast(10f) * 0.80f
        val clockFontDp = min(byWidth, byHeight).coerceIn(16f, 480f)
        val dateFontDp = (dateH * 0.72f).coerceIn(8f, 48f)
        return Metrics(wDp, hDp, weatherH, clockH, dateH, clockFontDp, dateFontDp)
    }
}

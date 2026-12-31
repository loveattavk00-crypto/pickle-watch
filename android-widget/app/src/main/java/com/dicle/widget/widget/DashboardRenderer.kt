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
 * v1.4 대시보드 렌더러 (4×4 위젯 전용).
 *
 *  - 왼쪽 날씨 블록: Open-Meteo(천안) 현재 기온·날씨·최고/최저·미세먼지 → Canvas Bitmap
 *  - 오른쪽 시장 패널: 코스피·나스닥·S&P500·VIX(+VKOSPI)·삼성전자·앤트로픽 6줄.
 *    각 줄 = 현재가·등락률 + 일중 스파크라인(이어지는 선 차트) + 3색 상태.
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

    private fun textPaint(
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

    private fun baselineFor(centerY: Float, p: Paint): Float =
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

    fun fitText(text: String, p: Paint, maxW: Float): String {
        if (maxW <= 0f) return ""
        if (p.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 1) {
            end--
            val cand = text.substring(0, end).trimEnd() + "…"
            if (p.measureText(cand) <= maxW) return cand
        }
        return "…"
    }

    /** maxW 에 안 들어가면 글자 크기를 최대 35% 까지 줄여서라도 전체 문장을 그린다 */
    private fun drawFitText(
        c: Canvas, text: String, left: Float, right: Float,
        centerY: Float, p: Paint, align: Paint.Align
    ) {
        val maxW = right - left
        if (maxW <= 0f) return
        val base = p.textSize
        var size = base
        while (p.measureText(text) > maxW && size > base * 0.65f) {
            size *= 0.94f
            p.textSize = max(size, 1f)
        }
        val shown = if (p.measureText(text) > maxW) fitText(text, p, maxW) else text
        val x = if (align == Paint.Align.RIGHT) right else left
        c.drawText(shown, x, baselineFor(centerY, p), p)
    }

    /* ====================== 날씨 ====================== */

    private fun fmtTemp(v: Double): String {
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
        val rad = 10f * d
        fillRoundRect(c, 0f, 0f, w.toFloat(), h.toFloat(), rad, withAlpha(C_PANEL_BG, style.cardAlpha))
        strokeRoundRect(c, 0f, 0f, w.toFloat(), h.toFloat(), rad, withAlpha(C_PANEL_LINE, style.cardAlpha), 1.2f * d)

        val wf = w.toFloat()
        val hf = h.toFloat()
        val padX = wf * 0.055f
        val left = padX
        val right = wf - padX

        if (weather == null || !weather.tempC.isFinite()) {
            val p = textPaint(C_WHITE, hf * 0.23f, true, false)
            drawFitText(c, "날씨 불러오는 중…", left, right, hf * 0.5f, p, Paint.Align.LEFT)
            return bmp
        }

        // 1줄: 날씨 아이콘 + 기온 + 날씨 이름
        val cy1 = hf * 0.33f
        val iconP = textPaint(C_WHITE, hf * 0.36f, false, false)
        val icon = weatherEmoji(weather.code)
        c.drawText(icon, left, baselineFor(cy1, iconP), iconP)
        val iconW = iconP.measureText(icon)

        val tempP = textPaint(C_WHITE, hf * 0.40f, true, true)
        val tempText = fmtTemp(weather.tempC)
        val tx = left + iconW + wf * 0.025f
        c.drawText(tempText, tx, baselineFor(cy1, tempP), tempP)
        val tempW = tempP.measureText(tempText)

        val label = weatherLabel(weather.code)
        if (label.isNotEmpty()) {
            val lx = tx + tempW + wf * 0.035f
            if (lx < right - hf * 0.3f) {
                val lblP = textPaint(C_WHITE, hf * 0.20f, true, false)
                drawFitText(c, label, lx, right, cy1, lblP, Paint.Align.LEFT)
            }
        }

        // 2줄: 천안 + 최고/최저
        if (weather.tmax.isFinite() && weather.tmin.isFinite()) {
            val line2 = "천안 최고 ${fmtTemp(weather.tmax)} 최저 ${fmtTemp(weather.tmin)}"
            val p2 = textPaint(C_WHITE, hf * 0.185f, true, false)
            drawFitText(c, line2, left, right, hf * 0.68f, p2, Paint.Align.LEFT)
        }

        // 3줄: 미세먼지 (수신된 경우만)
        if (weather.pm10 >= 0) {
            val sb = StringBuilder("미세 ${weather.pm10} ${pmGrade10(weather.pm10)}")
            if (weather.pm25 >= 0) sb.append(" · 초미세 ${weather.pm25} ${pmGrade25(weather.pm25)}")
            val p3 = textPaint(C_WHITE, hf * 0.165f, true, false)
            drawFitText(c, sb.toString(), left, right, hf * 0.875f, p3, Paint.Align.LEFT)
        }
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
        fillRoundRect(c, 0f, 0f, w.toFloat(), h.toFloat(), 10f * d, withAlpha(C_PANEL_BG, style.cardAlpha))
        strokeRoundRect(c, 0f, 0f, w.toFloat(), h.toFloat(), 10f * d, withAlpha(C_PANEL_LINE, style.cardAlpha), 1.2f * d)

        val pad = 3f * d
        val gap = 2.5f * d
        val n = rows.size.coerceAtLeast(1)
        val rowH = ((h - 2f * pad - gap * (n - 1)) / n).coerceAtLeast(6f)
        for ((i, row) in rows.withIndex()) {
            val top = pad + i * (rowH + gap)
            drawMarketRow(c, pad, top, w - 2f * pad, rowH, row, d, style)
        }
        return bmp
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

        val s = (h / (33f * d)).coerceIn(0.62f, 2.2f)
        val u = d * s
        val barW = (h * 0.10f).coerceIn(2.6f * d, 4.6f * d)
        val barLeft = x + h * 0.14f
        fillRoundRect(c, barLeft, y + h * 0.17f, barLeft + barW, y + h * 0.83f, barW / 2f, hi)

        val textLeft = barLeft + barW + 4.6f * u
        val sparkH = h * 0.72f
        val sparkTop = y + (h - sparkH) / 2f
        val sparkW = min(w * 0.36f, h * 2.1f)
        val sparkRight = x + w - h * 0.16f
        val sparkLeft = sparkRight - sparkW
        val textRight = sparkLeft - h * 0.12f

        val cy1 = y + h * 0.30f
        val cy2 = y + h * 0.72f

        // 1줄: 이름(순백) + 등락률(고휘도 3색)
        val nameP = textPaint(C_WHITE, 11.5f * u, true, false)
        c.drawText(fitText(row.name, nameP, (textRight - textLeft) * 0.60f), textLeft, baselineFor(cy1, nameP), nameP)
        val chgP = textPaint(hi, 11f * u, true, true, Paint.Align.RIGHT)
        c.drawText(row.chgText, textRight, baselineFor(cy1, chgP), chgP)

        // 2줄: 현재가(순백 모노) + 보조(VKOSPI) — 작은 보조값은 순백 유지
        val subP = textPaint(C_WHITE, 8.8f * u, true, true, Paint.Align.RIGHT)
        val subW = if (row.subText.isNotEmpty()) subP.measureText(row.subText) else 0f
        val valMaxW = max(1f, (textRight - textLeft) - (if (subW > 0f) subW + 3f * u else 0f))
        val valP = textPaint(C_WHITE, 12.8f * u, true, true)
        c.drawText(fitText(row.valueText, valP, valMaxW), textLeft, baselineFor(cy2, valP), valP)
        if (row.subText.isNotEmpty()) {
            c.drawText(row.subText, textRight, baselineFor(cy2, subP), subP)
        }

        // 스파크라인
        drawSparkline(c, sparkLeft, sparkTop, sparkW, sparkH, row.spark, hi, d)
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
 */
object DashboardLayout {
    const val PAD_DP = 5f
    const val HEADER_DP = 16f
    const val BODY_MARGIN_TOP_DP = 2f
    const val NEWS_MARGIN_TOP_DP = 3f
    const val GAP_DP = 4f
    const val LEFT_WEIGHT = 0.42f
    const val RIGHT_WEIGHT = 0.58f
    const val WEATHER_FRAC = 0.30f
    const val CLOCK_FRAC = 0.62f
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
        val clockBoxH = (clockH - 2f * CLOCK_PANEL_PAD_DP).coerceAtLeast(20f)
        val clockFontDp = clockFontDpFor(leftW, clockBoxH)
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

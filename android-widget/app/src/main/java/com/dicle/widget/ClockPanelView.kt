package com.dicle.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.dicle.widget.data.WeatherInfo
import com.dicle.widget.data.WidgetSettings
import com.dicle.widget.widget.ClockPanelLayout
import com.dicle.widget.widget.DashboardRenderer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * v1.6.1 전체화면 탁상시계 앱 왼쪽 패널 — 한 Canvas 에 모두 그린다.
 *  - 상단: 천안 날씨(큰 아이콘 + 기온 + 최고/최저 + 미세/초미세) — DashboardRenderer.drawWeather 공용
 *  - 중앙: 초대형 실시간 한 줄 시계 `HH:mm` + 작게 붙는 `:ss` (1초마다 갱신)
 *  - 하단: `12.31 목` 날짜
 *  - 폭이 모자라면 글자 크기를 자동 축소한다(겹침·잘림 없음).
 */
class ClockPanelView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var weather: WeatherInfo? = null
    private var style: WidgetSettings.State = WidgetSettings.State()
    private var hour = -1
    private var minute = -1
    private var second = -1
    private var dateText = ""

    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = DashboardRenderer.C_WHITE
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        isSubpixelText = true
    }
    private val secPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = DashboardRenderer.C_WHITE
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        isSubpixelText = true
    }
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = DashboardRenderer.C_WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        isSubpixelText = true
        textAlign = Paint.Align.CENTER
    }

    fun setWeather(w: WeatherInfo?) {
        if (weather == w) return
        weather = w
        invalidate()
    }

    fun setPanelStyle(s: WidgetSettings.State) {
        style = s
        invalidate()
    }

    /** 시각·날짜 갱신 — 값이 바뀐 항목이 있을 때만 다시 그린다 */
    fun setNow(h: Int, m: Int, s: Int, date: String) {
        if (h == hour && m == minute && s == second && date == dateText) return
        hour = h
        minute = m
        second = s
        dateText = date
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return
        val d = resources.displayMetrics.density
        val m = ClockPanelLayout.metrics(w / d, h / d)

        // 왼쪽 패널 전체 배경
        DashboardRenderer.drawPanelBg(canvas, 0f, 0f, w, h, d, style)

        // 상단: 날씨 (패널 배경은 위에서 이미 그렸으므로 withPanel=false)
        val weatherHpx = m.weatherH * d
        DashboardRenderer.drawWeather(canvas, 0f, 0f, w, weatherHpx, weather, d, style, withPanel = false)

        // 중앙: 초대형 한 줄 시계 HH:mm + 작은 :ss
        val clockTop = weatherHpx
        val clockH = m.clockH * d
        val dateH = m.dateH * d
        val sidePad = w * ClockPanelLayout.SIDE_PAD_FRAC
        val innerLeft = sidePad
        val innerRight = w - sidePad
        val innerW = (innerRight - innerLeft).coerceAtLeast(1f)

        val main = String.format(Locale.US, "%02d:%02d", max(hour, 0), max(minute, 0))
        val sec = String.format(Locale.US, ":%02d", max(second, 0))

        clockPaint.textSize = min(clockH * 0.80f, innerW / ClockPanelLayout.TOTAL_EM).coerceAtLeast(8f * d)
        // 실제 폰트 측정으로 폭 안에 꽉 차게 미세 조정 — 한 줄 유지(줄바꿈·잘림 없음)
        var guard = 0
        var mainW: Float
        var secW: Float
        var gap: Float
        while (true) {
            mainW = clockPaint.measureText(main)
            secPaint.textSize = clockPaint.textSize * ClockPanelLayout.SEC_SCALE
            secW = secPaint.measureText(sec)
            gap = clockPaint.textSize * ClockPanelLayout.SEC_GAP_EM
            if (mainW + gap + secW <= innerW || clockPaint.textSize <= 8f * d || guard++ > 80) break
            clockPaint.textSize *= 0.96f
        }
        val totalW = mainW + gap + secW
        val startX = innerLeft + (innerW - totalW) / 2f
        val cy = clockTop + clockH / 2f
        val baseMain = cy - (clockPaint.ascent() + clockPaint.descent()) / 2f
        canvas.drawText(main, startX, baseMain, clockPaint)
        canvas.drawText(sec, startX + mainW + gap, baseMain, secPaint)

        // 하단: 날짜 (12.31 목)
        if (dateText.isNotEmpty()) {
            datePaint.textSize = m.dateFontDp * d
            val dateCy = clockTop + clockH + dateH / 2f
            val dateBase = dateCy - (datePaint.ascent() + datePaint.descent()) / 2f
            canvas.drawText(dateText, w / 2f, dateBase, datePaint)
        }
    }
}

package com.dicle.widget.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.dicle.widget.data.GaugeMath
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.ThemePalette
import com.dicle.widget.data.WidgetSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Dicle 상황판 v5 디자인을 Bitmap 위에 직접 그린다.
 *  - 카드/신호등 4색 온도계 색: 🔴 <20%·손절! #991b1b/#f87171 · 🧡 20~39% #d9461a/#fda47a ·
 *    🟢 40~79%(평온) #166534/#4ade80 · 🩵 80%+·목표✓·돌파! #075985/#38bdf8 · ⚪ 미수신(대기) #131c2e/#273449
 *  - 게이지 바: 어두운 트랙 + 흰색 #f1f5f9 채움 + 25/50/75% 4등분 눈금(흰 바 위 어두운 컷)
 *    + 🔴/🟢/🩵 경계 틱 + 형광 노랑 #ffe600 핀 + 검정 1px 외곽선
 *  - v1.1 투명도: 위젯 외곽 배경(배경 투명도)과 카드 배경/테두리(카드 투명도)에만 Alpha 적용.
 *    텍스트·흰색 게이지 바·경계 틱·형광 노랑 핀은 항상 100% 불투명.
 *  - v1.1 초슬림: 카드 세로 간격을 압축해 글자 크기는 유지하면서 22종목 11줄이 1화면에 들어간다.
 * 모든 좌표는 dp 단위(단위 u = density * 카드 배율)로 계산해 글씨 잘림이 없다.
 */
object WidgetRenderer {

    private const val C_BG = 0xFF070c17.toInt()
    private const val C_WIDGET_LINE = 0xFF1d2c4b.toInt()
    private const val C_CARD_BG = 0xFF131c2e.toInt()
    private const val C_CARD_LINE = 0xFF273449.toInt()
    // 4색 온도계 카드 색은 levels.json theme(ThemePalette)에서 온다 — 기본값은 ThemePalette.DEFAULT
    private const val C_FILL = 0xFFf1f5f9.toInt()
    private const val C_PIN = 0xFFffe600.toInt()
    private const val C_PIN_OUTLINE = 0xFF05070d.toInt()
    private const val C_TICK_RED = 0xFFff4d5e.toInt()
    private const val C_TICK_GREEN = 0xFF2fd27a.toInt()
    private const val C_TICK_CYAN = 0xFF38bdf8.toInt()

    /** 위젯 외곽 배경 비트맵 최대 픽셀 수(RemoteViews 전송 크기 절약, 4바이트/px → ~0.8MB) */
    private const val BG_BITMAP_MAX_PIXELS = 200_000L

    private data class CardColors(val bg: Int, val border: Int, val colored: Boolean)

    private fun cardColors(style: String, p: ThemePalette = ThemePalette.DEFAULT): CardColors = when (style) {
        "red" -> CardColors(p.dangerBg, p.dangerBorder, true)
        "amber" -> CardColors(p.warnBg, p.warnBorder, true)
        "green" -> CardColors(p.calmBg, p.calmBorder, true)
        "cyan" -> CardColors(p.overBg, p.overBorder, true)
        else -> CardColors(C_CARD_BG, C_CARD_LINE, false)
    }

    /** 원래 색의 Alpha 에 투명도 배율(0..255)을 적용한다. */
    private fun withAlpha(color: Int, alpha: Int): Int {
        val a = (Color.alpha(color) * alpha.coerceIn(0, 255)) / 255
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private fun fclamp(v: Float, lo: Float, hi: Float): Float = if (v < lo) lo else if (v > hi) hi else v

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

    private fun fitText(text: String, p: Paint, maxW: Float): String {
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

    private fun pctColorOf(cls: String): Int = when (cls) {
        "c-stop" -> 0xFFff8a96.toInt()
        "c-mid" -> 0xFFffd75e.toInt()
        "c-good" -> 0xFF5ee592.toInt()
        "c-brk" -> 0xFF4fd8ff.toInt()
        "c-auto" -> 0xFFcfe0ff.toInt()
        "c-wait" -> 0xFF7f93b8.toInt()
        else -> 0xFFf1f5f9.toInt()
    }

    /* ====================== 날짜/시각 ====================== */

    fun formatUpdated(ms: Long): String {
        if (ms <= 0L) return "불러오는 중…"
        val age = System.currentTimeMillis() - ms
        val fmt = if (age > 24L * 3600_000L) {
            SimpleDateFormat("MM/dd HH:mm", Locale.KOREA)
        } else {
            SimpleDateFormat("HH:mm:ss", Locale.KOREA)
        }
        fmt.timeZone = TimeZone.getTimeZone("Asia/Seoul")
        return fmt.format(Date(ms))
    }

    fun isStale(savedAt: Long): Boolean =
        savedAt > 0L && System.currentTimeMillis() - savedAt > 30L * 60_000L

    fun updatedLabel(snapshot: Snapshot): String {
        if (snapshot.savedAt <= 0L) return "불러오는 중…"
        return "갱신 " + formatUpdated(snapshot.savedAt) + (if (isStale(snapshot.savedAt)) " ⚠" else "")
    }

    /* ====================== 게이지 바 ====================== */

    private fun drawBar(
        c: Canvas,
        left: Float,
        centerY: Float,
        width: Float,
        barH: Float,
        pos: Double,
        grid: FloatArray,
        ticks: List<Pair<Float, Int>>,
        onColored: Boolean,
        u: Float
    ) {
        if (width <= 0f) return
        val trackH = 7f * u
        val rad = trackH / 2f
        val top = centerY - trackH / 2f
        val right = left + width

        // 1) 어두운 트랙
        val trackColor = if (onColored) Color.argb(82, 0, 0, 0) else Color.argb(31, 255, 255, 255)
        fillRoundRect(c, left, top, right, top + trackH, rad, trackColor)

        // 2) 4등분 눈금선 (트랙 위: 밝은 반투명)
        val gridW = 1.7f * u
        val gridP = fillPaint(Color.argb(56, 255, 255, 255))      // rgba(255,255,255,.22)
        val gridP50 = fillPaint(Color.argb(115, 255, 255, 255))   // .45
        for (p in grid) {
            if (p < 0f || p > 100f) continue
            val gx = left + width * p / 100f
            val pnt = if (p == 50f) gridP50 else gridP
            c.drawRect(gx - gridW / 2f, top, gx + gridW / 2f, top + trackH, pnt)
        }

        // 3) 흰색 #f1f5f9 채움 바 (항상 100% 불투명)
        val posF = fclamp(GaugeMath.clamp(pos, 0.0, 100.0).toFloat(), 0f, 100f)
        val fillW = width * posF / 100f
        if (fillW > 0.6f) {
            fillRoundRect(c, left, top, left + fillW, top + trackH, rad, C_FILL)

            // 4) 흰 바 위 어두운 눈금 컷 (채움 영역에만 clip)
            val clip = Path()
            val rrf = RectF(left, top, left + fillW, top + trackH)
            val fillRad = min(rad, fillW / 2f)
            clip.addRoundRect(rrf, fillRad, fillRad, Path.Direction.CW)
            c.save()
            c.clipPath(clip)
            val cutP = fillPaint(Color.argb(102, 7, 12, 23))     // rgba(7,12,23,.40)
            val cutP50 = fillPaint(Color.argb(158, 7, 12, 23))   // .62
            for (p in grid) {
                if (p < 0f || p > 100f) continue
                val gx = left + width * p / 100f
                val pnt = if (p == 50f) cutP50 else cutP
                c.drawRect(gx - gridW / 2f, top, gx + gridW / 2f, top + trackH, pnt)
            }
            c.restore()
        }

        // 5) 🔴/🟢/🩵 경계 틱 (항상 100% 불투명)
        val tickW = 2f * u
        val tickH = min(barH, trackH + 5f * u)
        for ((pct, color) in ticks) {
            if (pct < 0f || pct > 100f) continue
            val tx = left + width * pct / 100f
            c.drawRoundRect(
                RectF(tx - tickW / 2f, centerY - tickH / 2f, tx + tickW / 2f, centerY + tickH / 2f),
                tickW / 2f, tickW / 2f, fillPaint(color)
            )
        }

        // 6) 형광 노랑 핀 + 검정 1px 외곽선 (항상 100% 불투명)
        val px = left + width * posF / 100f
        val pinW = 6.5f * u
        val pinH = barH
        val pl = px - pinW / 2f
        val pr = px + pinW / 2f
        val pt = centerY - pinH / 2f
        val pb = centerY + pinH / 2f
        fillRoundRect(c, pl, pt, pr, pb, 2f * u, C_PIN)
        strokeRoundRect(c, pl, pt, pr, pb, 2f * u, C_PIN_OUTLINE, 1.4f * u)
    }

    /* ====================== 종목 게이지 카드 ====================== */

    private fun drawGaugeCard(
        c: Canvas, x: Float, y: Float, w: Float, h: Float,
        gv: GaugeView, d: Float, style: WidgetSettings.State,
        palette: ThemePalette = ThemePalette.DEFAULT
    ) {
        if (w <= 1f || h <= 1f) return
        val cc = cardColors(gv.cellStyle, palette)
        val rad = 8f * d
        // 카드 배경·테두리에만 카드 투명도 적용 (텍스트·게이지 바는 항상 불투명)
        fillRoundRect(c, x, y, x + w, y + h, rad, withAlpha(cc.bg, style.cardAlpha))
        strokeRoundRect(c, x, y, x + w, y + h, rad, withAlpha(cc.border, style.cardAlpha), 1f * d)

        // v1.1 초슬림: 높이 기준을 58u → 46u 로 압축해 48dp 행에서도 글자 크기를 거의 유지.
        val s = fclamp(min(w / (150f * d), h / (46f * d)), 0.55f, 1.35f)
        val u = d * s
        val padX = 6f * u
        val contentH = 45f * u
        val top = y + max((h - contentH) / 2f, 1f * u)
        val r1Cy = top + 8f * u
        val r2Cy = top + 21.5f * u
        val barCy = top + 37f * u
        val barH = 14f * u
        val innerRight = x + w - padX

        val q = gv.quote
        val m = gv.model
        if (q == null || m == null) {
            val nameP = textPaint(if (cc.colored) Color.WHITE else 0xFFdbe7ff.toInt(), 12f * u, true, false)
            c.drawText(fitText(gv.name, nameP, w - 2f * padX), x + padX, baselineFor(r1Cy, nameP), nameP)
            val waitP = textPaint(if (cc.colored) Color.WHITE else 0xFF7f93b8.toInt(), 10f * u, true, false)
            c.drawText("불러오는 중…", x + padX, baselineFor(r2Cy, waitP), waitP)
            val trackP = fillPaint(if (cc.colored) Color.argb(82, 0, 0, 0) else Color.argb(31, 255, 255, 255))
            val bl = x + padX
            val br = x + w - padX
            c.drawRoundRect(RectF(bl, barCy - 3.5f * u, br, barCy + 3.5f * u), 3.5f * u, 3.5f * u, trackP)
            return
        }

        // 행 1: 종목명 + 태그 + 퍼센트 배지
        val badgeP = textPaint(
            if (cc.colored) Color.WHITE else pctColorOf(gv.pctClass),
            12f * u, true, true, Paint.Align.RIGHT
        )
        c.drawText(gv.badge, innerRight, baselineFor(r1Cy, badgeP), badgeP)
        val badgeW = badgeP.measureText(gv.badge)
        var nameRight = innerRight - badgeW - 4f * u

        if (gv.tag.isNotEmpty()) {
            val tagP = textPaint(if (cc.colored) Color.WHITE else 0xFF8fb4e6.toInt(), 8f * u, true, false)
            val tagW = tagP.measureText(gv.tag) + 4f * u
            val tagH = 11f * u
            val tagLeft = nameRight - tagW
            val tagTop = r1Cy - tagH / 2f
            if (cc.colored) {
                fillRoundRect(c, tagLeft, tagTop, tagLeft + tagW, tagTop + tagH, 3f * u, Color.argb(41, 255, 255, 255))
            }
            strokeRoundRect(
                c, tagLeft, tagTop, tagLeft + tagW, tagTop + tagH, 3f * u,
                if (cc.colored) Color.argb(184, 255, 255, 255) else 0xFF2c4a77.toInt(), 1f * u
            )
            c.drawText(gv.tag, tagLeft + 2f * u, baselineFor(r1Cy, tagP), tagP)
            nameRight = tagLeft - 3f * u
        }

        // 미국 프리/애프터마켓 실시간 배지 (PRE / AFT) — 타일 이름 옆 작은 알약
        if (gv.ext.isNotEmpty()) {
            val extP = textPaint(if (cc.colored) 0xFFe0f2fe.toInt() else 0xFF7dd3fc.toInt(), 7.5f * u, true, true)
            val extW = extP.measureText(gv.ext) + 4f * u
            val extH = 10.5f * u
            val extLeft = nameRight - extW
            val extTop = r1Cy - extH / 2f
            fillRoundRect(
                c, extLeft, extTop, extLeft + extW, extTop + extH, 3f * u,
                if (cc.colored) Color.argb(46, 56, 189, 248) else Color.argb(28, 56, 189, 248)
            )
            strokeRoundRect(
                c, extLeft, extTop, extLeft + extW, extTop + extH, 3f * u,
                if (cc.colored) Color.argb(200, 125, 211, 252) else 0xFF0ea5e9.toInt(), 1f * u
            )
            c.drawText(gv.ext, extLeft + 2f * u, baselineFor(r1Cy, extP), extP)
            nameRight = extLeft - 3f * u
        }

        val nameP = textPaint(if (cc.colored) Color.WHITE else 0xFFdbe7ff.toInt(), 12f * u, true, false)
        val nameMax = max(0f, nameRight - (x + padX))
        c.drawText(fitText(gv.name, nameP, nameMax), x + padX, baselineFor(r1Cy, nameP), nameP)

        // 행 2: 현재가 + 등락률
        val priceP = textPaint(if (cc.colored) Color.WHITE else 0xFFe6eeff.toInt(), 11f * u, true, true)
        c.drawText(GaugeMath.fmtPrice(q.price, gv.unit, gv.key), x + padX, baselineFor(r2Cy, priceP), priceP)

        val chg = GaugeMath.chg(q.pct, withSpace = true)
        val chgColor = when (chg.cls) {
            "up" -> if (cc.colored) 0xFFfef08a.toInt() else 0xFFff5b5b.toInt()
            "down" -> if (cc.colored) 0xFFe0f2fe.toInt() else 0xFF4f8cff.toInt()
            else -> if (cc.colored) Color.WHITE else 0xFF8fa3c8.toInt()
        }
        val chgP = textPaint(chgColor, 9.5f * u, true, true, Paint.Align.RIGHT)
        c.drawText(chg.text, innerRight, baselineFor(r2Cy, chgP), chgP)

        // 행 3: 게이지 바
        val barLeft = x + padX + 3f * u
        val barW = w - 2f * padX - 6f * u
        val grid = if (m.mode == "3color") floatArrayOf(20f, 40f, 60f) else floatArrayOf(25f, 50f, 75f)
        val ticks = ArrayList<Pair<Float, Int>>(3)
        m.stopPos?.let { ticks.add(it.toFloat() to C_TICK_RED) }
        // 100% 목표치 세로선 색은 levels.json theme.target_marker (기본 핫핑크 #f472b6)
        m.targetPos?.let { ticks.add(it.toFloat() to palette.targetMarker) }
        m.brkPos?.let { ticks.add(it.toFloat() to C_TICK_CYAN) }
        drawBar(c, barLeft, barCy, barW, barH, m.pos, grid, ticks, cc.colored, u)
    }

    /* ====================== 신호등 카드 ====================== */

    private fun drawSignalCard(
        c: Canvas, x: Float, y: Float, w: Float, h: Float,
        sv: SignalView, d: Float, style: WidgetSettings.State
    ) {
        if (w <= 1f || h <= 1f) return
        // 5단 신호등 색은 levels.json signals.bands / dvol_bands 에서 온 sv.bg · sv.border 를 그대로 쓴다
        val lit = sv.stateCls == "lit"
        val bgCol = if (lit) sv.bg else C_CARD_BG
        val borderCol = if (lit) sv.border else C_CARD_LINE
        val rad = 9f * d
        fillRoundRect(c, x, y, x + w, y + h, rad, withAlpha(bgCol, style.cardAlpha))
        strokeRoundRect(c, x, y, x + w, y + h, rad, withAlpha(borderCol, style.cardAlpha), 1f * d)

        // v1.1 초슬림: 신호등 42dp 높이에서도 값 글씨 크기를 유지하도록 세로 간격 압축 + 하단 안내줄
        val s = fclamp(min(w / (106f * d), h / (46f * d)), 0.55f, 1.35f)
        val u = d * s
        val padX = 5f * u
        val contentH = 46f * u
        val top = y + max((h - contentH) / 2f, 0f)
        val r1Cy = top + 5.5f * u
        val r2Cy = top + 18.5f * u
        val barCy = top + 32f * u
        val barH = 10.5f * u
        val subCy = top + 41.8f * u
        val innerRight = x + w - padX

        // 상단: 이름 + 5단 상태(이모지+라벨: 과방심·정상·경계초입·고경계·공포극단)
        val stateP = textPaint(if (lit) Color.WHITE else 0xFF8fa3c8.toInt(), 9f * u, true, false, Paint.Align.RIGHT)
        val stateMaxW = w * 0.62f
        val stateShown = fitText(sv.stateText, stateP, stateMaxW)
        c.drawText(stateShown, innerRight, baselineFor(r1Cy, stateP), stateP)
        val stW = stateP.measureText(stateShown)
        val nameP = textPaint(if (lit) Color.WHITE else 0xFFa9bdde.toInt(), 10f * u, true, false)
        val nameMax = max(0f, (innerRight - stW - 4f * u) - (x + padX))
        c.drawText(fitText(sv.label, nameP, nameMax), x + padX, baselineFor(r1Cy, nameP), nameP)

        // 중단: 원값(VIX 15.78 · VKOSPI 42.02 · BTC DVOL 60.23) + 등락률
        val valP = textPaint(0xFFf6f9ff.toInt(), 15f * u, true, true)
        c.drawText(sv.valueText, x + padX, baselineFor(r2Cy, valP), valP)
        if (sv.chgText.isNotEmpty()) {
            val chgColor = when (sv.chgCls) {
                "up" -> if (lit) 0xFFfef08a.toInt() else 0xFFff5b5b.toInt()
                "down" -> if (lit) 0xFFe0f2fe.toInt() else 0xFF4f8cff.toInt()
                else -> if (lit) Color.WHITE else 0xFF8fa3c8.toInt()
            }
            val chgP = textPaint(chgColor, 8.5f * u, true, true, Paint.Align.RIGHT)
            c.drawText(sv.chgText, innerRight, baselineFor(r2Cy, chgP), chgP)
        }

        // 하단: 공포 온도 게이지 바 — 구간 경계를 20/40/60/80% 에, 경계 틱은 다음 구간 테두리색
        val barLeft = x + padX + 3f * u
        val barW = w - 2f * padX - 6f * u
        val bands = sv.bands
        val n = bands.size.coerceAtLeast(2)
        val grid = FloatArray(n - 1) { (it + 1) * 100f / n }
        val ticks = ArrayList<Pair<Float, Int>>(n - 1)
        for (g in 0 until n - 1) ticks.add((g + 1) * 100f / n to bands[g + 1].border)
        drawBar(c, barLeft, barCy, barW, barH, sv.pos, grid, ticks, lit, u)

        // 맨 아래 안내줄: VKOSPI "보정 16.4 · HV20 38.54", 그 외 "15/20/24/29 경계"
        if (sv.subText.isNotEmpty()) {
            val subP = textPaint(
                if (lit) Color.argb(214, 255, 255, 255) else 0xFF7f93b8.toInt(),
                7f * u, false, true
            )
            c.drawText(fitText(sv.subText, subP, w - 2f * padX), x + padX, baselineFor(subCy, subP), subP)
        }
    }

    private fun signalAt(signals: List<SignalView>, i: Int): SignalView {
        return signals.getOrNull(i) ?: WidgetModels.emptySignalView(i)
    }

    private fun drawSignalsRow(
        c: Canvas, left: Float, top: Float, width: Float, height: Float,
        signals: List<SignalView>, d: Float, style: WidgetSettings.State
    ) {
        if (width <= 0f || height <= 0f) return
        val gap = 4f * d
        val cw = (width - 2f * gap) / 3f
        for (i in 0 until 3) {
            drawSignalCard(c, left + i * (cw + gap), top, cw, height, signalAt(signals, i), d, style)
        }
    }

    /* ====================== 위젯 배경 / 전체 렌더 ====================== */

    /**
     * 4×4 전광판의 위젯 외곽 배경(어두운 패널 + 1dp 테두리, 14dp 라운드)을 투명도에 맞춰 그린다.
     * 실제 위젯 픽셀 크기가 크면 BG_BITMAP_MAX_PIXELS 안으로 비율을 줄여 그리며,
     * ImageView(fitXY)가 원래 크기로 확대하므로 라운드·테두리 두께 비율은 dp 기준 그대로 유지된다.
     */
    fun renderBackgroundBitmap(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): Bitmap {
        val w0 = max(1, widthPx)
        val h0 = max(1, heightPx)
        val d0 = ctx.resources.displayMetrics.density
        val pixels = w0.toLong() * h0.toLong()
        val scale = if (pixels > BG_BITMAP_MAX_PIXELS) {
            sqrt(BG_BITMAP_MAX_PIXELS.toDouble() / pixels.toDouble()).toFloat()
        } else {
            1f
        }
        val w = max(1, (w0 * scale).toInt())
        val h = max(1, (h0 * scale).toInt())
        val d = d0 * scale
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rad = 14f * d
        fillRoundRect(c, 0f, 0f, w.toFloat(), h.toFloat(), rad, withAlpha(C_BG, style.bgAlpha))
        strokeRoundRect(c, 0f, 0f, w.toFloat(), h.toFloat(), rad, withAlpha(C_WIDGET_LINE, style.bgAlpha), 1f * d)
        return bmp
    }

    /** 4×4 전광판 상단: 3대 신호등 한 줄 (색·라벨은 signals 목록의 원격 5단 설정에서 옴) */
    fun renderSignalsBitmap(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        signals: List<SignalView>,
        style: WidgetSettings.State = WidgetSettings.load(ctx),
        palette: ThemePalette = ThemePalette.DEFAULT
    ): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(max(1, widthPx), max(1, heightPx), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawSignalsRow(c, 0f, 0f, widthPx.toFloat(), heightPx.toFloat(), signals, d, style)
        return bmp
    }

    /** 4×4 전광판 ListView 한 줄: 종목 카드 2개 (2열) */
    fun renderFullRow(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        pair: List<GaugeView?>,
        style: WidgetSettings.State = WidgetSettings.load(ctx),
        palette: ThemePalette = ThemePalette.DEFAULT
    ): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(max(1, widthPx), max(1, heightPx), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val gap = 4f * d
        val bottomGap = 3f * d
        val cardH = heightPx - bottomGap
        val cardW = (widthPx - gap) / 2f
        pair.getOrNull(0)?.let { drawGaugeCard(c, 0f, 0f, cardW, cardH, it, d, style, palette) }
        pair.getOrNull(1)?.let { drawGaugeCard(c, cardW + gap, 0f, cardW, cardH, it, d, style, palette) }
        return bmp
    }

    /**
     * 4×2 컴팩트 위젯 전체 (상단 헤더+3대 신호등, 핵심 4종목 2×2).
     * 위젯이 너무 낮게 줄어들면(가로:세로 > 1.92) 기본 비율로 먼저 그린 뒤 세로만 눌러 맞춰
     * 카드 안 글자가 겹치지 않게 한다.
     */
    fun renderCompact(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        snapshot: Snapshot,
        gaugeViews: List<GaugeView>,
        signals: List<SignalView>,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): Bitmap {
        val w = max(1, widthPx)
        val h = max(1, heightPx)
        val minH = (w * 0.52f).toInt()
        if (h < minH) {
            val core = drawCompactCore(ctx, w, minH, snapshot, gaugeViews, signals, style)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val filter = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
            c.drawBitmap(core, Rect(0, 0, w, minH), Rect(0, 0, w, h), filter)
            core.recycle()
            return out
        }
        return drawCompactCore(ctx, w, h, snapshot, gaugeViews, signals, style)
    }

    private fun drawCompactCore(
        ctx: Context,
        widthPx: Int,
        heightPx: Int,
        snapshot: Snapshot,
        gaugeViews: List<GaugeView>,
        signals: List<SignalView>,
        style: WidgetSettings.State
    ): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(max(1, widthPx), max(1, heightPx), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()

        // 배경 패널 (bg_widget 과 동일: #070c17 + 1dp #1d2c4b, 14dp 라운드) — 배경 투명도 적용
        fillRoundRect(c, 0f, 0f, w, h, 14f * d, withAlpha(C_BG, style.bgAlpha))
        strokeRoundRect(c, 0f, 0f, w, h, 14f * d, withAlpha(C_WIDGET_LINE, style.bgAlpha), 1f * d)

        val pad = 5f * d
        val base = fclamp(w / (330f * d), 0.80f, 1.25f)
        val headerH = 18f * d
        val headCy = pad + headerH / 2f

        // 초록 점 + 제목 (텍스트는 항상 100% 불투명)
        val dotR = 3.2f * d
        val dotCx = pad + dotR
        c.drawCircle(dotCx, headCy, dotR, fillPaint(C_TICK_GREEN))
        val titleP = textPaint(0xFFf2f7ff.toInt(), 12.5f * d, true, false)
        c.drawText("Dicle 상황판", dotCx + dotR + 4f * d, baselineFor(headCy, titleP), titleP)

        // 마지막 갱신 시각 (우상단 네이티브 [↻] 버튼 자리는 비워 둔다)
        val refreshReserve = 36f * d
        val stale = isStale(snapshot.savedAt)
        val timeP = textPaint(if (stale) 0xFFff9d6b.toInt() else 0xFF93a9cf.toInt(), 10f * d, true, true, Paint.Align.RIGHT)
        val timeText = if (snapshot.savedAt > 0L) {
            formatUpdated(snapshot.savedAt) + (if (stale) " ⚠" else "")
        } else {
            "불러오는 중…"
        }
        c.drawText(timeText, w - pad - refreshReserve, baselineFor(headCy, timeP), timeP)

        // 3대 신호등 1줄 (v1.1 슬림: 42dp)
        val sigTop = pad + headerH + 2f * d
        val sigH = 42f * d * base
        val sigLeft = pad
        val sigW = w - 2f * pad
        drawSignalsRow(c, sigLeft, sigTop, sigW, sigH, signals, d, style)

        // 핵심 4종목 2×2
        val picked = WidgetModels.selectCompact(gaugeViews)
        val palette = snapshot.levels.theme
        val gap = 3f * d
        val gridTop = sigTop + sigH + 3f * d
        val gridBottom = h - pad
        val rowH = (gridBottom - gridTop - gap) / 2f
        val colW = (w - 2f * pad - gap) / 2f
        for (i in 0 until 4) {
            val col = i % 2
            val row = i / 2
            val cx = pad + col * (colW + gap)
            val cy = gridTop + row * (rowH + gap)
            val gv = picked.getOrNull(i)
            if (gv != null) {
                drawGaugeCard(c, cx, cy, colW, rowH, gv, d, style, palette)
            } else {
                fillRoundRect(c, cx, cy, cx + colW, cy + rowH, 8f * d, withAlpha(C_CARD_BG, style.cardAlpha))
                strokeRoundRect(c, cx, cy, cx + colW, cy + rowH, 8f * d, withAlpha(C_CARD_LINE, style.cardAlpha), 1f * d)
            }
        }
        return bmp
    }
}

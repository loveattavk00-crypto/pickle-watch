package com.dicle.widget

import com.dicle.widget.data.GaugeMath
import com.dicle.widget.data.Levels
import com.dicle.widget.data.Quote
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.ThemePalette
import com.dicle.widget.data.WatchItem
import com.dicle.widget.data.WidgetSettings
import com.dicle.widget.widget.GaugeView
import com.dicle.widget.widget.WidgetModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GaugeMathTest {

    private val levels = Levels(mapOf("UPBIT_AVAX" to 8500.0))

    @Test
    fun fearPosMatchesV5() {
        val vix = GaugeMath.SIGNALS[0]
        assertEquals(0.0, GaugeMath.fearPos(10.0, vix), 0.001)
        assertEquals(50.0, GaugeMath.fearPos(20.0, vix), 0.001)
        assertEquals(80.0, GaugeMath.fearPos(30.0, vix), 0.001)
        assertEquals(100.0, GaugeMath.fearPos(45.0, vix), 0.001)
    }

    @Test
    fun gaugeThreeColorExpandsAboveTarget() {
        val item = WatchItem("X", "테스트", target = 200.0, stop = 100.0)
        val q = Quote(price = 175.0, pct = 1.0)
        val m = GaugeMath.computeGauge(item, q, Levels())
        assertEquals("target", m.mode)
        assertEquals(75.0, m.pct, 0.001)
        assertEquals(75.0, m.pos, 0.001)

        val item2 = WatchItem("X", "테스트", target = 200.0, stop = 100.0)
        val q2 = Quote(price = 225.0, pct = 1.0)
        val m2 = GaugeMath.computeGauge(item2, q2, Levels(mapOf("X" to 250.0)))
        assertEquals("3color", m2.mode)
        assertEquals(125.0, m2.pct, 0.001)
        assertEquals(90.0, m2.pos, 0.001) // 80 + 20 * (125-100)/(150-100)
        assertEquals(80.0, m2.targetPos!!, 0.001)
        assertEquals(100.0, m2.brkPos!!, 0.001)
    }

    @Test
    fun gaugeBreakStopOnlyAndAuto() {
        val breakItem = WatchItem("KOSPI", "코스피", stop = 4870.0)
        val q = Quote(price = 5100.0, prev = 5050.0, pct = 0.99)
        val mb = GaugeMath.computeGauge(breakItem, q, Levels(mapOf("KOSPI" to 5350.0)))
        assertEquals("break", mb.mode)
        assertEquals((5100.0 - 4870.0) / (5350.0 - 4870.0) * 100.0, mb.pct, 0.001)
        assertEquals(100.0, mb.brkPos!!, 0.001)

        val twoR = WatchItem("ANT", "앤트로픽", stop = 120.0)
        val m2 = GaugeMath.computeGauge(twoR, Quote(price = 140.0), Levels())
        assertEquals("2r", m2.mode)
        assertEquals(50.0, m2.pos, 0.001) // upper = 120 + 2*20 = 160

        val auto = WatchItem("EXC", "엑셀론")
        val m3 = GaugeMath.computeGauge(
            auto,
            Quote(price = 100.0, prev = 100.0, high = 105.0, low = 95.0),
            Levels()
        )
        assertEquals("auto", m3.mode)
        assertEquals("당일", m3.autoLabel)
        assertEquals(50.0, m3.pos, 0.001)
    }

    @Test
    fun priceAndChangeFormatting() {
        assertEquals("$123.45", GaugeMath.fmtPrice(123.45, "$", "NVDA"))
        assertEquals("1,234원", GaugeMath.fmtPrice(1234.0, "원", "SAMSUNG"))
        assertEquals("6,800만원", GaugeMath.fmtPrice(68_000_000.0, "원", "UPBIT_BTC"))
        assertEquals("1,450.50원", GaugeMath.fmtPrice(1450.5, "원", "USDKRW"))
        assertEquals("4.523%", GaugeMath.fmtPrice(4.5234, "%", "TNX"))

        val up = GaugeMath.chg(1.234)
        assertEquals("▲ 1.23%", up.text)
        assertEquals("up", up.cls)
        val down = GaugeMath.chg(-0.5, withSpace = false)
        assertEquals("▼0.50%", down.text)
        assertEquals("down", down.cls)
        assertEquals("─", GaugeMath.chg(null).text)
    }

    @Test
    fun fourColorThermometerLightsEveryStockIncludingAutoAnd2R() {
        val wl = listOf(
            WatchItem("CHEIL", "제일기획", unit = "원"),
            WatchItem("KBFG", "KB금융", unit = "원"),
            WatchItem("MACQUARIE", "맥쿼리인프라", unit = "원"),
            WatchItem("ANT", "앤트로픽", unit = "$", stop = 120.0),
            WatchItem("X2R", "투알", unit = "$", stop = 100.0),
            WatchItem("TGT", "목표종목", unit = "$", stop = 100.0, target = 200.0),
            WatchItem("BRK", "돌파종목", unit = "$", stop = 28.0, target = 34.0)
        )
        val quotes = mapOf(
            "CHEIL" to Quote(price = 100.5, prev = 100.0, high = 110.0, low = 100.0),
            "KBFG" to Quote(price = 105.0, prev = 100.0, high = 110.0, low = 100.0),
            "MACQUARIE" to Quote(price = 109.5, prev = 100.0, high = 110.0, low = 100.0),
            "ANT" to Quote(price = 140.0),
            "X2R" to Quote(price = 95.0),
            "TGT" to Quote(price = 200.0),
            "BRK" to Quote(price = 35.0)
        )
        val views = WidgetModels.buildGaugeViews(
            Snapshot(wl, Levels(mapOf("BRK" to 35.0)), quotes, 1L)
        ).associateBy { it.key }

        val cheil = views.getValue("CHEIL")
        assertEquals("자동", cheil.tag)
        assertEquals("red", cheil.cellStyle) // 5% → 🔴 (자동 하단은 '손절!' 대신 숫자 %)
        assertEquals("5%", cheil.badge)

        assertEquals("green", views.getValue("KBFG").cellStyle) // 50% → 🟢 평온
        assertEquals("cyan", views.getValue("MACQUARIE").cellStyle) // 95% → 🩵 목표·과열

        val ant = views.getValue("ANT")
        assertEquals("2R", ant.tag)
        assertEquals("green", ant.cellStyle) // 50% → 🟢

        val x2r = views.getValue("X2R")
        assertEquals("red", x2r.cellStyle)
        assertEquals("손절!", x2r.badge) // 2R 은 실제 손절가 이탈

        val tgt = views.getValue("TGT")
        assertEquals("목표✓", tgt.badge)
        assertEquals("cyan", tgt.cellStyle)

        val brk = views.getValue("BRK")
        assertEquals("돌파!", brk.badge)
        assertEquals("cyan", brk.cellStyle)
    }

    @Test
    fun themeThresholdsAndLightAutoAreRespected() {
        // parseHex: 잘못된 값은 기본값 폴백
        assertEquals(0xFF991b1b.toInt(), ThemePalette.parseHex("#991b1b", 0x123456))
        assertEquals(0xFF991b1b.toInt(), ThemePalette.parseHex("#991B1B", 0x123456))
        assertEquals(0x123456, ThemePalette.parseHex("991b1b", 0x123456))
        assertEquals(0x123456, ThemePalette.parseHex("#zzzzzz", 0x123456))
        assertEquals(0x123456, ThemePalette.parseHex(null, 0x123456))

        val wl = listOf(
            WatchItem("A", "자동A", unit = "$"),
            WatchItem("B", "자동B", unit = "$")
        )
        val quotes = mapOf(
            "A" to Quote(price = 103.0, prev = 100.0, high = 110.0, low = 100.0), // 30%
            "B" to Quote(price = 105.0, prev = 100.0, high = 110.0, low = 100.0)  // 50%
        )
        val custom = ThemePalette(dangerPct = 35, warnPct = 45, calmPct = 90, lightAuto = true)
        val v1 = WidgetModels.buildGaugeViews(Snapshot(wl, Levels(theme = custom), quotes, 1L)).associateBy { it.key }
        assertEquals("red", v1.getValue("A").cellStyle)   // 30% < 35 → red
        assertEquals("green", v1.getValue("B").cellStyle) // 45~89 → green

        val dark = ThemePalette(lightAuto = false)
        val v2 = WidgetModels.buildGaugeViews(Snapshot(wl, Levels(theme = dark), quotes, 1L)).associateBy { it.key }
        assertEquals("", v2.getValue("A").cellStyle) // light_auto=false → 자동 중립(불 끔)
        assertEquals("자동", v2.getValue("A").tag)
    }

    @Test
    fun compactSelectsRiskAndNearTargetFirst() {
        fun view(key: String, order: Int, pct: Double, style: String, tag: String = ""): GaugeView {
            val m = GaugeMath.computeGauge(
                WatchItem(key, key, target = 100.0, stop = 0.0),
                Quote(price = 50.0), Levels()
            ).copy(pct = pct, pos = 50.0)
            return GaugeView(key, key, "", order, Quote(price = 50.0), m, "50%", "c-neutral", style, tag, 50)
        }
        val list = listOf(
            view("AUTO", 0, 50.0, "green", "자동"),
            view("CALM", 1, 55.0, "green"),
            view("NEAR", 2, 85.0, "cyan"),
            view("WARN", 3, 30.0, "amber"),
            view("STOP", 4, 10.0, "red"),
            view("BREAK", 5, 110.0, "cyan")
        )
        val picked = WidgetModels.selectCompact(list)
        assertEquals(listOf("STOP", "WARN", "BREAK", "NEAR"), picked.map { it.key })
    }

    @Test
    fun signalViewsReflectThresholds() {
        val snap = Snapshot(
            watchlist = emptyList(),
            levels = Levels(),
            quotes = mapOf(
                "VIX" to Quote(price = 32.0, pct = 5.0),
                "VKOSPI" to Quote(price = 25.0, pct = -1.0),
                "BTC_DVOL" to Quote(price = 60.0, pct = 2.0)
            ),
            savedAt = 1L
        )
        val s = WidgetModels.buildSignalViews(snap)
        assertEquals("red", s[0].stateCls)
        assertEquals("경계", s[0].stateText)
        assertEquals("green", s[1].stateCls)
        assertEquals("yellow", s[2].stateCls)
        assertTrue(s[0].pos > 80.0)
    }

    @Test
    fun widgetSettingsTransparencyToAlpha() {
        // 0% = 불투명(255), 100% = 완전 투명(0), 5% 단위
        assertEquals(255, WidgetSettings.alphaFor(0))
        assertEquals(230, WidgetSettings.alphaFor(10))
        assertEquals(128, WidgetSettings.alphaFor(50))
        assertEquals(0, WidgetSettings.alphaFor(100))
        assertEquals(255, WidgetSettings.alphaFor(-10))
        assertEquals(0, WidgetSettings.alphaFor(150))
        val def = WidgetSettings.State()
        assertEquals(WidgetSettings.TOUCH_NONE, def.cardTouchAction)
        assertEquals(255, def.bgAlpha)
        assertEquals(255, def.cardAlpha)
        val half = WidgetSettings.State(cardTouchAction = WidgetSettings.TOUCH_REFRESH, bgTransparency = 30, cardTransparency = 50)
        assertEquals(WidgetSettings.TOUCH_REFRESH, half.cardTouchAction)
        assertEquals(179, half.bgAlpha)   // round(255*0.70) = 179
        assertEquals(128, half.cardAlpha)
    }
}

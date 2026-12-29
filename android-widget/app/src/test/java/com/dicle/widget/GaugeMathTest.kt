package com.dicle.widget

import com.dicle.widget.data.GaugeMath
import com.dicle.widget.data.Levels
import com.dicle.widget.data.Quote
import com.dicle.widget.data.QuoteFetcher
import com.dicle.widget.data.SignalBand
import com.dicle.widget.data.SignalConfig
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.ThemePalette
import com.dicle.widget.data.WatchItem
import com.dicle.widget.data.WidgetSettings
import com.dicle.widget.widget.GaugeView
import com.dicle.widget.widget.WidgetModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

class GaugeMathTest {

    private val levels = Levels(mapOf("UPBIT_AVAX" to 8500.0))

    /* ====================== 3대 신호등 (5단 원격 구간 · VKOSPI HV20 보정) ====================== */

    @Test
    fun signalBandsAndPosMatchWeb() {
        val cfg = SignalConfig.DEFAULT
        val vix = GaugeMath.SIGNALS[0]
        val bands = GaugeMath.bandsFor(vix, cfg)

        // VIX 15.78 → 정상(15 < 15.78 ≤ 20) 구간
        assertEquals(1, GaugeMath.bandIndex(15.78, bands))
        assertEquals(0, GaugeMath.bandIndex(15.0, bands))  // 15 이하 → 과방심
        assertEquals(2, GaugeMath.bandIndex(24.0, bands))  // 24 → 경계초입
        assertEquals(3, GaugeMath.bandIndex(29.0, bands))  // 29 → 고경계
        assertEquals(4, GaugeMath.bandIndex(29.01, bands)) // 29 초과 → 공포극단

        // 경계 15 / 20 / 24 / 29 → 게이지 20 / 40 / 60 / 80%, 양 끝 10·40 → 0·100%
        assertEquals(0.0, GaugeMath.sigPos(10.0, vix, bands), 0.001)
        assertEquals(20.0, GaugeMath.sigPos(15.0, vix, bands), 0.001)
        assertEquals(40.0, GaugeMath.sigPos(20.0, vix, bands), 0.001)
        assertEquals(60.0, GaugeMath.sigPos(24.0, vix, bands), 0.001)
        assertEquals(80.0, GaugeMath.sigPos(29.0, vix, bands), 0.001)
        assertEquals(100.0, GaugeMath.sigPos(40.0, vix, bands), 0.001)
        assertEquals(0.0, GaugeMath.sigPos(5.0, vix, bands), 0.001)

        // VKOSPI 보정: 42.02 / 38.54(fallback) * 15 = 16.35 → 정상
        val vk = GaugeMath.SIGNALS[1]
        val adj = GaugeMath.vkospiAdjusted(42.02, null, cfg)
        assertEquals(16.35, adj, 0.01)
        assertEquals(1, GaugeMath.bandIndex(adj, GaugeMath.bandsFor(vk, cfg)))

        // BTC DVOL 60.23 → 경계초입(60 초과 68 이하)
        val dvol = GaugeMath.SIGNALS[2]
        val dvolBands = GaugeMath.bandsFor(dvol, cfg)
        assertEquals(2, GaugeMath.bandIndex(60.23, dvolBands))
        assertEquals(45.0, dvolBands[0].max, 0.001)
        assertEquals(40.0 + 20.0 * (60.23 - 60.0) / 8.0, GaugeMath.sigPos(60.23, dvol, dvolBands), 0.001)
    }

    @Test
    fun signalViewsFiveBandMatchWeb() {
        val snap = Snapshot(
            watchlist = emptyList(),
            levels = Levels(),
            quotes = mapOf(
                "VIX" to Quote(price = 15.78, pct = 2.4),
                "VKOSPI" to Quote(price = 42.02, pct = 1.2),
                "BTC_DVOL" to Quote(price = 60.23, pct = -1.5)
            ),
            savedAt = 1L,
            hv20 = null
        )
        val s = WidgetModels.buildSignalViews(snap)

        // VIX 15.78 → 🟢 정상
        assertEquals("VIX", s[0].label)
        assertEquals("🟢 정상", s[0].stateText)
        assertEquals("15.78", s[0].valueText)
        assertEquals(0xFF166534.toInt(), s[0].bg)
        assertEquals(0xFF4ade80.toInt(), s[0].border)

        // VKOSPI 42.02 (보정 16.4) → 🟢 정상 · 원값 표시 + 하단 보정 병기
        assertEquals("VKOSPI", s[1].label)
        assertEquals("🟢 정상", s[1].stateText)
        assertEquals("42.02", s[1].valueText)
        assertEquals("보정 16.4 · HV20 38.54", s[1].subText)
        assertEquals(0xFF166534.toInt(), s[1].bg)

        // BTC DVOL 60.23 → 🟡 경계초입
        assertEquals("BTC DVOL", s[2].label)
        assertEquals("🟡 경계초입", s[2].stateText)
        assertEquals("60.23", s[2].valueText)
        assertEquals(0xFF854d0e.toInt(), s[2].bg)
        assertEquals(0xFFfacc15.toInt(), s[2].border)
    }

    @Test
    fun vkospiAdjustedUsesLiveHv20AndRespectsSwitch() {
        // HV20 50 이면 42.02 / 50 * 15 = 12.61 → 🟣 과방심
        val snap = Snapshot(
            watchlist = emptyList(),
            levels = Levels(),
            quotes = mapOf("VKOSPI" to Quote(price = 42.02, pct = 1.2)),
            savedAt = 1L,
            hv20 = 50.0
        )
        val s = WidgetModels.buildSignalViews(snap)[1]
        assertEquals("🟣 과방심", s.stateText)
        assertEquals("보정 12.6 · HV20 50.00", s.subText)

        // vkospi_hv20_norm=false → 원값 42.02 로 판정 (29 초과 → 🔴 공포극단)
        val off = Levels(signals = SignalConfig(vkospiHv20Norm = false))
        val s2 = WidgetModels.buildSignalViews(
            Snapshot(emptyList(), off, mapOf("VKOSPI" to Quote(price = 42.02)), 1L, 50.0)
        )[1]
        assertEquals("🔴 공포극단", s2.stateText)
        assertEquals("15/20/24/29 경계", s2.subText)
    }

    @Test
    fun customSignalBandsAreRespected() {
        val customBands = listOf(
            SignalBand(12.0, "저", "A", 0xFF111111.toInt(), 0xFF222222.toInt()),
            SignalBand(20.0, "중", "B", 0xFF333333.toInt(), 0xFF444444.toInt()),
            SignalBand(999.0, "고", "C", 0xFF555555.toInt(), 0xFF666666.toInt())
        )
        val spec = GaugeMath.SIGNALS[0]
        // 3구간: 경계 12·20 이 33.3%·66.7%
        assertEquals(100.0 / 3.0, GaugeMath.sigPos(12.0, spec, customBands), 0.01)
        assertEquals(200.0 / 3.0, GaugeMath.sigPos(20.0, spec, customBands), 0.01)

        val cfg = SignalConfig(bands = customBands)
        val snap = Snapshot(
            emptyList(), Levels(signals = cfg),
            mapOf("VIX" to Quote(price = 20.0, pct = 1.0)), 1L
        )
        val v = WidgetModels.buildSignalViews(snap)[0]
        assertEquals("B 중", v.stateText)
        assertEquals(0xFF333333.toInt(), v.bg)
        assertEquals(0xFF444444.toInt(), v.border)
        assertEquals(200.0 / 3.0, v.pos, 0.01)
    }

    @Test
    fun hv20ComputationMatchesWeb() {
        // Yahoo ^KS11 일봉 최근 21개 종가 (2026-12-29 조회) → 웹 계산과 동일 38.54
        val closes = listOf(
            5221.17, 5284.58, 5348.86, 5518.27, 5241.55, 5223.94, 5328.41,
            5260.88, 5351.09, 5064.32, 5131.24, 5010.04, 5039.69, 5153.66,
            5150.48, 5290.34, 5173.41, 5223.44, 5246.43, 5139.09, 5238.44
        )
        assertEquals(38.54, GaugeMath.computeHv20(closes)!!, 0.01)
        assertNull(GaugeMath.computeHv20(closes.take(20)))     // 21개 미만
        assertNull(GaugeMath.computeHv20(List(21) { 100.0 })) // 변동 없음 → 0
    }

    @Test
    fun signalViewsHandleMissingQuotesAsGray() {
        val s = WidgetModels.buildSignalViews(Snapshot(emptyList(), Levels(), emptyMap(), 1L))
        assertEquals(3, s.size)
        for (v in s) {
            assertEquals("gray", v.stateCls)
            assertEquals("대기", v.stateText)
            assertEquals("–", v.valueText)
            assertEquals(0.0, v.pos, 0.001)
        }
        assertEquals("보정 – · HV20 38.54", s[1].subText)
        assertEquals("15/20/24/29 경계", s[0].subText)
    }

    /* ====================== 원격 tile_exclude · 동적 코인 · 프리/애프터 ====================== */

    @Test
    fun tileExcludeRemovesDuplicateTilesByRemoteKey() {
        val wl = listOf(
            WatchItem("VIX", "미국 VIX"),
            WatchItem("NVDA", "엔비디아", unit = "$", stop = 100.0, target = 200.0),
            WatchItem("VKOSPI", "VKOSPI"),
            WatchItem("UPBIT_XRP", "리플 (업비트)", source = "upbit", symbol = "KRW-XRP", unit = "원", stop = 930.0, target = 1125.0)
        )
        val quotes = mapOf(
            "VIX" to Quote(price = 15.78),
            "NVDA" to Quote(price = 150.0),
            "VKOSPI" to Quote(price = 42.0),
            "UPBIT_XRP" to Quote(price = 1025.0)
        )
        // 기본 tile_exclude = VIX·VKOSPI → 하단 타일에서 제외
        val def = WidgetModels.buildGaugeViews(Snapshot(wl, Levels(), quotes, 1L)).map { it.key }
        assertEquals(listOf("NVDA", "UPBIT_XRP"), def)

        // 원격 tile_exclude 를 바꾸면 그 키만 제외되고 VIX 가 다시 나타난다
        val custom = WidgetModels.buildGaugeViews(
            Snapshot(wl, Levels(tileExclude = setOf("NVDA")), quotes, 1L)
        ).map { it.key }
        assertEquals(listOf("VIX", "VKOSPI", "UPBIT_XRP"), custom)

        // 빈 배열이면 아무것도 제외하지 않는다
        val none = WidgetModels.buildGaugeViews(
            Snapshot(wl, Levels(tileExclude = emptySet()), quotes, 1L)
        ).map { it.key }
        assertEquals(4, none.size)
    }

    @Test
    fun upbitMarketsAreCollectedDynamicallyFromWatchlist() {
        val wl = listOf(
            WatchItem("NVDA", "엔비디아", source = "yahoo", symbol = "NVDA"),
            WatchItem("UPBIT_BTC", "비트코인 (업비트)", source = "upbit", symbol = "KRW-BTC"),
            WatchItem("UPBIT_AVAX", "아발란체 (업비트)", source = "upbit", symbol = "KRW-AVAX"),
            WatchItem("UPBIT_XRP", "리플 (업비트)", source = "upbit", symbol = "KRW-XRP"),
            WatchItem("UPBIT_XRP_DUP", "중복", source = "upbit", symbol = "krw-xrp")
        )
        assertEquals(listOf("KRW-BTC", "KRW-AVAX", "KRW-XRP"), QuoteFetcher.upbitMarkets(wl))
        assertEquals("XRP_KRW", QuoteFetcher.bithumbMarket("KRW-XRP"))
        assertEquals("BTC_KRW", QuoteFetcher.bithumbMarket("KRW-BTC"))
        assertEquals("AVAX_KRW", QuoteFetcher.bithumbMarket("KRW-AVAX"))
        assertNull(QuoteFetcher.bithumbMarket("XRP"))
        assertNull(QuoteFetcher.bithumbMarket(""))
    }

    @Test
    fun extendedMarketSessionDetection() {
        assertEquals("PRE", QuoteFetcher.extSession("PRE_MKT", "PRE_MKT", "4:21 AM EST"))
        assertEquals("AFT", QuoteFetcher.extSession("AFT_MKT", "", "4:05 PM EST"))
        assertEquals("AFT", QuoteFetcher.extSession("POST_MKT", "", ""))
        assertEquals("", QuoteFetcher.extSession("REG_MKT", "", "4:21 AM EST"))
        assertEquals("", QuoteFetcher.extSession("REG_MKT", "REG_MKT", "4:21 PM EST"))
        // 상태 문자열이 비어 계열이면 last_timedate AM/PM 폴백
        assertEquals("PRE", QuoteFetcher.extSession("", "", "4:21 AM EST"))
        assertEquals("AFT", QuoteFetcher.extSession("", "", "4:21 PM EST"))
        assertEquals("", QuoteFetcher.extSession("", "", ""))
    }

    @Test
    fun cnbcTimeParsing() {
        val expected = OffsetDateTime.parse("2026-12-29T09:21:18Z").toEpochSecond()
        assertEquals(expected, QuoteFetcher.parseCnbcTime("2026-12-29T04:21:18.722-0500")!!)
        val dateOnly = LocalDate.parse("2026-12-29").atTime(14, 0).toEpochSecond(ZoneOffset.UTC)
        assertEquals(dateOnly, QuoteFetcher.parseCnbcTime("2026-12-29")!!)
        assertNull(QuoteFetcher.parseCnbcTime(null))
        assertNull(QuoteFetcher.parseCnbcTime(""))
    }

    @Test
    fun targetMarkerColorDefaultsToHotPink() {
        assertEquals(0xFFf472b6.toInt(), ThemePalette().targetMarker)
        assertEquals(0xFFf472b6.toInt(), ThemePalette.DEFAULT.targetMarker)
        val custom = ThemePalette().copy(
            targetMarker = ThemePalette.parseHex("#22d3ee", ThemePalette.DEFAULT.targetMarker)
        )
        assertEquals(0xFF22d3ee.toInt(), custom.targetMarker)
    }

    /* ====================== 게이지 계산 ====================== */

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
    fun extendedMarketBadgeIsCarriedToGaugeView() {
        val wl = listOf(
            WatchItem("IONQ", "아이온큐 (IONQ)", unit = "$", stop = 28.0, target = 34.0),
            WatchItem("NVDA", "엔비디아 (NVDA)", unit = "$", stop = 121.0, target = 164.0)
        )
        val quotes = mapOf(
            "IONQ" to Quote(price = 31.34, prev = 29.57, pct = 5.98, ext = "PRE"),
            "NVDA" to Quote(price = 142.15, prev = 141.85, pct = 0.21, ext = "AFT")
        )
        val views = WidgetModels.buildGaugeViews(Snapshot(wl, Levels(), quotes, 1L)).associateBy { it.key }
        assertEquals("PRE", views.getValue("IONQ").ext)
        assertEquals("AFT", views.getValue("NVDA").ext)

        // 배지가 아니면 빈 문자열
        val plain = WidgetModels.buildGaugeViews(
            Snapshot(wl, Levels(), mapOf("IONQ" to Quote(price = 31.34, prev = 29.57, pct = 5.98)), 1L)
        ).associateBy { it.key }
        assertEquals("", plain.getValue("IONQ").ext)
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
        assertEquals("lit", s[0].stateCls)
        assertEquals("🔴 공포극단", s[0].stateText)          // 32 > 29
        assertEquals("🟣 과방심", s[1].stateText)            // 보정 25/38.54*15 = 9.73 ≤ 15
        assertEquals("🟢 정상", s[2].stateText)              // 60 ≤ 60
        assertTrue(s[0].pos > 80.0)                          // 29~40 구간 → 80% 초과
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

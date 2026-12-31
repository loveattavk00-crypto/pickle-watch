package com.dicle.widget

import com.dicle.widget.data.Levels
import com.dicle.widget.data.Quote
import com.dicle.widget.data.QuoteFetcher
import com.dicle.widget.data.SignalConfig
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.SparkSeries
import com.dicle.widget.widget.DashboardLayout
import com.dicle.widget.widget.DashboardRenderer
import com.dicle.widget.widget.WidgetModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.4 대시보드(시계·날씨·스파크라인·3색·뉴스) 순수 로직 검증 */
class DashboardV14Test {

    /* ====================== 스파크라인 (Yahoo 1d/5m) ====================== */

    @Test
    fun downsampleKeepsEndpointsAndCap() {
        val pts = (1..200).map { it.toDouble() }
        val d = QuoteFetcher.downsample(pts, 64)
        assertEquals(64, d.size)
        assertEquals(1.0, d.first(), 0.0)
        assertEquals(200.0, d.last(), 0.0)
        // 짧은 배열은 그대로
        assertEquals(listOf(1.0, 2.0, 3.0), QuoteFetcher.downsample(listOf(1.0, 2.0, 3.0), 64))
    }

    @Test
    fun sparkSymbolsAreIndices4AndStocks2() {
        val keys = QuoteFetcher.SPARKS.map { it.key }
        assertEquals(listOf("KOSPI", "NASDAQ", "SP500", "VIX", "SAMSUNG", "ANT"), keys)
        assertEquals("^KS11", QuoteFetcher.SPARKS[0].symbol)
        assertEquals("^IXIC", QuoteFetcher.SPARKS[1].symbol)
        assertEquals("^GSPC", QuoteFetcher.SPARKS[2].symbol)
        assertEquals("005930.KS", QuoteFetcher.SPARKS[4].symbol)
        assertEquals("ANT", QuoteFetcher.SPARKS[5].symbol)
    }

    /* ====================== 날씨 (Open-Meteo) ====================== */

    @Test
    fun weatherLabelsEmojiAndPmGrades() {
        assertEquals("맑음", DashboardRenderer.weatherLabel(0))
        assertEquals("눈", DashboardRenderer.weatherLabel(73))
        assertEquals("뇌우", DashboardRenderer.weatherLabel(95))
        assertEquals("", DashboardRenderer.weatherLabel(-1))
        assertEquals("☀️", DashboardRenderer.weatherEmoji(0))
        assertEquals("🌨️", DashboardRenderer.weatherEmoji(75))
        assertEquals("좋음", DashboardRenderer.pmGrade10(30))
        assertEquals("보통", DashboardRenderer.pmGrade10(52))
        assertEquals("나쁨", DashboardRenderer.pmGrade10(120))
        assertEquals("매우나쁨", DashboardRenderer.pmGrade10(151))
        assertEquals("보통", DashboardRenderer.pmGrade25(35))
        assertEquals("나쁨", DashboardRenderer.pmGrade25(36))
    }

    /* ====================== 뉴스 (연합뉴스 RSS) ====================== */

    @Test
    fun parseRssReadsCdataTitleLinkAndDate() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>연합뉴스</title>
            <item>
              <title><![CDATA[맥쿼리인프라, 잠실 스포츠·MICE 사업에 8천억원 투자 약정]]></title>
              <link>https://www.yna.co.kr/view/AKR20261230180200008</link>
              <pubDate>Wed, 30 Dec 2026 18:02:00 +0900</pubDate>
            </item>
            <item>
              <title>코스피 &amp; 환율 &lt;속보&gt;</title>
              <link>https://www.yna.co.kr/view/AKR20261230000001</link>
            </item>
            <item>
              <title>링크 없음</title>
            </item>
            </channel></rss>
        """.trimIndent()
        val list = QuoteFetcher.parseRss(xml, 8)
        assertEquals(2, list.size)
        assertEquals("맥쿼리인프라, 잠실 스포츠·MICE 사업에 8천억원 투자 약정", list[0].title)
        assertEquals("https://www.yna.co.kr/view/AKR20261230180200008", list[0].link)
        assertTrue(list[0].pubDate > 0L)
        assertEquals("코스피 & 환율 <속보>", list[1].title)
        assertEquals(0L, list[1].pubDate)
        // limit
        assertEquals(1, QuoteFetcher.parseRss(xml, 1).size)
    }

    /* ====================== 3색 상태 · 시장 패널 6줄 ====================== */

    @Test
    fun directionStatusFollowsThreeColorRule() {
        assertEquals(WidgetModels.STATUS_HOT, WidgetModels.directionStatus(1.34))
        assertEquals(WidgetModels.STATUS_COLD, WidgetModels.directionStatus(-1.16))
        assertEquals(WidgetModels.STATUS_GOOD, WidgetModels.directionStatus(0.0))
        assertEquals(WidgetModels.STATUS_GOOD, WidgetModels.directionStatus(0.04))
        assertEquals(WidgetModels.STATUS_GOOD, WidgetModels.directionStatus(null))
    }

    @Test
    fun vixStatusMapsBandsToThreeColors() {
        val cfg = SignalConfig.DEFAULT
        // 15 이하 과방심 → 빨강(불장), 15~20 정상 → 초록(안정), 20 초과 → 파랑(위험)
        assertEquals(WidgetModels.STATUS_HOT, WidgetModels.vixStatus(14.9, cfg))
        assertEquals(WidgetModels.STATUS_GOOD, WidgetModels.vixStatus(16.86, cfg))
        assertEquals(WidgetModels.STATUS_COLD, WidgetModels.vixStatus(24.5, cfg))
        assertEquals(WidgetModels.STATUS_COLD, WidgetModels.vixStatus(35.0, cfg))
    }

    @Test
    fun buildMarketRowsHasOnlyKeyIndicesAndTwoStocks() {
        val snap = Snapshot(
            watchlist = emptyList(),
            levels = Levels(),
            quotes = mapOf(
                "KOSPI" to Quote(price = 5177.80, pct = -1.16),
                "NASDAQ" to Quote(price = 24743.62, pct = -0.77),
                "SP500" to Quote(price = 7332.06, pct = -0.92),
                "VIX" to Quote(price = 16.86, pct = 9.52),
                "VKOSPI" to Quote(price = 42.02, pct = 1.20),
                "SAMSUNG" to Quote(price = 176100.0, pct = 1.34),
                "ANT" to Quote(price = 153.24, pct = 2.10),
                "NVDA" to Quote(price = 142.24, pct = 0.28)
            ),
            savedAt = 1L,
            sparks = mapOf("KOSPI" to SparkSeries(listOf(5160.0, 5177.8), 5238.44, 1L))
        )
        val rows = WidgetModels.buildMarketRows(snap)
        assertEquals(6, rows.size)
        assertEquals(listOf("코스피", "나스닥", "S&P500", "VIX 공포", "삼성전자", "앤트로픽"), rows.map { it.name })
        assertTrue(rows.none { it.key == "NVDA" })

        assertEquals("5,177.80", rows[0].valueText)
        assertEquals("▼ 1.16%", rows[0].chgText)
        assertEquals(WidgetModels.STATUS_COLD, rows[0].status)
        assertNotNull(rows[0].spark)
        assertEquals("24,743.62", rows[1].valueText)
        assertEquals(WidgetModels.STATUS_COLD, rows[1].status)
        assertEquals("7,332.06", rows[2].valueText)
        assertEquals("16.86", rows[3].valueText)
        assertEquals("▲ 9.52%", rows[3].chgText)
        assertEquals(WidgetModels.STATUS_GOOD, rows[3].status) // 16.86 → 정상 구간 → 초록
        assertEquals("VK 42.02", rows[3].subText)
        assertEquals("176,100원", rows[4].valueText)
        assertEquals(WidgetModels.STATUS_HOT, rows[4].status)
        assertEquals("$153.24", rows[5].valueText)
        assertEquals(WidgetModels.STATUS_HOT, rows[5].status)
    }

    @Test
    fun buildMarketRowsHandlesMissingQuotesAsWaiting() {
        val rows = WidgetModels.buildMarketRows(Snapshot(emptyList(), Levels(), emptyMap(), 1L))
        assertEquals(6, rows.size)
        assertTrue(rows.all { it.valueText == "–" && it.chgText == "" })
        assertEquals(WidgetModels.STATUS_GOOD, rows[0].status)
    }

    @Test
    fun threeColorPaletteMatchesSpec() {
        assertEquals(0xFF22C55E.toInt(), DashboardRenderer.C_GOOD)
        assertEquals(0xFF4ADE80.toInt(), DashboardRenderer.C_GOOD_HI)
        assertEquals(0xFFEF4444.toInt(), DashboardRenderer.C_HOT)
        assertEquals(0xFFFF5C5C.toInt(), DashboardRenderer.C_HOT_HI)
        assertEquals(0xFF3B82F6.toInt(), DashboardRenderer.C_COLD)
        assertEquals(0xFF60A5FA.toInt(), DashboardRenderer.C_COLD_HI)
        assertEquals(DashboardRenderer.C_GOOD_HI, DashboardRenderer.statusBright(WidgetModels.STATUS_GOOD))
        assertEquals(DashboardRenderer.C_HOT_HI, DashboardRenderer.statusBright(WidgetModels.STATUS_HOT))
        assertEquals(DashboardRenderer.C_COLD_HI, DashboardRenderer.statusBright(WidgetModels.STATUS_COLD))
        assertEquals(0xFFFFFFFF.toInt(), DashboardRenderer.C_WHITE)
    }

    /* ====================== 레이아웃 (4×4 대시보드) ====================== */

    @Test
    fun dashboardLayoutMetricsFor4x4Widget() {
        val m = DashboardLayout.metrics(320f, 320f)
        // 320 - 10 - 16 - 2 - 3 = 289 → news 289*0.44/1.44 = 88.31 · top 200.69
        assertEquals(310f, m.contentW, 0.01f)
        assertEquals(88.31f, m.newsH, 0.05f)
        assertEquals(200.69f, m.topH, 0.05f)
        // v1.6.1: 왼쪽 패널 35% · 오른쪽 65% (좁은 폴드에서 시세 6줄에 숨통을 트기 위해)
        assertEquals((310f - 4f) * 0.35f, m.leftW, 0.01f)
        assertEquals((310f - 4f) * 0.65f, m.rightW, 0.01f)
        assertEquals(m.topH * 0.36f, m.weatherH, 0.01f)
        assertEquals(m.topH * 0.56f, m.clockH, 0.01f)
        assertEquals(m.topH * 0.08f, m.dateH, 0.01f)
        // 대형 시계: 4×4에서 40dp 이상, 한 줄 높이의 절반 미만(2줄 스택)
        assertTrue("clock font=${m.clockFontDp}", m.clockFontDp >= 40f)
        assertTrue("clock font=${m.clockFontDp}", m.clockFontDp <= m.clockH / 2f)
        // 뉴스 글자는 4×4에서 10dp 이상 14dp 이하
        assertTrue("news font=${m.newsFontDp}", m.newsFontDp in 10f..14f)
        assertEquals(4, DashboardLayout.NEWS_ROWS)
    }

    @Test
    fun dashboardLayoutClampsTinyAndHugeWidgets() {
        val small = DashboardLayout.metrics(100f, 100f)
        assertTrue(small.clockFontDp >= 16f)
        assertTrue(small.newsFontDp >= 8f)
        val huge = DashboardLayout.metrics(2000f, 2000f)
        assertTrue(huge.clockFontDp <= 120f)
        assertTrue(huge.newsFontDp <= 20f)
    }

}

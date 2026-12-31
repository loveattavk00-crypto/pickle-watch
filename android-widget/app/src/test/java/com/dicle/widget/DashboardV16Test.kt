package com.dicle.widget

import com.dicle.widget.data.NewsFilter
import com.dicle.widget.data.NewsItem
import com.dicle.widget.widget.DashboardLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6: 뉴스 잡뉴스 필터 · 배터리 최적화 제외 상태 분기 · 4×4 위젯 한 줄 시계 크기 검증 */
class DashboardV16Test {

    /* ====================== 뉴스 필터 ====================== */

    private fun n(title: String, i: Int = 0) = NewsItem(title, "https://www.yna.co.kr/view/$i", 0L)

    @Test
    fun junkPersonnelAndCharityNewsAreFilteredOut() {
        val items = listOf(
            n("[인사] 금융위 인사", 1),
            n("○○그룹 인사] 임원 승진", 2),
            n("성균관대, 장학금 기부", 3),
            n("지역 봉사 캠페인 나눔 실천", 4),
            n("△△공사 신입사원 채용 모집", 5),
            n("홍길동 동정", 6),
            n("故 김철수 부고", 7),
            n("시장 취임·임명·전보 인사", 8),
            n("화환 전달식 후원", 9)
        )
        for (it in items) assertTrue(it.title, NewsFilter.isJunk(it.title))
        val filtered = NewsFilter.filter(items, 8)
        // 전부 잡뉴스면 원본 유지(폴백) → 0건이 되지 않는다
        assertEquals(8, filtered.size)
        assertEquals(items[0], filtered[0])
    }

    @Test
    fun marketNewsSurvivesWhileJunkIsRemoved() {
        val items = listOf(
            n("[인사] 코스피 상장사 임원 인사", 1),
            n("삼성전자 잠정실적 영업이익 '사상 최대'", 2),
            n("한국은행, 기준금리 동결 결정", 3),
            n("HD현대 조선, 3조원 규모 수주 공시", 4),
            n("성균관대 총장 취임식", 5),
            n("반도체 설계기술 특허 출원 급증", 6)
        )
        val filtered = NewsFilter.filter(items, 4)
        assertEquals(4, filtered.size)
        assertEquals("삼성전자 잠정실적 영업이익 '사상 최대'", filtered[0].title)
        assertEquals("한국은행, 기준금리 동결 결정", filtered[1].title)
        assertEquals("HD현대 조선, 3조원 규모 수주 공시", filtered[2].title)
        assertEquals("반도체 설계기술 특허 출원 급증", filtered[3].title)
    }

    @Test
    fun filterKeepsOrderAndRespectsLimit() {
        val items = (1..30).map { i ->
            if (i % 3 == 0) n("[인사] 인사 발령 $i", i) else n("기준금리·환율 실적 뉴스 $i", i)
        }
        val filtered = NewsFilter.filter(items, 8)
        assertEquals(8, filtered.size)
        assertTrue(filtered.none { it.title.contains("[인사]") })
        // 원래 순서 유지
        assertEquals("기준금리·환율 실적 뉴스 1", filtered[0].title)
        assertEquals("기준금리·환율 실적 뉴스 2", filtered[1].title)
        assertEquals("기준금리·환율 실적 뉴스 4", filtered[2].title)
    }

    @Test
    fun emptyOrBlankTitlesAreJunkAndEmptyInputIsSafe() {
        assertTrue(NewsFilter.isJunk("   "))
        assertTrue(NewsFilter.isJunk(""))
        assertTrue(NewsFilter.filter(emptyList(), 8).isEmpty())
        assertEquals(0, NewsFilter.filter(listOf(n("반도체 실적 개선")), 0).size)
    }

    @Test
    fun blacklistCoversTheBriefKeywords() {
        val must = listOf(
            "[인사]", "인사]", "부고", "동정", "기부", "나눔", "사회공헌", "봉사",
            "모집", "선발", "채용", "취임", "임명", "승진", "전보", "화환", "장학", "후원", "캠페인"
        )
        for (k in must) assertTrue("missing keyword: $k", NewsFilter.BLACKLIST.contains(k))
    }

    /* ====================== 배터리 최적화 제외 분기 ====================== */

    @Test
    fun firstLaunchPopupOnlyOnceAndOnlyWhenNotAllowed() {
        assertTrue(BatteryOpt.shouldAskOnFirstLaunch(ignoring = false, alreadyAsked = false))
        // 이미 한 번 물었으면 다시 자동으로 띄우지 않는다
        assertFalse(BatteryOpt.shouldAskOnFirstLaunch(ignoring = false, alreadyAsked = true))
        // 이미 허용돼 있으면 묻지 않는다
        assertFalse(BatteryOpt.shouldAskOnFirstLaunch(ignoring = true, alreadyAsked = false))
        assertFalse(BatteryOpt.shouldAskOnFirstLaunch(ignoring = true, alreadyAsked = true))
    }

    @Test
    fun statusTextAndButtonTextFollowSystemState() {
        assertEquals("배터리 최적화 제외: 미허용", BatteryOpt.statusText(false))
        assertEquals("배터리 최적화 제외: 허용됨", BatteryOpt.statusText(true))
        assertEquals(
            "배터리 최적화 제외 허용하기 (시스템 팝업)",
            BatteryOpt.buttonText(false, "배터리 최적화 제외 허용하기 (시스템 팝업)", "배터리 최적화 설정 열기")
        )
        assertEquals(
            "배터리 최적화 설정 열기",
            BatteryOpt.buttonText(true, "배터리 최적화 제외 허용하기 (시스템 팝업)", "배터리 최적화 설정 열기")
        )
    }

    @Test
    fun pillEmphasisesOnlyWhenBatteryOptimizationIsNotIgnored() {
        assertEquals("⚠", BatteryOpt.pillText(false))
        assertEquals("🔋", BatteryOpt.pillText(true))
        assertEquals(1f, BatteryOpt.pillAlpha(false), 0.001f)
        assertEquals(0.55f, BatteryOpt.pillAlpha(true), 0.001f)
        assertTrue(BatteryOpt.pillAlpha(false) > BatteryOpt.pillAlpha(true))
    }

    @Test
    fun batteryPrefKeyAndVersionAreV16() {
        assertEquals("battery_ask_shown", DashboardWeb.KEY_BATTERY_ASKED)
        assertEquals("dicle_dashboard", DashboardWeb.PREFS)
        assertEquals("1.6.1", DashboardWeb.APP_VERSION_NAME)
    }

    /* ====================== 4×4 위젯 한 줄 시계 ====================== */

    @Test
    fun oneLineClockFontFitsLeftPanelWidth() {
        // 갤럭시 폴드 4×4 위젯 폭대역(250~330dp)에서 "HH:mm" 5글자가 왼쪽 패널 안에 들어와야 한다
        for (w in listOf(250f, 280f, 300f, 320f, 360f)) {
            val m = DashboardLayout.metrics(w, 320f)
            val innerW = m.leftW - 2f * DashboardLayout.CLOCK_PANEL_PAD_DP
            val textW = m.clockFontDp * DashboardLayout.CLOCK_EM
            assertTrue("w=$w font=${m.clockFontDp} innerW=$innerW textW=$textW", textW <= innerW + 0.01f)
            // 한 줄로도 충분히 큰 글씨(>= 32dp) — v1.6.1 왼쪽 패널 35% 기준(250dp 최소 폭 33.9dp)
            assertTrue("w=$w font=${m.clockFontDp}", m.clockFontDp >= 32f)
        }
    }

    @Test
    fun oneLineClockStillHonoursHeightLimit() {
        val m = DashboardLayout.metrics(320f, 320f)
        assertTrue(m.clockFontDp <= m.clockH / 2f)
        assertTrue(m.clockFontDp <= 120f)
        val huge = DashboardLayout.metrics(2000f, 2000f)
        assertTrue(huge.clockFontDp <= 120f)
        val small = DashboardLayout.metrics(100f, 100f)
        assertTrue(small.clockFontDp >= 16f)
    }
}

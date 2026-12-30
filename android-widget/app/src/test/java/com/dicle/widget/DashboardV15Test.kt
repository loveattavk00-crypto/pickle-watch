package com.dicle.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5 전체화면 앱 모드(WebView 대시보드) 순수 로직 검증 */
class DashboardV15Test {

    @Test
    fun homeUrlIsDicleDashboardOnGithubPages() {
        assertEquals("https://loveattavk00-crypto.github.io/pickle-watch/", DashboardWeb.HOME_URL)
        assertEquals("loveattavk00-crypto.github.io", DashboardWeb.DASHBOARD_HOST)
        assertEquals("1.5.0", DashboardWeb.APP_VERSION_NAME)
    }

    @Test
    fun dashboardHostStaysInWebViewOthersGoExternal() {
        assertTrue(DashboardWeb.isDashboardHost("loveattavk00-crypto.github.io"))
        assertTrue(DashboardWeb.isDashboardHost("LOVEATTAVK00-CRYPTO.GITHUB.IO"))
        assertFalse(DashboardWeb.isDashboardHost("www.yna.co.kr"))
        assertFalse(DashboardWeb.isDashboardHost("api.upbit.com"))
        assertFalse(DashboardWeb.isDashboardHost(null))
    }

    @Test
    fun backGoesToWebHistoryOnlyWhenPossible() {
        assertTrue(DashboardWeb.shouldGoBackInWeb(true))
        assertFalse(DashboardWeb.shouldGoBackInWeb(false))
    }

    @Test
    fun refreshJsCallsPageRefreshAllAndReportsOk() {
        val js = DashboardWeb.REFRESH_JS
        assertTrue(js.contains("refreshAll"))
        assertTrue(js.contains("'ok'"))
        assertTrue(js.contains("'no'"))
        assertTrue(DashboardWeb.jsOk("\"ok\""))
        assertFalse(DashboardWeb.jsOk("\"no\""))
        assertFalse(DashboardWeb.jsOk("null"))
        assertFalse(DashboardWeb.jsOk(null))
    }

    @Test
    fun themeJsClicksTheWebThemeButton() {
        val js = DashboardWeb.THEME_JS
        assertTrue(js.contains("btnTheme"))
        assertTrue(js.contains("click()"))
        assertTrue(DashboardWeb.jsOk("\"ok\""))
    }

    @Test
    fun keepScreenPrefUsesDedicatedStore() {
        assertEquals("dicle_dashboard", DashboardWeb.PREFS)
        assertEquals("keep_screen_on", DashboardWeb.KEY_KEEP_SCREEN_ON)
        assertTrue(DashboardWeb.PREFS.isNotBlank())
    }
}

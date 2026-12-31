package com.dicle.widget

import android.content.Context

/** 전체화면 대시보드 환경 설정 저장소 (v1.5) — 기본값: 화면 항상 켜짐 ON */
object DashboardPrefs {

    fun isKeepScreenOn(ctx: Context): Boolean =
        ctx.getSharedPreferences(DashboardWeb.PREFS, Context.MODE_PRIVATE)
            .getBoolean(DashboardWeb.KEY_KEEP_SCREEN_ON, true)

    fun setKeepScreenOn(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(DashboardWeb.PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(DashboardWeb.KEY_KEEP_SCREEN_ON, on)
            .apply()
    }

    /** v1.6: 배터리 최적화 제외 첫 실행 팝업을 이미 띄웠는지 (딱 1회만 자동으로 뜨게) */
    fun wasBatteryAskShown(ctx: Context): Boolean =
        ctx.getSharedPreferences(DashboardWeb.PREFS, Context.MODE_PRIVATE)
            .getBoolean(DashboardWeb.KEY_BATTERY_ASKED, false)

    fun setBatteryAskShown(ctx: Context, shown: Boolean) {
        ctx.getSharedPreferences(DashboardWeb.PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(DashboardWeb.KEY_BATTERY_ASKED, shown)
            .apply()
    }
}

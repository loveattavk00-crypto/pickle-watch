package com.dicle.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * DicleWidget v1.6 — 배터리 최적화 제외(Doze 화이트리스트).
 *
 * 태블릿 거치대에서 전체화면 대시보드를 상시 표시하고 15분 위젯 갱신이 절전(도즈)에 끊기지 않도록
 * 사용자가 시스템 허용 팝업(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)으로 1회 지정하게 한다.
 * - 첫 실행 시 아직 미허용이면 딱 1회 자동 팝업 (SharedPreferences 로 중복 팝업 방지)
 * - 전체화면 우상단 미니 필의 ⚠/🔋 버튼과 설정 화면 버튼으로 언제든 다시 호출 가능
 * - 팝업을 열 수 없는 기기에서는 배터리 최적화 설정 목록으로 안전 폴백
 *
 * 순수 판단 함수(statusText·buttonText·pillText·pillAlpha·shouldAskOnFirstLaunch)는
 * 안드로이드 API 없이 단위 테스트한다.
 */
object BatteryOpt {

    const val STATUS_ALLOWED = "배터리 최적화 제외: 허용됨"
    const val STATUS_DENIED = "배터리 최적화 제외: 미허용"

    /* ====================== 순수 로직 (단위 테스트) ====================== */

    /** 첫 실행 자동 팝업 조건: 아직 미허용 && 아직 한 번도 물어본 적 없음 → 딱 1회만 */
    fun shouldAskOnFirstLaunch(ignoring: Boolean, alreadyAsked: Boolean): Boolean =
        !ignoring && !alreadyAsked

    /** 설정 화면 상태 문구: 허용됨 / 미허용 */
    fun statusText(ignoring: Boolean): String = if (ignoring) STATUS_ALLOWED else STATUS_DENIED

    /** 설정 화면 버튼 문구: 미허용이면 시스템 허용 팝업 요청, 허용이면 설정 목록 열기 */
    fun buttonText(ignoring: Boolean, requestLabel: String, settingsLabel: String): String =
        if (ignoring) settingsLabel else requestLabel

    /** 우상단 미니 필 아이콘: 허용되면 조용한 🔋, 미허용이면 강조 ⚠ */
    fun pillText(ignoring: Boolean): String = if (ignoring) "🔋" else "⚠"

    /** 미허용일 때는 또렷하게(1.0), 허용됐을 때는 조용히(0.55) 표시 */
    fun pillAlpha(ignoring: Boolean): Float = if (ignoring) 0.55f else 1f

    /* ====================== 안드로이드 ====================== */

    /** PowerManager.isIgnoringBatteryOptimizations — 이 앱이 배터리 최적화 제외 목록에 있는지 */
    fun isIgnoring(ctx: Context): Boolean {
        return try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 배터리 최적화 제외 요청.
     * - 이미 허용: 설정 목록을 연다(수동 확인용)
     * - 미허용: 시스템 허용 팝업(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) → 실패 시 설정 목록으로 폴백
     * @return 요청 화면을 열었으면 true
     */
    fun requestIgnore(ctx: Context): Boolean {
        if (isIgnoring(ctx)) return openSettings(ctx)
        return try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + ctx.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            openSettings(ctx)
        }
    }

    /** 배터리 최적화 설정 목록 → 그것도 없으면 이 앱의 상세 설정 화면 */
    fun openSettings(ctx: Context): Boolean {
        return try {
            ctx.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (_: Exception) {
            try {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + ctx.packageName)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}

package com.dicle.widget.data

import android.content.Context
import kotlin.math.roundToInt

/**
 * 위젯 표시 설정 (v1.1)
 *  - cardTouchAction : 종목 카드/목록(4×2 종목 영역·4×4 ListView) 터치 동작
 *  - bgTransparency  : 위젯 외곽 배경 투명도 0%(불투명) ~ 100%(완전 투명)
 *  - cardTransparency: 개별 카드 배경 투명도 0%(불투명) ~ 100%(완전 투명)
 *
 * 텍스트·흰색 게이지 바·형광 노랑 핀은 이 설정과 무관하게 항상 100% 불투명으로 그린다.
 * 개인정보는 저장하지 않으며, 표시 설정 정수 값만 기기 내 SharedPreferences 에 보관한다.
 */
object WidgetSettings {
    const val KEY_CARD_TOUCH_ACTION = "card_touch_action"
    const val KEY_BG_TRANSPARENCY = "bg_transparency"
    const val KEY_CARD_TRANSPARENCY = "card_transparency"

    const val TOUCH_NONE = 0      // 기본값: 아무 동작 안 함
    const val TOUCH_REFRESH = 1   // 즉시 새로고침
    const val TOUCH_WEB = 2       // 웹 상황판 열기

    const val STEP = 5            // 슬라이더 5% 단위

    data class State(
        val cardTouchAction: Int = TOUCH_NONE,
        val bgTransparency: Int = 0,
        val cardTransparency: Int = 0
    ) {
        /** 0% 투명도 = 255(불투명), 100% 투명도 = 0(완전 투명) */
        val bgAlpha: Int get() = alphaFor(bgTransparency)
        val cardAlpha: Int get() = alphaFor(cardTransparency)
    }

    fun alphaFor(transparency: Int): Int {
        val t = transparency.coerceIn(0, 100)
        return (255f * (100 - t) / 100f).roundToInt().coerceIn(0, 255)
    }

    fun load(ctx: Context): State {
        val p = SnapshotStore.prefs(ctx)
        return State(
            cardTouchAction = p.getInt(KEY_CARD_TOUCH_ACTION, TOUCH_NONE).coerceIn(TOUCH_NONE, TOUCH_WEB),
            bgTransparency = snapStep(p.getInt(KEY_BG_TRANSPARENCY, 0)),
            cardTransparency = snapStep(p.getInt(KEY_CARD_TRANSPARENCY, 0))
        )
    }

    fun save(ctx: Context, state: State) {
        SnapshotStore.prefs(ctx).edit()
            .putInt(KEY_CARD_TOUCH_ACTION, state.cardTouchAction.coerceIn(TOUCH_NONE, TOUCH_WEB))
            .putInt(KEY_BG_TRANSPARENCY, snapStep(state.bgTransparency))
            .putInt(KEY_CARD_TRANSPARENCY, snapStep(state.cardTransparency))
            .apply()
    }

    private fun snapStep(v: Int): Int = (v.coerceIn(0, 100) / STEP) * STEP
}

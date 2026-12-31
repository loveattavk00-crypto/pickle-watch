package com.dicle.widget

/**
 * DicleWidget v1.5 전체화면 대시보드(WebView) 순수 로직 — 안드로이드 API 없이 단위 테스트한다.
 */
object DashboardWeb {

    /** 전체화면 앱 모드가 여는 Dicle 상황판 웹 대시보드 주소 */
    const val HOME_URL = "https://loveattavk00-crypto.github.io/pickle-watch/"

    /** 대시보드가 살아 있는 GitHub Pages 호스트 — 이 호스트만 WebView 안에서 연다 */
    const val DASHBOARD_HOST = "loveattavk00-crypto.github.io"

    /** 앱 버전 (WebView UA 끝에 붙는다) */
    const val APP_VERSION_NAME = "1.6.1"

    /** 화면 항상 켜짐 설정을 담는 SharedPreferences 이름 · 키 */
    const val PREFS = "dicle_dashboard"
    const val KEY_KEEP_SCREEN_ON = "keep_screen_on"

    /** v1.6 배터리 최적화 제외 — 첫 실행 자동 팝업을 이미 띄웠는지 (중복 팝업 방지) */
    const val KEY_BATTERY_ASKED = "battery_ask_shown"

    /** 같은 대시보드 호스트(하위 경로 포함)면 true → WebView 안에서 이동, 아니면 외부 브라우저 */

    fun isDashboardHost(host: String?): Boolean =
        host != null && host.equals(DASHBOARD_HOST, ignoreCase = true)

    /** 뒤로가기: WebView 히스토리가 있으면 goBack, 없으면 앱 종료 */
    fun shouldGoBackInWeb(canGoBack: Boolean): Boolean = canGoBack

    /**
     * 우상단 [↻] 강제 새로고침: 페이지 자체 `refreshAll()`(no-store 재수집)을 부른다.
     * 아직 로드 전이거나 함수가 없으면 'no' 를 돌려주고, 앱은 전체 reload 로 폴백한다.
     */
    const val REFRESH_JS: String =
        "(function(){try{if(typeof refreshAll==='function'){refreshAll();return 'ok';}}" +
            "catch(e){}return 'no';})()"

    /** 우상단 [🌓] 테마 전환: 웹 상단 테마 버튼(dicle_theme localStorage 유지)을 대신 눌러 준다 */
    const val THEME_JS: String =
        "(function(){try{var b=document.getElementById('btnTheme');" +
            "if(b){b.click();return 'ok';}}catch(e){}return 'no';})()"

    /** evaluateJavascript 결과 문자열이 성공('ok')인지 */
    fun jsOk(result: String?): Boolean = result != null && result.contains("ok")
}

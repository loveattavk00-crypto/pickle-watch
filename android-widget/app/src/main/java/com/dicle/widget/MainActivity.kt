package com.dicle.widget

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * v1.5/v1.6 Dicle 상황판 WebView — v1.6.1 부터는 앱 아이콘이 아닌,
 * 전체화면 탁상시계(DashboardActivity) 우상단 [📊 Dicle 웹] 버튼으로만 열리는 보조 화면이다.
 *
 * - `https://loveattavk00-crypto.github.io/pickle-watch/` 를 WebView 로 꽉 채워 연다.
 *   (JavaScript · DOM storage(localStorage dicle_avg_v1·dicle_theme) · database · cache 활성)
 * - 상태바·내비게이션 바를 숨기는 진짜 전체화면(immersive) + 스와이프 시 일시 표시.
 * - FLAG_KEEP_SCREEN_ON 기본 ON (베드사이드·책상 상시 표시용).
 * - 우상단 작은 반투명 필: [🗗 탁상시계로] [↻ 새로고침] [🌓 테마] [🔆 화면 항상 켜짐] [⚠/🔋] [⚙ 위젯 설정] — 4.5초 뒤 자동으로 흐려진다.
 * - 뒤로가기: WebView 히스토리가 있으면 뒤로, 없으면 닫고 탁상시계(DashboardActivity)로 복귀.
 * - 오프라인·오류 시 재시도 버튼이 있는 안내 화면.
 *
 * 위젯(4×4 대시보드 · 4×2 컴팩트)은 이 Activity 와 무관하게 그대로 동작한다.
 */
class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorOverlay: View
    private lateinit var errorDetail: TextView
    private lateinit var actionPill: LinearLayout
    private lateinit var btnClock: TextView
    private lateinit var btnRefresh: TextView
    private lateinit var btnTheme: TextView
    private lateinit var btnKeepScreen: TextView
    private lateinit var btnBattery: TextView
    private lateinit var btnSettings: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var keepScreenOn = true
    private var pageLoaded = false
    private var mainFrameFailed = false

    private val dimRunnable = Runnable { actionPill.alpha = PILL_ALPHA_DIM }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dashboard)

        webView = findViewById(R.id.dashboardWebView)
        progressBar = findViewById(R.id.dashboardProgress)
        errorOverlay = findViewById(R.id.dashboardError)
        errorDetail = findViewById(R.id.dashboardErrorDetail)
        actionPill = findViewById(R.id.dashboardPill)
        btnClock = findViewById(R.id.pillClock)
        btnRefresh = findViewById(R.id.pillRefresh)
        btnTheme = findViewById(R.id.pillTheme)
        btnKeepScreen = findViewById(R.id.pillKeepScreen)
        btnBattery = findViewById(R.id.pillBattery)
        btnSettings = findViewById(R.id.pillSettings)

        findViewById<Button>(R.id.btnDashboardRetry).setOnClickListener { loadDashboard() }

        keepScreenOn = DashboardPrefs.isKeepScreenOn(this)
        applyKeepScreenFlag()
        updateKeepScreenButton()

        setupWebView()
        setupPill()
        updateBatteryButton()

        if (savedInstanceState == null) {
            // 첫 실행: 아직 배터리 최적화 미허용이면 딱 1회 시스템 허용 팝업 (v1.6)
            maybeAskBatteryOptOnce()
            loadDashboard()
        } else {
            // 프로세스 재생성 시 WebView 상태 복원 (회전은 configChanges 로 재생성 없이 처리)
            mainFrameFailed = savedInstanceState.getBoolean(KEY_MAIN_FRAME_FAILED, false)
            val restored = webView.restoreState(savedInstanceState)
            if (restored != null) {
                pageLoaded = !mainFrameFailed
                if (mainFrameFailed) showError(savedInstanceState.getString(KEY_ERROR_DETAIL))
            } else {
                loadDashboard()
            }
        }
    }

    /* ====================== WebView 본체 ====================== */

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    private fun setupWebView() {
        webView.setBackgroundColor(Color.parseColor("#050913"))
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true      // localStorage: dicle_avg_v1(평단) · dicle_theme 유지
        s.databaseEnabled = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false   // 핀치 줌만 허용(확대/축소 버튼 숨김) — 눈이 침침할 때 확대용
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.textZoom = 100
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.javaScriptCanOpenWindowsAutomatically = false
        s.mediaPlaybackRequiresUserGesture = true
        s.userAgentString = s.userAgentString + " DicleWidget/" + DashboardWeb.APP_VERSION_NAME

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url ?: return false
                if (DashboardWeb.isDashboardHost(uri.host)) return false
                openExternally(uri)
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (mainFrameFailed) return
                pageLoaded = true
                hideError()
                progressBar.visibility = View.GONE
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError?) {
                if (!request.isForMainFrame) return
                mainFrameFailed = true
                showError(error?.description?.toString())
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (!request.isForMainFrame) return
                if (response.statusCode >= 400) {
                    mainFrameFailed = true
                    showError("HTTP " + response.statusCode)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (newProgress >= 100) {
                    progressBar.visibility = View.GONE
                } else {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                }
            }
        }
    }

    private fun loadDashboard() {
        mainFrameFailed = false
        pageLoaded = false
        hideError()
        progressBar.visibility = View.VISIBLE
        progressBar.progress = 0
        webView.loadUrl(DashboardWeb.HOME_URL)
    }

    /** 오프라인·오류 안내 화면 (재시도 버튼 포함) */
    private fun showError(detail: String?) {
        progressBar.visibility = View.GONE
        val base = getString(R.string.dashboard_error_detail)
        errorDetail.text = if (detail.isNullOrBlank()) base else base + "\n(" + detail + ")"
        errorOverlay.visibility = View.VISIBLE
    }

    private fun hideError() {
        if (errorOverlay.visibility != View.GONE) errorOverlay.visibility = View.GONE
    }

    private fun openExternally(uri: Uri) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.dashboard_no_browser, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    /* ====================== 우상단 플로팅 필 ====================== */

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPill() {
        val wake = View.OnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) wakePill()
            false
        }
        actionPill.setOnTouchListener(wake)
        btnClock.setOnTouchListener(wake)
        btnRefresh.setOnTouchListener(wake)
        btnTheme.setOnTouchListener(wake)
        btnKeepScreen.setOnTouchListener(wake)
        btnBattery.setOnTouchListener(wake)
        btnSettings.setOnTouchListener(wake)

        btnBattery.setOnClickListener {
            // 허용되어 있으면 설정 목록 열기, 아니면 시스템 허용 팝업 요청(실패 시 설정 목록 폴백)
            BatteryOpt.requestIgnore(this)
        }

        // v1.6.1: 탁상시계(DashboardActivity)로 돌아가기
        btnClock.setOnClickListener { finish() }

        btnRefresh.setOnClickListener { refreshDashboard() }

        btnTheme.setOnClickListener {
            if (pageLoaded) {
                webView.evaluateJavascript(DashboardWeb.THEME_JS, null)
            } else {
                webView.reload()
            }
        }

        btnKeepScreen.setOnClickListener {
            keepScreenOn = !keepScreenOn
            DashboardPrefs.setKeepScreenOn(this, keepScreenOn)
            applyKeepScreenFlag()
            updateKeepScreenButton()
            val msg = if (keepScreenOn) R.string.dashboard_keep_screen_on_toast
            else R.string.dashboard_keep_screen_off_toast
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        wakePill()
    }

    private fun wakePill() {
        actionPill.alpha = 1f
        handler.removeCallbacks(dimRunnable)
        handler.postDelayed(dimRunnable, PILL_IDLE_MS)
    }

    /* ====================== 배터리 최적화 제외 (v1.6) ====================== */

    /** 첫 실행 시 아직 미허용이면 딱 1회 시스템 허용 팝업을 띄운다 (pref 로 중복 방지) */
    private fun maybeAskBatteryOptOnce() {
        val ignoring = BatteryOpt.isIgnoring(this)
        if (!BatteryOpt.shouldAskOnFirstLaunch(ignoring, DashboardPrefs.wasBatteryAskShown(this))) return
        DashboardPrefs.setBatteryAskShown(this, true)
        // 대시보드가 먼저 뜬 뒤 시스템 팝업이 그 위에 오도록 살짝 늦춘다
        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) BatteryOpt.requestIgnore(this)
        }, 900L)
    }

    /** 우상단 미니 필의 배터리 버튼: 미허용 ⚠ 강조 · 허용 🔋 조용히 */
    private fun updateBatteryButton() {
        val ok = BatteryOpt.isIgnoring(this)
        btnBattery.text = BatteryOpt.pillText(ok)
        btnBattery.alpha = BatteryOpt.pillAlpha(ok)
        btnBattery.setTextColor(if (ok) Color.parseColor("#eaf1ff") else Color.parseColor("#ffb020"))
        btnBattery.contentDescription = BatteryOpt.statusText(ok) + " · " + getString(R.string.dashboard_battery_action)
    }

    /** 강제 새로고침: 페이지의 refreshAll()(no-store 재수집)을 부르고, 실패 시 전체 reload */
    private fun refreshDashboard() {
        if (!pageLoaded || mainFrameFailed || errorOverlay.visibility == View.VISIBLE) {
            loadDashboard()
            return
        }
        progressBar.visibility = View.VISIBLE
        progressBar.progress = 25
        webView.evaluateJavascript(DashboardWeb.REFRESH_JS) { result ->
            if (!DashboardWeb.jsOk(result)) {
                progressBar.visibility = View.GONE
                loadDashboard()
            } else {
                handler.postDelayed({
                    if (progressBar.visibility == View.VISIBLE) {
                        progressBar.progress = 100
                        progressBar.visibility = View.GONE
                    }
                }, 1200L)
            }
        }
    }

    /* ====================== 전체화면 몰입 · 화면 유지 ====================== */

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyKeepScreenFlag() {
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun updateKeepScreenButton() {
        btnKeepScreen.text = if (keepScreenOn) "🔆" else "🔅"
        btnKeepScreen.contentDescription = getString(R.string.dashboard_keep_screen) +
            if (keepScreenOn) " (켜짐)" else " (꺼짐)"
        btnKeepScreen.alpha = if (keepScreenOn) 1f else 0.5f
    }

    /* ====================== 생명주기 · 뒤로가기 ====================== */

    override fun onResume() {
        super.onResume()
        webView.onResume()
        enterImmersiveMode()
        // 설정 화면에서 화면 유지 토글을 바꿨을 수 있으니 다시 읽는다
        val prefNow = DashboardPrefs.isKeepScreenOn(this)
        if (prefNow != keepScreenOn) {
            keepScreenOn = prefNow
            applyKeepScreenFlag()
            updateKeepScreenButton()
        }
        // 시스템 허용 창에서 돌아왔을 수 있으니 배터리 최적화 상태를 다시 읽는다
        updateBatteryButton()
        wakePill()
    }

    override fun onPause() {
        handler.removeCallbacks(dimRunnable)
        webView.onPause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_MAIN_FRAME_FAILED, mainFrameFailed)
        if (mainFrameFailed) outState.putString(KEY_ERROR_DETAIL, errorDetail.text?.toString())
        webView.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (DashboardWeb.shouldGoBackInWeb(webView.canGoBack())) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            webView.stopLoading()
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        private const val KEY_MAIN_FRAME_FAILED = "main_frame_failed"
        private const val KEY_ERROR_DETAIL = "error_detail"
        private const val PILL_IDLE_MS = 4500L
        private const val PILL_ALPHA_DIM = 0.32f
    }
}

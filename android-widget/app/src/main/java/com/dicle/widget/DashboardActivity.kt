package com.dicle.widget

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dicle.widget.data.RefreshEngine
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.data.WidgetSettings
import com.dicle.widget.widget.DashboardRenderer
import com.dicle.widget.widget.WidgetModels
import com.dicle.widget.widget.WidgetRenderer
import com.dicle.widget.widget.WidgetUpdater
import com.dicle.widget.work.RefreshScheduler
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * v1.6.1 `날씨시계피클` 런처 메인 액티비티 — 전체화면 네이티브 탁상시계 대시보드.
 *
 * v1.5/v1.6 의 앱 아이콘은 웹 `Dicle 상황판` WebView 를 열었지만, 사용자는 태블릿을 시계 대용으로 쓰기 때문에
 * 앱을 열면 곧바로 네이티브 **천안 날씨 + 초대형 1초 시계 + 시세 6칸 스파크라인 + 주요 뉴스 4줄** 화면이
 * 가로 전체화면(`sensorLandscape`)으로 떠야 한다.
 *
 *  - 왼쪽 35%: [ClockPanelView] 날씨(4줄·자동 축소) + `HH:mm` 초대형 한 줄 시계(+ 작은 `:ss`) + `12.31 목`
 *  - 오른쪽 65%: [DashboardRenderer.drawMarketPanel] 6줄(코스피·나스닥·S&P500·VIX/VK·삼성전자·앤트로픽)
 *    — 겹침·말줄임 없음(MarketRowSpec 자동 축소)
 *  - 하단 전 폭: 주요 뉴스 4줄 (NewsFilter 적용된 스냅샷 · 탭하면 원문 브라우저)
 *  - 우상단 자동 흐림 미니 필: [↻ 새로고침] [📊 Dicle 웹 → MainActivity WebView] [⚠/🔋 배터리 최적화] [⚙ 설정]
 *  - 진짜 전체화면 몰입(상태바·내비바 숨김 · 스와이프 시 일시 표시) + FLAG_KEEP_SCREEN_ON (설정과 연동)
 *  - v1.6 배터리 최적화 제외: 첫 실행 1회 시스템 허용 팝업 + 필 ⚠/🔋 + SettingsActivity 상태/버튼 그대로 유지
 *  - 갱신: 캐시 스냅샷을 즉시 표시하고, 오래됐으면(5분) 자동 새로고침. 작업이 끝나면 prefs 리스너로 즉시 다시 그린다.
 *
 * 웹 `Dicle 상황판` 은 필의 [📊 Dicle 웹] 을 눌렀을 때만 MainActivity(WebView)로 열리고, 뒤로가기로 이 화면에 돌아온다.
 */
class DashboardActivity : Activity() {

    private lateinit var clockPanel: ClockPanelView
    private lateinit var marketView: ImageView
    private lateinit var tvUpdated: TextView
    private lateinit var newsViews: Array<TextView>
    private lateinit var actionPill: LinearLayout
    private lateinit var btnRefresh: TextView
    private lateinit var btnWeb: TextView
    private lateinit var btnBattery: TextView
    private lateinit var btnSettings: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var snapshot: Snapshot? = null
    private var refreshing = false
    private var keepScreenOn = true
    private var lastAutoCheckMs = 0L
    private var lastMarketW = 0
    private var lastMarketH = 0

    private val dateFmt = SimpleDateFormat("M.d EEE", Locale.KOREA)

    private val dimRunnable = Runnable { actionPill.alpha = PILL_ALPHA_DIM }

    private val ticker = object : Runnable {
        override fun run() {
            updateClock()
            val now = System.currentTimeMillis()
            if (!refreshing && now - lastAutoCheckMs >= AUTO_CHECK_MS) {
                lastAutoCheckMs = now
                maybeAutoRefresh()
            }
            handler.postDelayed(this, (1000L - now % 1000L).coerceAtLeast(50L))
        }
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key in WATCH_KEYS) {
            handler.post { reloadSnapshot() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clock_dashboard)

        clockPanel = findViewById(R.id.clockPanel)
        marketView = findViewById(R.id.clockMarket)
        tvUpdated = findViewById(R.id.clockUpdated)
        newsViews = arrayOf(
            findViewById(R.id.clockNews0),
            findViewById(R.id.clockNews1),
            findViewById(R.id.clockNews2),
            findViewById(R.id.clockNews3)
        )
        actionPill = findViewById(R.id.clockPill)
        btnRefresh = findViewById(R.id.clockPillRefresh)
        btnWeb = findViewById(R.id.clockPillWeb)
        btnBattery = findViewById(R.id.clockPillBattery)
        btnSettings = findViewById(R.id.clockPillSettings)

        keepScreenOn = DashboardPrefs.isKeepScreenOn(this)
        applyKeepScreenFlag()

        setupPill()
        updateBatteryButton()

        marketView.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            val nw = r - l
            val nh = b - t
            if (nw > 0 && nh > 0 && (nw != lastMarketW || nh != lastMarketH)) {
                lastMarketW = nw
                lastMarketH = nh
                snapshot?.let { renderMarket(it) }
            }
        }

        SnapshotStore.prefs(this).registerOnSharedPreferenceChangeListener(prefListener)

        if (savedInstanceState == null) maybeAskBatteryOptOnce()
        updateClock()
        reloadSnapshot()
    }

    /* ====================== 데이터 · 갱신 ====================== */

    private fun reloadSnapshot() {
        val snap = try {
            SnapshotStore.loadSnapshot(this)
        } catch (_: Exception) {
            return
        }
        snapshot = snap
        clockPanel.setPanelStyle(WidgetSettings.load(this))
        clockPanel.setWeather(snap.weather)
        tvUpdated.text = WidgetRenderer.updatedLabel(snap)
        renderMarket(snap)
        renderNews(snap)
    }

    private fun renderMarket(snap: Snapshot) {
        val w = marketView.width
        val h = marketView.height
        if (w <= 0 || h <= 0) {
            if (!marketView.isLayoutRequested) marketView.post { snapshot?.let { renderMarket(it) } }
            return
        }
        try {
            val rows = WidgetModels.buildMarketRows(snap)
            val bmp = DashboardRenderer.renderMarketPanel(this, w, h, rows, WidgetSettings.load(this))
            marketView.setImageBitmap(bmp)
        } catch (_: Exception) {
        }
    }

    private fun renderNews(snap: Snapshot) {
        val news = snap.news
        for (i in newsViews.indices) {
            val tv = newsViews[i]
            val item = news.getOrNull(i)
            if (item != null && item.title.isNotBlank() && item.link.startsWith("http")) {
                tv.text = "• " + item.title
                tv.setOnClickListener { openExternally(Uri.parse(item.link)) }
            } else {
                tv.text = if (i == 0) getString(R.string.widget_news_loading) else ""
                tv.setOnClickListener(null)
                tv.isClickable = false
            }
        }
    }

    private fun updateClock() {
        val cal = Calendar.getInstance()
        clockPanel.setNow(
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            cal.get(Calendar.SECOND),
            dateFmt.format(cal.time)
        )
    }

    /** 5분 넘게 오래된 스냅샷이면 조용히 새로고침 */
    private fun maybeAutoRefresh() {
        val savedAt = snapshot?.savedAt ?: 0L
        val now = System.currentTimeMillis()
        if (savedAt <= 0L || now - savedAt > AUTO_REFRESH_STALE_MS) refreshNow(manual = false)
    }

    /** [↻ 새로고침] · 자동 갱신 공용 — 백그라운드 스레드에서 RefreshEngine → 위젯 갱신 → 화면 다시 그리기 */
    private fun refreshNow(manual: Boolean) {
        if (refreshing) {
            if (manual) Toast.makeText(this, R.string.toast_refresh_running, Toast.LENGTH_SHORT).show()
            return
        }
        refreshing = true
        lastAutoCheckMs = System.currentTimeMillis()
        if (manual) {
            Toast.makeText(this, R.string.toast_refresh_started, Toast.LENGTH_SHORT).show()
            wakePill()
        }
        try {
            RefreshScheduler.schedulePeriodic(applicationContext)
        } catch (_: Exception) {
        }
        val app = applicationContext
        Thread({
            try {
                RefreshEngine.refresh(app)
            } catch (_: Throwable) {
            }
            try {
                WidgetUpdater.updateAll(app)
            } catch (_: Throwable) {
            }
            handler.post {
                refreshing = false
                reloadSnapshot()
            }
        }, "dicle-dashboard-refresh").start()
    }

    private fun openExternally(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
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
        btnRefresh.setOnTouchListener(wake)
        btnWeb.setOnTouchListener(wake)
        btnBattery.setOnTouchListener(wake)
        btnSettings.setOnTouchListener(wake)

        btnRefresh.setOnClickListener { refreshNow(manual = true) }

        btnWeb.setOnClickListener {
            // 웹 Dicle 상황판은 탭했을 때만 연다 — 뒤로가기로 이 탁상시계 화면에 복귀
            try {
                startActivity(Intent(this, MainActivity::class.java))
            } catch (_: Exception) {
            }
        }

        btnBattery.setOnClickListener {
            // 허용되어 있으면 설정 목록 열기, 아니면 시스템 허용 팝업 요청(실패 시 설정 목록 폴백)
            BatteryOpt.requestIgnore(this)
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

    /* ====================== 배터리 최적화 제외 (v1.6 기능 유지) ====================== */

    private fun maybeAskBatteryOptOnce() {
        val ignoring = BatteryOpt.isIgnoring(this)
        if (!BatteryOpt.shouldAskOnFirstLaunch(ignoring, DashboardPrefs.wasBatteryAskShown(this))) return
        DashboardPrefs.setBatteryAskShown(this, true)
        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) BatteryOpt.requestIgnore(this)
        }, 900L)
    }

    private fun updateBatteryButton() {
        val ok = BatteryOpt.isIgnoring(this)
        btnBattery.text = BatteryOpt.pillText(ok)
        btnBattery.alpha = BatteryOpt.pillAlpha(ok)
        btnBattery.setTextColor(if (ok) Color.parseColor("#eaf1ff") else Color.parseColor("#ffb020"))
        btnBattery.contentDescription = BatteryOpt.statusText(ok) + " · " + getString(R.string.dashboard_battery_action)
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

    /* ====================== 생명주기 ====================== */

    override fun onResume() {
        super.onResume()
        enterImmersiveMode()
        val prefNow = DashboardPrefs.isKeepScreenOn(this)
        if (prefNow != keepScreenOn) {
            keepScreenOn = prefNow
            applyKeepScreenFlag()
        }
        updateBatteryButton()
        reloadSnapshot()
        lastAutoCheckMs = System.currentTimeMillis()
        maybeAutoRefresh()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        wakePill()
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(dimRunnable)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 화면 크기가 바뀌면(폴드 접기/펼치기 · 분할) 다시 그린다
        handler.postDelayed({
            lastMarketW = 0
            lastMarketH = 0
            lastMarketW = marketView.width
            lastMarketH = marketView.height
            snapshot?.let { renderMarket(it) }
        }, 120L)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            SnapshotStore.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        private const val PILL_IDLE_MS = 4500L
        private const val PILL_ALPHA_DIM = 0.32f
        private const val AUTO_CHECK_MS = 15_000L
        private const val AUTO_REFRESH_STALE_MS = 5L * 60_000L
        private val WATCH_KEYS = setOf(
            SnapshotStore.KEY_QUOTES,
            SnapshotStore.KEY_SPARKS,
            SnapshotStore.KEY_WEATHER,
            SnapshotStore.KEY_NEWS,
            SnapshotStore.KEY_SAVED_AT,
            SnapshotStore.KEY_WATCHLIST,
            SnapshotStore.KEY_LEVELS,
            SnapshotStore.KEY_HV20
        )
    }
}

package com.dicle.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.dicle.widget.data.GaugeMath
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.data.WidgetSettings
import com.dicle.widget.widget.DicleCompactWidgetProvider
import com.dicle.widget.widget.DicleFullWidgetProvider
import com.dicle.widget.widget.WidgetModels
import com.dicle.widget.widget.WidgetRenderer
import com.dicle.widget.widget.WidgetUpdater
import com.dicle.widget.work.RefreshScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * DicleWidget 위젯 설정 화면 (v1.5 이전의 MainActivity).
 * v1.5 부터 앱 아이콘은 전체화면 대시보드(MainActivity)를 열고, 대시보드 우상단 [⚙] 로 이 화면에 들어온다.
 * 위젯 터치 동작 · 배경/카드 투명도 · 위젯 추가 · 즉시 새로고침 · 상태 표시를 담당한다.
 */
class SettingsActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var detailText: TextView
    private lateinit var previewImage: ImageView
    private lateinit var previewSummary: TextView
    private lateinit var radioTouchGroup: RadioGroup
    private lateinit var seekBgTransparency: SeekBar
    private lateinit var seekCardTransparency: SeekBar
    private lateinit var bgTransparencyValue: TextView
    private lateinit var cardTransparencyValue: TextView
    private lateinit var batteryStatusText: TextView
    private lateinit var btnBatteryOpt: Button

    private var settingsState = WidgetSettings.State()
    private var updatingUi = false
    private var widgetUpdatePending = false

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 1000L)
        }
    }
    private val widgetUpdateRunnable = Runnable {
        widgetUpdatePending = false
        try {
            WidgetUpdater.updateAll(this)
        } catch (_: Exception) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)
        detailText = findViewById(R.id.detailText)
        previewImage = findViewById(R.id.previewImage)
        previewSummary = findViewById(R.id.previewSummary)
        radioTouchGroup = findViewById(R.id.radioTouchGroup)
        seekBgTransparency = findViewById(R.id.seekBgTransparency)
        seekCardTransparency = findViewById(R.id.seekCardTransparency)
        bgTransparencyValue = findViewById(R.id.bgTransparencyValue)
        cardTransparencyValue = findViewById(R.id.cardTransparencyValue)

        setupSettingsUi()

        findViewById<Button>(R.id.btnAddCompact).setOnClickListener {
            requestPin(DicleCompactWidgetProvider::class.java)
        }
        findViewById<Button>(R.id.btnAddFull).setOnClickListener {
            requestPin(DicleFullWidgetProvider::class.java)
        }
        findViewById<Button>(R.id.btnRefreshNow).setOnClickListener {
            RefreshScheduler.schedulePeriodic(this)
            RefreshScheduler.triggerNow(this)
            Toast.makeText(this, R.string.toast_refresh_started, Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnOpenWeb).setOnClickListener {
            // v1.6.1: 외부 브라우저 대신 앱의 전체화면 탁상시계 대시보드(DashboardActivity)를 연다
            try {
                startActivity(
                    Intent(this, DashboardActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            } catch (_: Exception) {
            }
        }

        val checkKeepScreen = findViewById<CheckBox>(R.id.checkKeepScreenOn)
        checkKeepScreen.isChecked = DashboardPrefs.isKeepScreenOn(this)
        checkKeepScreen.setOnCheckedChangeListener { _, checked ->
            DashboardPrefs.setKeepScreenOn(this, checked)
        }

        // v1.6 배터리 최적화 제외: 상태 표시 + 클릭 시 시스템 허용 팝업(실패 시 설정 목록) 호출
        batteryStatusText = findViewById(R.id.batteryStatusText)
        btnBatteryOpt = findViewById(R.id.btnBatteryOpt)
        btnBatteryOpt.setOnClickListener {
            BatteryOpt.requestIgnore(this)
        }
        updateBatteryUi()

        previewImage.post { renderPreview() }
        RefreshScheduler.schedulePeriodic(this)
        val snap = SnapshotStore.loadSnapshot(this)
        if (snap.savedAt <= 0L || System.currentTimeMillis() - snap.savedAt > 15L * 60_000L) {
            RefreshScheduler.triggerNow(this)
        }
    }

    /* ====================== 터치 · 투명도 설정 UI ====================== */

    private fun setupSettingsUi() {
        settingsState = WidgetSettings.load(this)

        updatingUi = true
        val checkedId = when (settingsState.cardTouchAction) {
            WidgetSettings.TOUCH_REFRESH -> R.id.radioTouchRefresh
            WidgetSettings.TOUCH_WEB -> R.id.radioTouchWeb
            else -> R.id.radioTouchNone
        }
        radioTouchGroup.check(checkedId)
        seekBgTransparency.max = 100 / WidgetSettings.STEP
        seekCardTransparency.max = 100 / WidgetSettings.STEP
        seekBgTransparency.progress = settingsState.bgTransparency / WidgetSettings.STEP
        seekCardTransparency.progress = settingsState.cardTransparency / WidgetSettings.STEP
        updatingUi = false

        radioTouchGroup.setOnCheckedChangeListener { _, id ->
            if (updatingUi) return@setOnCheckedChangeListener
            val action = when (id) {
                R.id.radioTouchRefresh -> WidgetSettings.TOUCH_REFRESH
                R.id.radioTouchWeb -> WidgetSettings.TOUCH_WEB
                else -> WidgetSettings.TOUCH_NONE
            }
            if (action != settingsState.cardTouchAction) {
                settingsState = settingsState.copy(cardTouchAction = action)
                persistSettings()
                updateSettingLabels()
                // 터치 설정은 저장 후 즉시 위젯에 반영
                handler.removeCallbacks(widgetUpdateRunnable)
                widgetUpdatePending = false
                WidgetUpdater.updateAll(this)
            }
        }

        seekBgTransparency.setOnSeekBarChangeListener(transparencyListener(isBackground = true))
        seekCardTransparency.setOnSeekBarChangeListener(transparencyListener(isBackground = false))

        updateSettingLabels()
    }

    private fun transparencyListener(isBackground: Boolean): SeekBar.OnSeekBarChangeListener {
        return object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (updatingUi) return
                val pct = progress * WidgetSettings.STEP
                settingsState = if (isBackground) {
                    settingsState.copy(bgTransparency = pct)
                } else {
                    settingsState.copy(cardTransparency = pct)
                }
                persistSettings()
                updateSettingLabels()
                renderPreview()
                // 슬라이더를 빠르게 움직일 때는 잠깐 모았다가 위젯을 갱신
                handler.removeCallbacks(widgetUpdateRunnable)
                widgetUpdatePending = true
                handler.postDelayed(widgetUpdateRunnable, 120L)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                if (updatingUi) return
                handler.removeCallbacks(widgetUpdateRunnable)
                widgetUpdatePending = false
                try {
                    WidgetUpdater.updateAll(this@SettingsActivity)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun persistSettings() {
        WidgetSettings.save(this, settingsState)
    }

    private fun touchActionLabel(): String = when (settingsState.cardTouchAction) {
        WidgetSettings.TOUCH_REFRESH -> getString(R.string.main_touch_refresh)
        WidgetSettings.TOUCH_WEB -> getString(R.string.main_touch_web)
        else -> "없음 (기본)"
    }

    private fun updateSettingLabels() {
        val bg = settingsState.bgTransparency
        val card = settingsState.cardTransparency
        bgTransparencyValue.text = getString(R.string.percent_value, bg)
        cardTransparencyValue.text = getString(R.string.percent_value, card)
        previewSummary.text = getString(R.string.preview_summary_fmt, bg, card, touchActionLabel())
    }

    /** 설정 앱 상단 실시간 미리보기: 실제 WidgetRenderer(4×2 컴팩트)를 현재 투명도로 렌더 */
    private fun renderPreview() {
        val w = previewImage.width
        val h = previewImage.height
        if (w <= 0 || h <= 0) return
        try {
            val snap = SnapshotStore.loadSnapshot(this)
            val gaugeViews = WidgetModels.buildGaugeViews(snap)
            val signalViews = WidgetModels.buildSignalViews(snap)
            val minH = (w * 0.52f).toInt()
            val outH = maxOf(h, minH, 1)
            val bmp = WidgetRenderer.renderCompact(this, w, outH, snap, gaugeViews, signalViews, settingsState)
            previewImage.setImageBitmap(bmp)
        } catch (_: Exception) {
        }
    }

    private fun requestPin(provider: Class<*>) {
        val awm = AppWidgetManager.getInstance(this)
        if (awm.isRequestPinAppWidgetSupported) {
            val ok = try {
                awm.requestPinAppWidget(ComponentName(this, provider), null, null)
            } catch (_: Exception) {
                false
            }
            val msg = if (ok) R.string.toast_pin_requested else R.string.toast_pin_failed
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.toast_pin_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
        previewImage.post { renderPreview() }
        // 시스템 허용 창에서 돌아왔을 수 있으므로 배터리 최적화 상태를 다시 읽는다
        updateBatteryUi()
    }

    /** v1.6 배터리 최적화 제외 상태/버튼 갱신 (허용됨 초록 · 미허용 주황 강조) */
    private fun updateBatteryUi() {
        val ok = BatteryOpt.isIgnoring(this)
        batteryStatusText.text = BatteryOpt.statusText(ok)
        batteryStatusText.setTextColor(if (ok) Color.parseColor("#5ee592") else Color.parseColor("#ffb020"))
        btnBatteryOpt.text = BatteryOpt.buttonText(
            ok,
            getString(R.string.main_btn_battery_request),
            getString(R.string.main_btn_battery_settings)
        )
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        // 대기 중인 위젯 갱신이 있으면 화면을 떠나기 전에 반영
        if (widgetUpdatePending) {
            handler.removeCallbacks(widgetUpdateRunnable)
            widgetUpdatePending = false
            try {
                WidgetUpdater.updateAll(this)
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(widgetUpdateRunnable)
        widgetUpdatePending = false
        super.onDestroy()
    }

    private fun updateStatus() {
        val snap = SnapshotStore.loadSnapshot(this)
        val p = SnapshotStore.prefs(this)
        // levels.json tile_exclude 로 하단 타일에서 빠진 상단 신호등(VIX 등)은 표시 개수에서 제외
        val tiles = snap.watchlist.filter { it.key !in snap.levels.tileExclude }
        val observed = tiles.count { snap.quotes.containsKey(it.key) }
        val sb = StringBuilder()
        sb.append("관심 종목 ${tiles.size}개 · 시세 $observed/${tiles.size}개 수신\n")
        sb.append("마지막 갱신: ")
        if (snap.savedAt > 0L) {
            sb.append(fmtFull(snap.savedAt))
            if (WidgetRenderer.isStale(snap.savedAt)) sb.append(" ⚠ 오래됨")
        } else {
            sb.append("아직 없음 (새로고침 중…)")
        }
        statusText.text = sb.toString()

        val sig = StringBuilder()
        for (spec in GaugeMath.SIGNALS) {
            val q = snap.quotes[spec.key]
            sig.append(spec.label).append(" ")
            sig.append(if (q != null) GaugeMath.fmtNum(q.price, 2) else "–")
            sig.append("   ")
        }
        val lastAttempt = p.getLong(SnapshotStore.KEY_LAST_ATTEMPT, 0L)
        val lastOk = p.getBoolean(SnapshotStore.KEY_LAST_OK, false)
        val lastMsg = p.getString(SnapshotStore.KEY_LAST_MSG, "") ?: ""
        val ds = StringBuilder()
        ds.append(sig.toString().trim()).append("\n")
        if (lastAttempt > 0L) {
            ds.append("최근 시도: ").append(fmtTime(lastAttempt))
                .append(if (lastOk) " · 성공" else " · 실패").append("\n")
        }
        if (lastMsg.isNotEmpty()) ds.append(lastMsg).append("\n")
        ds.append("소스: CNBC · Upbit/Bithumb · TradingView · Deribit · GitHub").append("\n")
        ds.append("차트: Yahoo 일중 · 날씨: Open-Meteo(천안) · 뉴스: 연합뉴스 RSS")
        detailText.text = ds.toString()
    }

    private fun fmtFull(ms: Long): String {
        val f = SimpleDateFormat("MM/dd HH:mm:ss", Locale.KOREA)
        f.timeZone = TimeZone.getTimeZone("Asia/Seoul")
        return f.format(Date(ms)) + " KST"
    }

    private fun fmtTime(ms: Long): String {
        val f = SimpleDateFormat("HH:mm:ss", Locale.KOREA)
        f.timeZone = TimeZone.getTimeZone("Asia/Seoul")
        return f.format(Date(ms))
    }
}

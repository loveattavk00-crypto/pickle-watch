package com.dicle.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.dicle.widget.data.GaugeMath
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.widget.DicleCompactWidgetProvider
import com.dicle.widget.widget.DicleFullWidgetProvider
import com.dicle.widget.widget.WidgetRenderer
import com.dicle.widget.widget.WidgetUpdater
import com.dicle.widget.work.RefreshScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var detailText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)
        detailText = findViewById(R.id.detailText)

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
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WidgetUpdater.WEB_URL)))
            } catch (_: Exception) {
            }
        }

        RefreshScheduler.schedulePeriodic(this)
        val snap = SnapshotStore.loadSnapshot(this)
        if (snap.savedAt <= 0L || System.currentTimeMillis() - snap.savedAt > 15L * 60_000L) {
            RefreshScheduler.triggerNow(this)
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
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun updateStatus() {
        val snap = SnapshotStore.loadSnapshot(this)
        val p = SnapshotStore.prefs(this)
        val observed = snap.watchlist.count { snap.quotes.containsKey(it.key) }
        val sb = StringBuilder()
        sb.append("관심 종목 ${snap.watchlist.size}개 · 시세 $observed/${snap.watchlist.size}개 수신\n")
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
        ds.append("소스: CNBC · Upbit/Bithumb · TradingView · Deribit · GitHub")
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

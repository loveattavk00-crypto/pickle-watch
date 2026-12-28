package com.dicle.widget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.dicle.widget.R
import com.dicle.widget.work.RefreshScheduler

/** 위젯 우상단 [↻] 터치 → 즉시 시세 갱신 요청 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        if (intent.action == WidgetUpdater.ACTION_REFRESH) {
            try {
                Toast.makeText(context.applicationContext, R.string.toast_refresh_running, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
            try {
                RefreshScheduler.schedulePeriodic(context)
                RefreshScheduler.triggerNow(context)
            } catch (_: Exception) {
            }
        }
    }
}

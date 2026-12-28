package com.dicle.widget.work

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.dicle.widget.widget.DicleCompactWidgetProvider
import com.dicle.widget.widget.DicleFullWidgetProvider
import java.util.concurrent.TimeUnit

object RefreshScheduler {
    private const val WORK_PERIODIC = "dicle_widget_periodic_refresh"
    private const val WORK_NOW = "dicle_widget_refresh_now"

    /** WorkManager 최소 주기(15분)로 네트워크 연결 시 갱신 */
    fun schedulePeriodic(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** 위젯 [↻] 터치·앱 버튼용 즉시 갱신 (이전 즉시 요청은 교체) */
    fun triggerNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.REPLACE, req)
    }

    /** 마지막 위젯이 제거되면 주기 작업 취소 */
    fun cancelIfNoWidgets(ctx: Context) {
        val app = ctx.applicationContext
        val awm = AppWidgetManager.getInstance(app)
        val compact = awm.getAppWidgetIds(ComponentName(app, DicleCompactWidgetProvider::class.java))
        val full = awm.getAppWidgetIds(ComponentName(app, DicleFullWidgetProvider::class.java))
        if (compact.isEmpty() && full.isEmpty()) {
            WorkManager.getInstance(app).cancelUniqueWork(WORK_PERIODIC)
            WorkManager.getInstance(app).cancelUniqueWork(WORK_NOW)
        }
    }
}

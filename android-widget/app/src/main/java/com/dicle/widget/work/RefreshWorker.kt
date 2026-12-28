package com.dicle.widget.work

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.dicle.widget.data.RefreshEngine
import com.dicle.widget.widget.WidgetUpdater

/**
 * WorkManager 백그라운드 갱신 작업.
 * 실패해도 예외를 밖으로 던지지 않고, 항상 캐시 기준으로 위젯을 다시 그린다.
 */
class RefreshWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        try {
            RefreshEngine.refresh(ctx)
        } catch (_: Throwable) {
        }
        try {
            WidgetUpdater.updateAll(ctx)
        } catch (_: Throwable) {
        }
        return Result.success()
    }
}

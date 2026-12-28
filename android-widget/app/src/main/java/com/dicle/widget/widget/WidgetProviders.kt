package com.dicle.widget.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.work.RefreshScheduler

/**
 * 두 위젯(4×2 컴팩트 · 4×4 전광판) 공통 AppWidgetProvider 동작.
 *  - onUpdate: 캐시로 즉시 그리고, 오래됐으면 WorkManager 즉시 갱신을 건다
 *  - onEnabled: 15분 주기 WorkManager 등록 + 첫 갱신
 *  - onAppWidgetOptionsChanged: 크기 변경에 맞춰 다시 렌더
 *  - onDisabled: 마지막 위젯이 사라지면 주기 작업 취소
 */
abstract class DicleWidgetProviderBase : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateAll(context)
        try {
            val snap = SnapshotStore.loadSnapshot(context)
            if (snap.savedAt <= 0L || System.currentTimeMillis() - snap.savedAt > 5L * 60_000L) {
                RefreshScheduler.triggerNow(context)
            }
            RefreshScheduler.schedulePeriodic(context)
        } catch (_: Exception) {
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        WidgetUpdater.updateAll(context)
    }

    override fun onEnabled(context: Context) {
        try {
            RefreshScheduler.schedulePeriodic(context)
            RefreshScheduler.triggerNow(context)
        } catch (_: Exception) {
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        try {
            RefreshScheduler.cancelIfNoWidgets(context)
        } catch (_: Exception) {
        }
    }

    override fun onDisabled(context: Context) {
        try {
            RefreshScheduler.cancelIfNoWidgets(context)
        } catch (_: Exception) {
        }
    }
}

class DicleCompactWidgetProvider : DicleWidgetProviderBase()

class DicleFullWidgetProvider : DicleWidgetProviderBase()

package com.dicle.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.dicle.widget.R
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.data.WidgetSettings
import kotlin.math.max

object WidgetUpdater {
    const val ACTION_REFRESH = "com.dicle.widget.ACTION_REFRESH"
    const val ACTION_NOOP = "com.dicle.widget.ACTION_NOOP"
    const val WEB_URL = "https://loveattavk00-crypto.github.io/pickle-watch/"

    /** 설치된 모든 컴팩트·전광판 위젯을 마지막 스냅샷으로 다시 그린다 */
    fun updateAll(ctx: Context) {
        val app = ctx.applicationContext
        val snapshot = SnapshotStore.loadSnapshot(app)
        val gaugeViews = WidgetModels.buildGaugeViews(snapshot)
        val signalViews = WidgetModels.buildSignalViews(snapshot)
        val style = WidgetSettings.load(app)
        val awm = AppWidgetManager.getInstance(app)

        try {
            val compactIds = awm.getAppWidgetIds(
                ComponentName(app, DicleCompactWidgetProvider::class.java)
            )
            for (id in compactIds) {
                try {
                    awm.updateAppWidget(
                        id,
                        buildCompactViews(app, id, snapshot, gaugeViews, signalViews, awm, style)
                    )
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }

        try {
            val fullIds = awm.getAppWidgetIds(
                ComponentName(app, DicleFullWidgetProvider::class.java)
            )
            for (id in fullIds) {
                try {
                    awm.updateAppWidget(id, buildFullViews(app, id, snapshot, signalViews, awm, style))
                    awm.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    /** 카드 터치 설정에 따른 PendingIntent. null 이면 아무 동작 안 함(NOOP)을 쓴다. */
    private fun cardTouchIntent(ctx: Context, style: WidgetSettings.State): PendingIntent {
        return when (style.cardTouchAction) {
            WidgetSettings.TOUCH_REFRESH -> refreshIntent(ctx)
            WidgetSettings.TOUCH_WEB -> openWebIntent(ctx)
            else -> noOpIntent(ctx)
        }
    }

    fun buildCompactViews(
        ctx: Context,
        widgetId: Int,
        snapshot: Snapshot,
        gaugeViews: List<GaugeView>,
        signalViews: List<SignalView>,
        awm: AppWidgetManager,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): RemoteViews {
        val opts = awm.getAppWidgetOptions(widgetId)
        var wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        var hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        if (wDp <= 0) wDp = 320
        if (hDp <= 0) hDp = 170
        val dm = ctx.resources.displayMetrics
        var wPx = max((200 * dm.density).toInt(), (wDp * dm.density).toInt()).coerceAtMost(1440)
        var hPx = max((100 * dm.density).toInt(), (hDp * dm.density).toInt()).coerceAtMost(1440)
        // RemoteViews 비트맵 메모리 상한(기기별 6*화면픽셀) 안에 항상 들도록 4MB(1,000,000px)로 제한
        val pixels = wPx.toLong() * hPx.toLong()
        if (pixels > 1_000_000L) {
            val k = kotlin.math.sqrt(1_000_000.0 / pixels.toDouble())
            wPx = max(1, (wPx * k).toInt())
            hPx = max(1, (hPx * k).toInt())
        }
        val bmp = WidgetRenderer.renderCompact(ctx, wPx, hPx, snapshot, gaugeViews, signalViews, style)

        val rv = RemoteViews(ctx.packageName, R.layout.widget_compact)
        rv.setImageViewBitmap(R.id.widget_image, bmp)
        // 제목(Dicle 상황판)은 항상 웹 상황판 열기, 우상단 [↻]는 항상 즉시 새로고침
        rv.setOnClickPendingIntent(R.id.widget_title, openWebIntent(ctx))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refreshIntent(ctx))
        // 종목 영역(4×2 카드·신호등) 터치: 기본 '없음'이면 NOOP → 앱/웹으로 절대 안 튕김
        rv.setOnClickPendingIntent(R.id.widget_image, cardTouchIntent(ctx, style))
        return rv
    }

    fun buildFullViews(
        ctx: Context,
        widgetId: Int,
        snapshot: Snapshot,
        signalViews: List<SignalView>,
        awm: AppWidgetManager,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): RemoteViews {
        val opts = awm.getAppWidgetOptions(widgetId)
        var wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        var hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        if (wDp <= 0) wDp = 320
        if (hDp <= 0) hDp = 560
        val dm = ctx.resources.displayMetrics
        val contentW = max((200 * dm.density).toInt(), ((wDp - 8) * dm.density).toInt())
        val sigH = ctx.resources.getDimensionPixelSize(R.dimen.widget_signals_height)
        val sigBmp = WidgetRenderer.renderSignalsBitmap(ctx, contentW, sigH, signalViews, style, snapshot.levels.theme)

        // 위젯 외곽 배경(라운드 패널)을 배경 투명도에 맞춰 비트맵으로 그림 (외곽만 투명, 내용은 불투명)
        var bgW = max((200 * dm.density).toInt(), (wDp * dm.density).toInt()).coerceAtMost(1600)
        var bgH = max((160 * dm.density).toInt(), (hDp * dm.density).toInt()).coerceAtMost(2400)
        val bgPx = bgW.toLong() * bgH.toLong()
        if (bgPx > 1_000_000L) {
            val k = kotlin.math.sqrt(1_000_000.0 / bgPx.toDouble())
            bgW = max(1, (bgW * k).toInt())
            bgH = max(1, (bgH * k).toInt())
        }
        val bgBmp = WidgetRenderer.renderBackgroundBitmap(ctx, bgW, bgH, style)

        val rv = RemoteViews(ctx.packageName, R.layout.widget_full)
        rv.setImageViewBitmap(R.id.widget_bg, bgBmp)
        rv.setImageViewBitmap(R.id.widget_signals, sigBmp)
        rv.setTextViewText(R.id.widget_updated, WidgetRenderer.updatedLabel(snapshot))

        // 제목(Dicle 상황판)은 항상 웹 상황판 열기, 우상단 [↻]는 항상 즉시 새로고침
        rv.setOnClickPendingIntent(R.id.widget_title, openWebIntent(ctx))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refreshIntent(ctx))

        // 종목 카드·목록·신호등 터치: 기본 '없음'이면 NOOP → 절대 앱/웹으로 안 튕김
        val cardTouch = cardTouchIntent(ctx, style)
        rv.setOnClickPendingIntent(R.id.widget_signals, cardTouch)
        rv.setOnClickPendingIntent(R.id.widget_updated, cardTouch)
        rv.setPendingIntentTemplate(R.id.widget_list, cardTouch)

        val svcIntent = Intent(ctx, DicleFullWidgetService::class.java).apply {
            data = Uri.parse("dicle://fullwidget/$widgetId")
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        rv.setRemoteAdapter(R.id.widget_list, svcIntent)
        rv.setEmptyView(R.id.widget_list, R.id.widget_empty)
        return rv
    }

    fun openWebIntent(ctx: Context): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WEB_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            ctx, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun refreshIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, WidgetActionReceiver::class.java).setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            ctx, 1002, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 터치 동작 '없음'일 때 사용: 아무 것도 하지 않는 브로드캐스트(앱/웹 실행 없음) */
    fun noOpIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, WidgetActionReceiver::class.java).setAction(ACTION_NOOP)
        return PendingIntent.getBroadcast(
            ctx, 1003, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

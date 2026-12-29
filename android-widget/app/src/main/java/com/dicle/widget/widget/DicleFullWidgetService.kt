package com.dicle.widget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.dicle.widget.R
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.data.ThemePalette
import com.dicle.widget.data.WidgetSettings
import kotlin.math.max

/**
 * 4×4 전광판용 스크롤 ListView 어댑터.
 * 한 줄에 종목 카드 2개(2열)를 Bitmap 으로 그려 RemoteViews 에 넣는다.
 * v1.1: 행 높이 48dp 초슬림 + 배경/카드 투명도 설정 반영.
 */
class DicleFullWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        return FullWidgetFactory(applicationContext, widgetId)
    }
}

private class FullWidgetFactory(
    private val ctx: Context,
    private val widgetId: Int
) : RemoteViewsService.RemoteViewsFactory {

    private var rows: List<List<GaugeView?>> = emptyList()
    private var widthPx: Int = 0
    private var heightPx: Int = 0
    private var style: WidgetSettings.State = WidgetSettings.State()
    private var palette: ThemePalette = ThemePalette.DEFAULT

    override fun onCreate() {
    }

    override fun onDataSetChanged() {
        try {
            val dm = ctx.resources.displayMetrics
            var wDp = 320
            if (widgetId >= 0) {
                val awm = AppWidgetManager.getInstance(ctx)
                val o = awm.getAppWidgetOptions(widgetId)
                val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                if (w > 0) wDp = w
            }
            // widget_full.xml 좌우 padding 4dp × 2 = 8dp
            widthPx = max((200 * dm.density).toInt(), ((wDp - 8) * dm.density).toInt())
            heightPx = ctx.resources.getDimensionPixelSize(R.dimen.widget_row_height)
            style = WidgetSettings.load(ctx)

            val snap = SnapshotStore.loadSnapshot(ctx)
            palette = snap.levels.theme
            val views = WidgetModels.buildGaugeViews(snap)
            val list = ArrayList<List<GaugeView?>>()
            var i = 0
            while (i < views.size) {
                val pair = ArrayList<GaugeView?>(2)
                pair.add(views[i])
                pair.add(if (i + 1 < views.size) views[i + 1] else null)
                list.add(pair)
                i += 2
            }
            rows = list
        } catch (_: Exception) {
            rows = emptyList()
        }
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(ctx.packageName, R.layout.widget_full_row)
        try {
            val pair: List<GaugeView?> = rows.getOrNull(position) ?: listOf<GaugeView?>(null, null)
            if (widthPx <= 0 || heightPx <= 0) {
                val dm = ctx.resources.displayMetrics
                widthPx = max((200 * dm.density).toInt(), ((320 - 8) * dm.density).toInt())
                heightPx = ctx.resources.getDimensionPixelSize(R.dimen.widget_row_height)
            }
            val bmp = WidgetRenderer.renderFullRow(ctx, widthPx, heightPx, pair, style, palette)
            rv.setImageViewBitmap(R.id.row_image, bmp)
        } catch (_: Exception) {
        }
        rv.setOnClickFillInIntent(R.id.row_image, Intent())
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun hasStableIds(): Boolean = false
    override fun getItemId(position: Int): Long = position.toLong()
    override fun onDestroy() {
    }
}

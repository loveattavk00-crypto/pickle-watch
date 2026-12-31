package com.dicle.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.TypedValue
import android.widget.RemoteViews
import com.dicle.widget.R
import com.dicle.widget.data.Snapshot
import com.dicle.widget.data.SnapshotStore
import com.dicle.widget.data.WidgetSettings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object WidgetUpdater {
    const val ACTION_REFRESH = "com.dicle.widget.ACTION_REFRESH"
    const val ACTION_NOOP = "com.dicle.widget.ACTION_NOOP"
    const val WEB_URL = "https://loveattavk00-crypto.github.io/pickle-watch/"

    /** v1.4 4×4 대시보드 하단 뉴스 헤드라인 줄 id (위에서부터 4줄) */
    val NEWS_IDS = intArrayOf(
        R.id.widget_news_0,
        R.id.widget_news_1,
        R.id.widget_news_2,
        R.id.widget_news_3
    )

    /** 설치된 모든 컴팩트·대시보드 위젯을 마지막 스냅샷으로 다시 그린다 */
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
                    awm.updateAppWidget(id, buildFullViews(app, id, snapshot, awm, style))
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
        rv.setOnClickPendingIntent(R.id.widget_clock, cardTouchIntent(ctx, style))
        return rv
    }

    /**
     * v1.4 4×4 대시보드:
     *  - 왼쪽: 날씨 Bitmap + 대형 TextClock(시간/분) + 날짜 TextClock
     *  - 오른쪽: 코스피·나스닥·S&P500·VIX·삼성전자·앤트로픽 6줄 스파크라인 Bitmap
     *  - 하단: 뉴스 헤드라인 4줄 (제목만, 줄마다 원문 URL PendingIntent)
     */
    fun buildFullViews(
        ctx: Context,
        widgetId: Int,
        snapshot: Snapshot,
        awm: AppWidgetManager,
        style: WidgetSettings.State = WidgetSettings.load(ctx)
    ): RemoteViews {
        val opts = awm.getAppWidgetOptions(widgetId)
        var wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).toFloat()
        var hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).toFloat()
        if (wDp <= 0f) wDp = 320f
        if (hDp <= 0f) hDp = 320f
        val dm = ctx.resources.displayMetrics
        val d = dm.density
        val m = DashboardLayout.metrics(wDp, hDp)

        // 1) 위젯 외곽 배경(라운드 패널) — 배경 투명도 반영, 최대 100만 px
        var bgW = max((200 * d).toInt(), (wDp * d).toInt()).coerceAtMost(1600)
        var bgH = max((160 * d).toInt(), (hDp * d).toInt()).coerceAtMost(2400)
        val bgPx = bgW.toLong() * bgH.toLong()
        if (bgPx > 1_000_000L) {
            val k = kotlin.math.sqrt(1_000_000.0 / bgPx.toDouble())
            bgW = max(1, (bgW * k).toInt())
            bgH = max(1, (bgH * k).toInt())
        }
        val bgBmp = WidgetRenderer.renderBackgroundBitmap(ctx, bgW, bgH, style)

        // 2) 왼쪽 날씨 Bitmap — widget_full.xml 왼쪽 패널의 padding 2dp(안쪽 4dp) 안 실제 ImageView 크기에 정확히 맞춰
        //    fitXY 로 늘일 때 글자가 찌그러지지 않게 한다(v1.6.1)
        val weatherWpx = max(1, ((m.leftW - 4f) * d).roundToInt())
        val weatherHpx = max(1, (((m.topH - 4f) * DashboardLayout.WEATHER_FRAC) * d).roundToInt())
        val weatherBmp = DashboardRenderer.renderWeather(ctx, weatherWpx, weatherHpx, snapshot.weather, style)

        // 3) 오른쪽 시장 패널 Bitmap (지수 4 + 삼성전자·앤트로픽 2 + 스파크라인)
        val marketWpx = max(1, (m.rightW * d).roundToInt())
        val marketHpx = max(1, (m.topH * d).roundToInt())
        val rows = WidgetModels.buildMarketRows(snapshot)
        val marketBmp = DashboardRenderer.renderMarketPanel(ctx, marketWpx, marketHpx, rows, style)

        val rv = RemoteViews(ctx.packageName, R.layout.widget_full)
        rv.setImageViewBitmap(R.id.widget_bg, bgBmp)
        rv.setImageViewBitmap(R.id.widget_weather, weatherBmp)
        rv.setImageViewBitmap(R.id.widget_market, marketBmp)
        rv.setTextViewText(R.id.widget_updated, WidgetRenderer.updatedLabel(snapshot))

        // 4) TextClock 글자 크기: 위젯 크기에 맞춰 시간/분 2줄을 최대한 크게
        rv.setTextViewTextSize(R.id.widget_clock, TypedValue.COMPLEX_UNIT_DIP, m.clockFontDp)
        rv.setTextViewTextSize(R.id.widget_date, TypedValue.COMPLEX_UNIT_DIP, (m.dateH * 0.72f).coerceIn(8f, 20f))

        // 5) 헤더: 제목 터치=웹, [↻]=즉시 새로고침
        rv.setOnClickPendingIntent(R.id.widget_title, openWebIntent(ctx))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refreshIntent(ctx))

        // 시계·날씨·시장 패널 터치: 카드 터치 설정(기본 '없음' → NOOP, 앱/웹 안 튕김)
        val cardTouch = cardTouchIntent(ctx, style)
        rv.setOnClickPendingIntent(R.id.widget_clock, cardTouch)
        rv.setOnClickPendingIntent(R.id.widget_date, cardTouch)
        rv.setOnClickPendingIntent(R.id.widget_weather, cardTouch)
        rv.setOnClickPendingIntent(R.id.widget_market, cardTouch)

        // 6) 하단 뉴스 헤드라인: 제목만 크게, 줄마다 원문 URL 로 브라우저 열기
        rv.setTextViewTextSize(R.id.widget_news_title, TypedValue.COMPLEX_UNIT_DIP, m.newsTitleFontDp)
        rv.setOnClickPendingIntent(R.id.widget_news_title, openWebIntent(ctx))
        val news = snapshot.news
        for (i in NEWS_IDS.indices) {
            val id = NEWS_IDS[i]
            val item = news.getOrNull(i)
            if (item != null && item.title.isNotBlank() && item.link.startsWith("http")) {
                rv.setTextViewText(id, "• " + item.title)
                rv.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, m.newsFontDp)
                rv.setOnClickPendingIntent(id, newsIntent(ctx, i, item.link))
            } else {
                rv.setTextViewText(id, if (i == 0) ctx.getString(R.string.widget_news_loading) else "")
                rv.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, m.newsFontDp)
                rv.setOnClickPendingIntent(id, openWebIntent(ctx))
            }
        }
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

    /** 뉴스 헤드라인 i 번째 줄 → 원문 기사 URL 을 기본 브라우저로 연다 */
    fun newsIntent(ctx: Context, index: Int, url: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        return PendingIntent.getActivity(
            ctx, 2100 + index, intent,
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

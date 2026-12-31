package com.dicle.widget

import com.dicle.widget.data.WeatherInfo
import com.dicle.widget.widget.ClockPanelLayout
import com.dicle.widget.widget.DashboardLayout
import com.dicle.widget.widget.DashboardRenderer
import com.dicle.widget.widget.MarketRowSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.6.1: 시세 카드 겹침·잘림 0건 검증(순수 레이아웃 계산) · 날씨 4줄 자동 축소 · 왼쪽 35%/오른쪽 65%
 * 레이아웃 · 전체화면 탁상시계(sensorLandscape 런처) 매니페스트 계약.
 */
class DashboardV161Test {

    /* ====================== 보수적 글자 폭 추정 (단위: em) ====================== */

    private fun emWidth(text: String, mono: Boolean): Float {
        var em = 0f
        for (ch in text) {
            em += when {
                ch == ' ' -> if (mono) 0.60f else 0.28f
                ch in '가'..'힣' || ch in 'ㄱ'..'ㅎ' || ch in 'ㅏ'..'ㅣ' -> 1.0f
                ch == '▲' || ch == '▼' -> 1.0f
                ch == '…' -> 1.0f
                ch == '·' -> 0.50f
                ch == '°' -> 0.45f
                ch == '%' -> 0.85f
                ch == '$' -> 0.60f
                ch.isDigit() -> if (mono) 0.60f else 0.56f
                ch in 'A'..'Z' -> if (mono) 0.60f else 0.64f
                ch in 'a'..'z' -> if (mono) 0.60f else 0.52f
                ch == ',' || ch == '.' || ch == ':' -> if (mono) 0.60f else 0.28f
                ch == '+' || ch == '-' || ch == '&' -> 0.60f
                mono -> 0.60f
                else -> 0.58f
            }
        }
        return em
    }

    private fun estW(text: String, sizePx: Float, mono: Boolean): Float =
        emWidth(text, mono) * sizePx

    /** 실제 폭 = 사용자 캡처(폴드 4×4)와 같은 값들을 포함한 6줄 */
    private val mockRows: List<List<String>> = listOf(
        listOf("코스피", "▼ 1.16%", "5,177.80", ""),
        listOf("나스닥", "▼ 0.83%", "24,743.62", ""),
        listOf("S&P500", "▼ 0.84%", "7,332.06", ""),
        listOf("VIX 공포", "▲ 9.52%", "16.86", "VK 41.49"),
        listOf("삼성전자", "▲ 1.34%", "176,100원", ""),
        listOf("앤트로픽", "▲ 2.13%", "$153.24", "")
    )

    private fun layoutCard(x: Float, y: Float, w: Float, h: Float, d: Float, row: List<String>): MarketRowSpec.Metrics {
        val nameW = estW(row[0], MarketRowSpec.nameBasePx(h, d), false)
        val chgW = estW(row[1], MarketRowSpec.chgBasePx(h, d), true)
        val valW = estW(row[2], MarketRowSpec.valueBasePx(h, d), true)
        val subW = if (row[3].isEmpty()) 0f else estW(row[3], MarketRowSpec.subBasePx(h, d), true)
        return MarketRowSpec.compute(x, y, w, h, d, nameW, chgW, valW, subW)
    }

    private fun assertRowClean(tag: String, m: MarketRowSpec.Metrics, row: List<String>) {
        // 1) 텍스트 열과 스파크라인 열이 완전히 분리 — 겹침 0
        assertTrue("$tag ${row[0]}: textRight<=sparkLeft", m.textRight <= m.sparkLeft + 0.01f)
        assertTrue("$tag ${row[0]}: textLeft < textRight", m.textLeft < m.textRight)
        assertTrue("$tag ${row[0]}: spark width > 0", m.sparkWidth >= 20f)

        // 2) 최종 글자 크기로 잰 폭 합이 텍스트 열 안에 들어간다 — 잘림(`…`) 없음
        val nw = estW(row[0], m.nameFontPx, false)
        val cw = estW(row[1], m.chgFontPx, true)
        val vw = estW(row[2], m.valueFontPx, true)
        val sw = if (row[3].isEmpty()) 0f else estW(row[3], m.subFontPx, true)
        val need1 = if (cw > 0f) nw + m.gap + cw else nw
        val need2 = if (sw > 0f) vw + m.gap + sw else vw
        assertTrue("$tag ${row[0]}: line1 $need1 > ${m.textWidth}", need1 <= m.textWidth + 0.5f)
        assertTrue("$tag ${row[0]}: line2 $need2 > ${m.textWidth}", need2 <= m.textWidth + 0.5f)

        // 3) 이름 박스와 등락률 박스 / 현재가 박스와 보조값 박스가 같은 x 를 침범하지 않는다
        assertTrue("$tag ${row[0]}: name box vs chg box", nw <= m.nameMaxW(cw) + 0.5f)
        assertTrue("$tag ${row[0]}: value box vs sub box", vw <= m.valueMaxW(sw) + 0.5f)

        // 4) 자동 축소여도 글자는 충분히 크게 유지된다
        assertTrue("$tag ${row[0]}: fit=${m.fit}", m.fit >= 0.70f)
        assertTrue("$tag ${row[0]}: nameFont=${m.nameFontPx}", m.nameFontPx >= 8f)
    }

    /** 4×4 위젯의 실제 시세 패널 카드 크기 (DashboardLayout.metrics 와 widget_full.xml 비율 동일) */
    private fun widgetCardBox(wDp: Float, hDp: Float, d: Float): FloatArray {
        val m = DashboardLayout.metrics(wDp, hDp)
        val rowW = (m.rightW - 6f) * d
        val rowH = ((m.topH - 6f - 2.5f * 5f) / 6f) * d
        return floatArrayOf(rowW, rowH)
    }

    @Test
    fun marketRowsNeverOverlapOrTruncateOnFold4x4Widget() {
        // 폴드 4×4 실측 비율(≈360×554dp)부터 최소 크기(250×320dp)까지
        val sizes = listOf(360f to 554f, 340f to 520f, 320f to 480f, 300f to 400f, 250f to 320f)
        for ((wd, hd) in sizes) {
            for (d in listOf(1f, 2.75f)) {
                val (rw, rh) = widgetCardBox(wd, hd, d).let { it[0] to it[1] }
                for (row in mockRows) {
                    val m = layoutCard(0f, 0f, rw, rh, d, row)
                    assertRowClean("widget ${wd}x$hd d=$d", m, row)
                    assertTrue("widget ${wd}x$hd: sparkRight<=cardW", m.sparkRight <= rw + 0.01f)
                    assertTrue("widget ${wd}x$hd: textLeft within card", m.textLeft < rw * 0.5f)
                }
            }
        }
    }

    @Test
    fun marketRowsNeverOverlapOrTruncateInTabletLandscapeApp() {
        // 전체화면 앱 오른쪽 패널(65% 폭): 1024×600@2x(512×300dp), 1280×800@2x(640×400dp), 1024×600@1x
        val cases = listOf(
            Triple(512f, 300f, 2f),
            Triple(640f, 400f, 2f),
            Triple(1024f, 600f, 1f),
            Triple(1280f, 800f, 1f)
        )
        for ((wDp, hDp, d) in cases) {
            val rootPad = 12f
            val gap = 4f
            val bodyW = wDp - rootPad
            val rightW = (bodyW - gap) * 0.65f
            val bodyH = (hDp - rootPad) / 1.40f      // news weight 0.40 : body 1.0
            val rowW = (rightW - 6f) * d
            val rowH = ((bodyH - 6f - 2.5f * 5f) / 6f) * d
            assertTrue("rowH=$rowH", rowH > 15f * d)
            for (row in mockRows) {
                val m = layoutCard(0f, 0f, rowW, rowH, d, row)
                assertRowClean("tablet ${wDp}x$hDp d=$d", m, row)
                // 넓은 태블릿에선 축소 없이 기본 크기 그대로 (fit == 1)
                assertEquals("tablet ${wDp}x$hDp ${row[0]} fit", 1f, m.fit, 0.001f)
            }
        }
    }

    @Test
    fun marketRowSparklineTakesAtMostThirtyPercent() {
        val m = MarketRowSpec.compute(0f, 0f, 300f, 50f, 1f, 60f, 80f, 100f, 0f)
        assertTrue("spark ${m.sparkWidth} > 30% of 300", m.sparkWidth <= 300f * MarketRowSpec.SPARK_FRAC + 0.01f)
        assertEquals(0.30f, MarketRowSpec.SPARK_FRAC, 0.0001f)
        assertEquals(0.35f, DashboardLayout.LEFT_WEIGHT, 0.0001f)
        assertEquals(0.65f, DashboardLayout.RIGHT_WEIGHT, 0.0001f)
    }

    /* ====================== 왼쪽 날씨 4줄 — 잘림 0 ====================== */

    private fun weatherLine2(w: WeatherInfo): String =
        "천안 최고 ${DashboardRenderer.fmtTemp(w.tmax)} · 최저 ${DashboardRenderer.fmtTemp(w.tmin)}"

    private fun weatherLine2Short(w: WeatherInfo): String =
        "최고 ${DashboardRenderer.fmtTemp(w.tmax)} · 최저 ${DashboardRenderer.fmtTemp(w.tmin)}"

    @Test
    fun weatherLinesNeverClippedOnNarrowWeatherBlock() {
        val w = WeatherInfo(tempC = 4.2, code = 0, tmax = 4.2, tmin = -5.1, pm10 = 11, pm25 = 9)
        val sizes = listOf(360f to 554f, 340f to 520f, 320f to 480f, 300f to 400f, 250f to 320f)
        for ((wd, hd) in sizes) {
            val m = DashboardLayout.metrics(wd, hd)
            // 왼쪽 패널 안쪽: 패널 패딩 2dp×2, 날씨 블록 자체 좌우 여백 5.5%×2
            val panelInner = (m.leftW - 4f)
            val innerW = panelInner * 0.89f
            val wh = (m.topH - 4f) * DashboardLayout.WEATHER_FRAC

            // 2줄: '천안'을 포함해 60% 이상 크기를 유지할 때만 전체 문장, 아니면 짧은 문장 (렌더러와 같은 규칙)
            val p2 = wh * 0.175f
            val fullW = estW(weatherLine2(w), p2, false)
            val line2 = if (fullW * 0.60f <= innerW) weatherLine2(w) else weatherLine2Short(w)
            val w2 = estW(line2, p2, false)
            val scale2 = innerW / w2
            assertTrue("${wd}x$hd weather line2 '$line2' scale=$scale2", scale2 >= 0.42f)

            // 3줄: 미세, 4줄: 초미세
            val p3 = wh * 0.16f
            val line3 = "미세 ${w.pm10} ${DashboardRenderer.pmGrade10(w.pm10)}"
            val line4 = "초미세 ${w.pm25} ${DashboardRenderer.pmGrade25(w.pm25)}"
            val scale3 = innerW / estW(line3, p3, false)
            val scale4 = innerW / estW(line4, p3, false)
            assertTrue("${wd}x$hd line3 '$line3' scale=$scale3", scale3 >= 0.60f)
            assertTrue("${wd}x$hd line4 '$line4' scale=$scale4", scale4 >= 0.60f)

            // 1줄: 아이콘 + 기온(+ 여유 있으면 날씨 이름)
            val iconEm = 1.25f
            val iconW = wh * 0.30f * iconEm
            val tempAvail = (innerW - iconW - wd * 0.03f).coerceAtLeast(1f)
            val tempW = estW("+4°", wh * 0.40f, true)
            val tempScale = minOf(1f, tempAvail / tempW)
            assertTrue("${wd}x$hd temp scale=$tempScale", tempScale >= 0.45f)
        }
    }

    /* ====================== 전체화면 탁상시계 왼쪽 패널 시계 크기 ====================== */

    @Test
    fun clockPanelFillsTabletLandscapeLeftPanel() {
        // 1024×600@2x(512×300dp) · 1280×800@2x(640×400dp) · 1024×600@1x · 1280×800@1x
        val cases = listOf(
            Triple(512f, 300f, 2f),
            Triple(640f, 400f, 2f),
            Triple(1024f, 600f, 1f),
            Triple(1280f, 800f, 1f)
        )
        for ((wDp, hDp, d) in cases) {
            val leftW = (wDp - 12f - 4f) * 0.35f
            val bodyH = (hDp - 12f) / 1.40f
            val m = ClockPanelLayout.metrics(leftW, bodyH)
            val innerW = (leftW * (1f - 2f * ClockPanelLayout.SIDE_PAD_FRAC)) * d
            val textW = m.clockFontDp * d * ClockPanelLayout.TOTAL_EM
            assertTrue("${wDp}x$hDp clock font=${m.clockFontDp}", m.clockFontDp >= 48f)
            assertTrue("${wDp}x$hDp clock textW=$textW <= innerW=$innerW", textW <= innerW + 0.01f)
            // 세 영역(날씨 + 시계 + 날짜)이 패널 높이를 꽉 채운다
            assertEquals(hDp * 0f + bodyH, m.weatherH + m.clockH + m.dateH, 0.01f)
            assertTrue(m.dateFontDp >= 10f)
        }
    }

    /* ====================== 런처 = DashboardActivity · 가로 고정 ====================== */

    private fun projectFile(relative: String): File? {
        val cands = listOf(File(relative), File("app/$relative"), File("../$relative"))
        return cands.firstOrNull { it.exists() }
    }

    @Test
    fun manifestLaunchesClockDashboardInSensorLandscape() {
        val f = projectFile("src/main/AndroidManifest.xml")
        assertNotNull("AndroidManifest.xml not found (cwd=${File(".").absolutePath})", f)
        val xml = f!!.readText()

        val dashStart = xml.indexOf(".DashboardActivity")
        assertTrue("DashboardActivity missing", dashStart > 0)
        val dashOpen = xml.lastIndexOf("<activity", dashStart)
        val dashClose = xml.indexOf("</activity>", dashStart)
        assertTrue(dashClose > dashOpen)
        val dashBlock = xml.substring(dashOpen, dashClose)
        assertTrue("DashboardActivity must be sensorLandscape", dashBlock.contains("sensorLandscape"))
        assertTrue("DashboardActivity must be the LAUNCHER", dashBlock.contains("android.intent.category.LAUNCHER"))
        assertTrue("DashboardActivity exported", dashBlock.contains("android:exported=\"true\""))

        val mainIdx = xml.indexOf(".MainActivity")
        assertTrue("MainActivity missing", mainIdx > 0)
        val mainOpen = xml.lastIndexOf("<activity", mainIdx)
        val mainEnd = xml.indexOf("/>", mainIdx)
        val mainBlock = xml.substring(mainOpen, mainEnd)
        assertFalse("MainActivity(웹)는 런처가 아니어야 한다", mainBlock.contains("LAUNCHER"))
        assertTrue("MainActivity exported=false", mainBlock.contains("android:exported=\"false\""))
    }

    @Test
    fun widgetFullXmlWeightsMatchDashboardLayout() {
        val f = projectFile("src/main/res/layout/widget_full.xml")
        assertNotNull("widget_full.xml not found", f)
        val xml = f!!.readText()
        assertTrue(xml.contains("android:layout_weight=\"0.35\""))
        assertTrue(xml.contains("android:layout_weight=\"0.65\""))
        assertTrue(xml.contains("android:layout_weight=\"0.36\""))
        assertTrue(xml.contains("android:layout_weight=\"0.56\""))
    }
}

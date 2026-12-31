package com.dicle.widget.data

/**
 * DicleWidget v1.6 — 위젯 뉴스 헤드라인 잡뉴스 필터.
 *
 * 연합뉴스 RSS 에는 [인사]·부고·동정·기부·사회공헌·모집·채용 같은 단순 인사·기부·행사 잡뉴스가
 * 섞여 위젯 4줄을 차지한다. 주식·경제·실적·공시·정책·기술 핵심 뉴스만 남기도록 제목 키워드로 거른다.
 * 모든 항목이 걸러져 0건이 되면 원본을 그대로 돌려줘 뉴스 칸이 비지 않게 한다(폴백).
 */
object NewsFilter {

    /** 제목에 이 조각이 들어가면 잡뉴스로 보고 제외한다 */
    val BLACKLIST: List<String> = listOf(
        "[인사]", "인사]",
        "부고", "동정", "기부", "나눔", "사회공헌", "봉사", "캠페인",
        "모집", "선발", "채용", "취임", "임명", "승진", "전보",
        "화환", "장학", "후원", "위촉", "표창", "훈포장", "명예"
    )

    /** 잡뉴스 여부 (제목이 비어 있으면 표시할 것이 없으므로 제외) */
    fun isJunk(title: String): Boolean {
        val t = title.trim()
        if (t.isEmpty()) return true
        return BLACKLIST.any { t.contains(it) }
    }

    /**
     * 잡뉴스를 제외한 앞 `limit` 건.
     * 남는 뉴스가 0건이면(전부 잡뉴스) 원본 앞 `limit` 건을 그대로 돌려준다.
     */
    fun filter(items: List<NewsItem>, limit: Int): List<NewsItem> {
        if (items.isEmpty() || limit <= 0) return emptyList()
        val kept = items.filter { !isJunk(it.title) }
        if (kept.isEmpty()) return items.take(limit)
        return kept.take(limit)
    }
}

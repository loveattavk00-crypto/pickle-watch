package com.dicle.widget.data

data class WatchItem(
    val key: String,
    val name: String,
    val source: String = "",
    val symbol: String = "",
    val unit: String = "",
    val target: Double? = null,
    val stop: Double? = null,
    val breakout: Double? = null,
    val alertPctBelow: Double? = null,
    val invertWave: Boolean = false,
    val waveMode: String = ""
)

data class Quote(
    val price: Double,
    val prev: Double? = null,
    val pct: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val src: String = "",
    val time: Long = 0L,
    val delayed: Boolean = false
)

data class Levels(
    val breakout: Map<String, Double> = emptyMap()
)

data class GaugeModel(
    val mode: String,
    val pct: Double,
    val pos: Double,
    val stopPos: Double? = null,
    val targetPos: Double? = null,
    val brkPos: Double? = null,
    val autoLabel: String? = null,
    val stop: Double? = null,
    val target: Double? = null,
    val brk: Double? = null,
    val price: Double = 0.0
)

data class Snapshot(
    val watchlist: List<WatchItem>,
    val levels: Levels,
    val quotes: Map<String, Quote>,
    val savedAt: Long = 0L
)

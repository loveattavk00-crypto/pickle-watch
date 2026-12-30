package com.dicle.widget.data

import android.content.Context
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * watchlist.json / levels.json + 공개 시세를 병렬로 받아
 * 마지막 정상 스냅샷 위에 병합해 저장한다.
 * 일부 소스가 실패해도 이전 캐시 값을 그대로 유지한다.
 */
object RefreshEngine {

    const val WATCHLIST_URL = "https://raw.githubusercontent.com/loveattavk00-crypto/pickle-watch/main/watchlist.json"
    const val LEVELS_URL = "https://raw.githubusercontent.com/loveattavk00-crypto/pickle-watch/main/levels.json"

    @Synchronized
    fun refresh(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val p = SnapshotStore.prefs(app)

        // 1) 관심 종목 목록 / 기준선 파일
        var watchlistJson: String? = null
        var levelsJson: String? = null
        try {
            val text = QuoteFetcher.get(WATCHLIST_URL, 10000)
            if (SnapshotStore.parseWatchlist(text).isNotEmpty()) watchlistJson = text
        } catch (_: Exception) {
        }
        try {
            val text = QuoteFetcher.get(LEVELS_URL, 10000)
            JSONObject(text) // 유효한 JSON 객체인지 확인
            SnapshotStore.parseLevels(text)
            levelsJson = text
        } catch (_: Exception) {
        }

        val wlRaw = watchlistJson
            ?: p.getString(SnapshotStore.KEY_WATCHLIST, null)
            ?: SnapshotStore.readAsset(app, "default_watchlist.json")
        val wl = try {
            SnapshotStore.parseWatchlist(wlRaw)
        } catch (_: Exception) {
            emptyList()
        }

        // 2) 공개 시세 병렬 수집
        val fresh = Collections.synchronizedMap(HashMap<String, Quote>())
        val hv20Holder = AtomicReference<Double?>(null)
        // v1.4 — 스파크라인 시계열 · 날씨 · 뉴스 헤드라인
        val sparkFresh = Collections.synchronizedMap(HashMap<String, SparkSeries>())
        val weatherHolder = AtomicReference<WeatherInfo?>(null)
        val newsHolder = AtomicReference<List<NewsItem>>(emptyList())
        // 업비트 코인은 watchlist.json 의 source == "upbit" 종목을 동적으로 모아 호출한다 (KRW-BTC·KRW-AVAX·KRW-XRP …)
        val upbitItems = wl.filter { it.source.equals("upbit", ignoreCase = true) && it.symbol.isNotBlank() }
        val pool = Executors.newFixedThreadPool(6)
        try {
            val tasks = ArrayList<Callable<Unit>>()
            tasks.add(Callable {
                try {
                    fresh.putAll(QuoteFetcher.fetchCnbc())
                } catch (_: Exception) {
                }
            })
            tasks.add(Callable {
                if (upbitItems.isEmpty()) return@Callable
                try {
                    val u = QuoteFetcher.fetchUpbit(upbitItems)
                    fresh.putAll(u)
                } catch (_: Exception) {
                    try {
                        fresh.putAll(QuoteFetcher.fetchBithumb(upbitItems))
                    } catch (_: Exception) {
                    }
                }
            })
            tasks.add(Callable {
                try {
                    QuoteFetcher.fetchDvol()?.let { fresh["BTC_DVOL"] = it }
                } catch (_: Exception) {
                }
            })
            tasks.add(Callable {
                try {
                    hv20Holder.set(QuoteFetcher.fetchHv20())
                } catch (_: Exception) {
                }
            })
            // v1.4 스파크라인 (지수 4 + 삼성전자·앤트로픽 2)
            for (spec in QuoteFetcher.SPARKS) {
                tasks.add(Callable {
                    try {
                        val s = QuoteFetcher.fetchSpark(spec.symbol)
                        if (s != null) sparkFresh[spec.key] = s
                    } catch (_: Exception) {
                    }
                })
            }
            // v1.4 날씨 (Open-Meteo) · 뉴스 헤드라인 (연합뉴스 RSS)
            tasks.add(Callable {
                try {
                    val w = QuoteFetcher.fetchWeather()
                    if (w != null) weatherHolder.set(w)
                } catch (_: Exception) {
                }
            })
            tasks.add(Callable {
                try {
                    val n = QuoteFetcher.fetchNews()
                    if (n.isNotEmpty()) newsHolder.set(n)
                } catch (_: Exception) {
                }
            })
            for (item in wl) {
                val sym = QuoteFetcher.tvSymbol(item) ?: continue
                tasks.add(Callable {
                    try {
                        val q = QuoteFetcher.fetchTradingView(item, sym)
                        if (q != null) fresh[item.key] = q
                    } catch (_: Exception) {
                    }
                })
            }
            val futures = tasks.map { pool.submit(it) }
            for (f in futures) {
                try {
                    f.get(25, TimeUnit.SECONDS)
                } catch (_: Exception) {
                    f.cancel(true)
                }
            }
        } finally {
            pool.shutdownNow()
        }

        // 3) 이전 캐시 위에 새 시세 병합
        val merged = HashMap<String, Quote>()
        merged.putAll(SnapshotStore.loadQuotes(app))
        merged.putAll(fresh)

        val now = System.currentTimeMillis()
        val filesOk = watchlistJson != null || levelsJson != null
        val newWeather = weatherHolder.get()
        val newNews = newsHolder.get()
        val sparksOk = sparkFresh.isNotEmpty()
        val anySuccess = fresh.isNotEmpty() || filesOk || sparksOk || newWeather != null || newNews.isNotEmpty()
        val msg = if (anySuccess) {
            val sb = StringBuilder()
            sb.append("시세 ${fresh.size}개 수신")
            if (watchlistJson != null) sb.append(" · 관심종목 갱신")
            if (levelsJson != null) sb.append(" · 기준선 갱신")
            if (sparksOk) sb.append(" · 차트 ${sparkFresh.size}")
            if (newWeather != null) sb.append(" · 날씨")
            if (newNews.isNotEmpty()) sb.append(" · 뉴스 ${newNews.size}")
            sb.toString()
        } else {
            "수신 실패 — 마지막 정상 캐시 유지"
        }

        val editor = p.edit()
        if (watchlistJson != null) editor.putString(SnapshotStore.KEY_WATCHLIST, watchlistJson)
        if (levelsJson != null) editor.putString(SnapshotStore.KEY_LEVELS, levelsJson)
        if (fresh.isNotEmpty()) editor.putString(SnapshotStore.KEY_QUOTES, SnapshotStore.encodeQuotes(merged))
        if (sparksOk) {
            val mergedSparks = HashMap<String, SparkSeries>()
            mergedSparks.putAll(SnapshotStore.loadSparks(p.getString(SnapshotStore.KEY_SPARKS, null)))
            mergedSparks.putAll(sparkFresh)
            editor.putString(SnapshotStore.KEY_SPARKS, SnapshotStore.encodeSparks(mergedSparks))
        }
        if (newWeather != null && newWeather.tempC.isFinite()) {
            editor.putString(SnapshotStore.KEY_WEATHER, SnapshotStore.encodeWeather(newWeather))
        }
        if (newNews.isNotEmpty()) {
            editor.putString(SnapshotStore.KEY_NEWS, SnapshotStore.encodeNews(newNews))
        }
        val hv20 = hv20Holder.get()
        if (hv20 != null && hv20.isFinite() && hv20 > 0.0) {
            editor.putString(SnapshotStore.KEY_HV20, hv20.toString())
        } else {
            // HV20 수신 실패 → signals.vkospi_hv20_fallback 사용 (캐시된 보정값은 지운다)
            editor.remove(SnapshotStore.KEY_HV20)
        }
        editor.putLong(SnapshotStore.KEY_LAST_ATTEMPT, now)
        editor.putBoolean(SnapshotStore.KEY_LAST_OK, anySuccess)
        editor.putString(SnapshotStore.KEY_LAST_MSG, msg)
        if (fresh.isNotEmpty()) editor.putLong(SnapshotStore.KEY_SAVED_AT, now)
        editor.apply()

        return anySuccess
    }
}

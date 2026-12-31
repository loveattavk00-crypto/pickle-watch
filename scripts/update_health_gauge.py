#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Dicle 5칸 체력 게이지 자동 재계산기 — GitHub Actions 무인 실행 (0원 · 공개 API만 · 토큰 0).

가격·통계는 모두 공개 시세만 사용한다. 보유수량·평단가·계좌 정보·개인정보는 절대 넣지 않는다.

실행 (저장소 루트에서):
    python scripts/update_health_gauge.py --root .

입력 (저장소 루트):
    watchlist.json     감시 목록 (키·심볼·source·unit·target·stop …)
    levels.json        돌파선(breakout) 맵
    health_gauge.json  직전 결과 (실패한 종목은 이 값 그대로 보존 · 변경 없으면 파일 무수정)

공개 데이터 소스 (모두 인증 불필요):
    한국 주식 · 코스피 : Naver fchart 일봉 400개 (OHLC) + Naver 모바일 integration (밸류·수급, 참고용)
    미국 주식·지수·ETF·환율·금·금리 : Yahoo Finance chart v8 일봉 2년
    미국 개별주 밸류(참고용) : Naver world basic
    코인 : Upbit 일봉 캔들 200개

공식 (v2 · 사용자 승인 — 기존 build_health_gauge_ma20.py 와 동일):
    z3_center   = MA20 (최근 20거래일 종가 단순평균)
    z1_stop     = z3 × (1 − 6%)
    z2_shakeout = z3 × (1 − 3.5%)
    z4_p75      = z3 × (1 + p75_gain)   ← 최근 129거래일 (daily_high ÷ MA20_prev − 1) 분포 p75 (클램프)
    z5_p90      = z3 × (1 + p90_gain)   ← 같은 분포 p90 (클램프 · z5 ≥ z4 × 1.02 보장)
    SOXL/SOXS   : 기초지수 ^SOX MA20 5칸 경계를 현재가 기준 3배 단기 환산(SOXS 는 역방향)으로 연동

부분 실패 처리:
    · 종목별 fetch/계산을 격리한다 — 한 종목이 실패해도 직전 health_gauge.json 항목을 그대로 보존한다.
    · 직전 값도 없고 새로 계산도 실패한 종목만 건너뛴다(경고 로그).
    · 결과가 직전 파일과 같으면(updated_at 제외) 파일을 쓰지 않는다 → workflow 가 커밋을 건너뛴다.
"""
import argparse
import datetime
import json
import math
import os
import re
import sys
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

try:
    import numpy as np
except Exception:  # pragma: no cover — workflow 가 numpy 를 설치한다
    np = None

KST = datetime.timezone(datetime.timedelta(hours=9))
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
HDR = {
    "User-Agent": UA,
    "Accept": "application/json,text/plain,*/*",
    "Accept-Language": "ko-KR,ko;q=0.9,en;q=0.8",
}

# ---------- 설정 (build_health_gauge_ma20.py 와 동일) ----------
BASE_RATE = 4.0
FLOW_K = 5
FLOW_WINDOW = 5
STOP_PCT = -6.0
SHAKEOUT_PCT = -3.5
P_WINDOW = 129
FB_WINDOW = 250
METHOD_TAG = "MA20 + -6%/-3.5% + 129d p75/p90"

TYPE_MAP = {
    "SAMSUNG": "cyclical", "SAMSUNG_PREF": "cyclical", "KBFG": "cyclical",
    "DAEWOO": "cyclical", "FARMSTORY": "cyclical", "LGES": "cyclical",
    "NAVER": "growth", "HANMI": "growth", "APR": "growth", "NVDA": "growth",
    "CHEIL": "income", "MACQUARIE": "income", "EXC": "income",
    "IONQ": "theme", "ANT": "theme",
    "TNX": "technical", "KOSPI": "technical", "SOX": "technical", "GOLD": "technical",
    "USDKRW": "technical", "HYG": "technical", "SOXS": "technical", "SOXL": "technical",
    "KODEX_INVERSE": "technical", "UPBIT_BTC": "technical", "UPBIT_AVAX": "technical",
    "UPBIT_XRP": "technical",
}
TYPE_LABEL = {
    "growth": "성장·실적",
    "cyclical": "사이클·금융",
    "income": "배당 인컴",
    "theme": "테마·고변동",
    "technical": "지수·ETF·코인",
}
TYPE_SHORT = {
    "growth": "MA20", "cyclical": "MA20", "income": "MA20",
    "theme": "MA20", "technical": "MA20",
}
ASSET_CLASS = {
    "TNX": "yield", "KOSPI": "index", "SOX": "index", "GOLD": "commodity",
    "USDKRW": "fx", "HYG": "etf", "SOXS": "etf", "SOXL": "etf",
    "KODEX_INVERSE": "etf", "UPBIT_BTC": "coin", "UPBIT_AVAX": "coin", "UPBIT_XRP": "coin",
}
VOLATILE_KEYS = {"SOXL", "SOXS", "IONQ", "ANT"}

CLAMP_NORMAL = (3.0, 18.0, 5.0, 25.0)
CLAMP_VOLATILE = (3.0, 30.0, 5.0, 45.0)
CLAMP_TECH = (0.5, 15.0, 1.0, 25.0)

US_NAVER_CODE = {"NVDA": "NVDA.O", "ANT": "ANT.O", "EXC": "EXC.O"}
UPBIT_KEYS = ("UPBIT_BTC", "UPBIT_AVAX", "UPBIT_XRP")
LINK_KEYS = ["z1_stop", "z2_shakeout", "z3_center", "z4_p75", "z5_p90"]
SKIP_KEYS = ("VIX", "VKOSPI")

ZONES = [
    {"id": 1, "key": "z1_stop", "label": "진짜 손절", "hlabel": "진짜 손절", "short": "손절", "emoji": "🔴",
     "color": "#c81e3a", "text": "#ff8a96", "desc": "중심선 -6% 아래 · 15:20 종가 기준, 60일선 이탈이면 손절 구간"},
    {"id": 2, "key": "z2_shakeout", "label": "개미 털기", "hlabel": "개미 털기", "short": "털기", "emoji": "🟠",
     "color": "#d97706", "text": "#ffc266", "desc": "중심선 -3.5% 구간 — 개미 털기(가짜 이탈) 매수 구간"},
    {"id": 3, "key": "z3_center", "label": "중심선", "hlabel": "🎯 중심", "short": "중심", "emoji": "🎯",
     "color": "#16a34a", "text": "#5ee592", "desc": "20일선(MA20) = 최근 20거래일 종가 평균, 현재 시장의 실전 중심값"},
    {"id": 4, "key": "z4_p75", "label": "목표 (p75)", "hlabel": "목표 p75", "short": "목표", "emoji": "📈",
     "color": "#0891b2", "text": "#4fd8ff", "desc": "중심선 × (1 + 최근 129거래일 고가/20일선 상회율 상위 25%) — 현실적 상단"},
    {"id": 5, "key": "z5_p90", "label": "과열·돌파 (p90)", "hlabel": "과열 p90", "short": "과열", "emoji": "🔥",
     "color": "#c026d3", "text": "#f0a6ff", "desc": "중심선 × (1 + 같은 분포 상위 10%) — 뉴스·수급 폭발/과열 구간"},
]


def default_method():
    return {
        "summary": METHOD_TAG,
        "z1": "진짜 손절 = 중심선(MA20) × (1 − 6%) · 15:20 종가 기준, 60일선 이탈이면 손절",
        "z2": "개미 털기 = 중심선(MA20) × (1 − 3.5%) — 고정 −3.5%",
        "z3": "중심선 = 20일선(MA20) — 최근 20거래일 종가 단순평균 (실전 현재 시장 기준, 추정EPS×PER 목표가 폐기)",
        "z4": "목표(p75) = 중심선 × (1 + 최근 129거래일 daily_high ÷ MA20_prev − 1 의 p75) · 클램프: 일반주 +3~+18%, 고변동(IONQ·ANT·SOXL·SOXS) +3~+30%, 지수·환율·금리·코인 +0.5~+15%",
        "z5": "과열·돌파(p90) = 중심선 × (1 + 같은 분포 p90) · 클램프: 일반주 +5~+25%, 고변동 +5~+45%, 기술지표 +1~+25%, p90 ≥ p75+2%p 및 z5 ≥ z4×1.02 보장",
        "flow": "수급(5일 외인+기관 순매수 ÷ 시가총액)은 valuation.flow_mult 에 참고값으로만 보존, 중심선 계산에는 미사용",
        "map": "5칸은 등폭(20%씩), 각 칸의 대표 레벨이 그 칸의 가운데(10·30·50·70·90%). 현재가 위치는 인접 레벨 사이 선형 보간.",
        "prices": "가격은 각 종목 마지막 일봉 종가 기준. 라이브 현재가는 Dicle이 실시간 시세로 표시하고 마커만 움직임.",
    }


LINKED_METHOD = (
    "SOXL·SOXS(매일 3배 리밸런싱 ETF·인버스)는 자체 MA20 대신 기초지수 필라반도체(^SOX)의 MA20 5칸 경계를 "
    "현재가 기준 3배 단기 환산(선형)으로 SOXL/SOXS 가격축에 옮겨 연동한다(SOXL = ^SOX 동일 방향, SOXS = −3배 역방향). "
    "price·prev_close·chg_pct 는 SOXL·SOXS 실제 가격, zone_now·state_pct_from_center 는 ^SOX MA20 대비 위치(SOXS 는 반대 부호)다."
)

DISCLOSURE = ("공개 시세·밸류 지표만 수록합니다. 보유수량·평단가·계좌 정보는 포함하지 않습니다. "
              "내 평단(▼)은 브라우저 localStorage에만 저장됩니다.")


# ---------- 공개 API fetch (캐시·재시도) ----------
class Fetcher:
    def __init__(self, timeout=20.0, retries=2):
        self.timeout = timeout
        self.retries = retries
        self.cache = {}

    def get_bytes(self, url):
        if url in self.cache:
            return self.cache[url]
        last = None
        for attempt in range(self.retries + 1):
            try:
                req = urllib.request.Request(url, headers=HDR)
                with urllib.request.urlopen(req, timeout=self.timeout) as r:
                    body = r.read()
                    status = getattr(r, "status", 200)
                if status != 200:
                    raise RuntimeError("HTTP %s" % status)
                if not body:
                    raise RuntimeError("empty body")
                self.cache[url] = body
                return body
            except Exception as exc:  # noqa: BLE001 — 재시도 대상
                last = exc
                if attempt < self.retries:
                    time.sleep(0.8 * (attempt + 1))
        raise RuntimeError("fetch 실패 %s: %s" % (url, last))

    def get_json(self, url):
        return json.loads(self.get_bytes(url).decode("utf-8"))


def fetch_naver_fchart(fetcher, code):
    url = "https://fchart.stock.naver.com/sise.nhn?symbol=%s&timeframe=day&count=400&requestType=0" % code
    return fetcher.get_bytes(url)


def fetch_naver_integration(fetcher, code):
    url = "https://m.stock.naver.com/api/stock/%s/integration" % code
    return fetcher.get_json(url)


def fetch_naver_world_basic(fetcher, rc):
    url = "https://api.stock.naver.com/stock/%s/basic" % rc
    return fetcher.get_json(url)


def fetch_yahoo_chart(fetcher, symbol):
    q = urllib.parse.quote(symbol, safe="")
    last = None
    for host in ("query1.finance.yahoo.com", "query2.finance.yahoo.com"):
        url = "https://%s/v8/finance/chart/%s?interval=1d&range=2y" % (host, q)
        try:
            return fetcher.get_json(url)
        except Exception as exc:  # noqa: BLE001
            last = exc
    raise last


def fetch_upbit_days(fetcher, market):
    url = "https://api.upbit.com/v1/candles/days?market=%s&count=200" % market
    return fetcher.get_json(url)


# ---------- 공용 파싱 ----------
def num(v):
    if v is None:
        return None
    s = str(v).replace(",", "").replace("배", "").replace("원", "").replace("%", "").strip()
    if s in ("", "N/A", "NA", "-", "None"):
        return None
    try:
        x = float(s)
        return x if math.isfinite(x) else None
    except Exception:
        return None


def money_krw_eok(s):
    if not s:
        return None
    s = str(s).replace(",", "")
    tot = 0.0
    m = re.search(r"([\d.]+)조", s)
    if m:
        tot += float(m.group(1)) * 10000.0
    m = re.search(r"([\d.]+)억", s)
    if m:
        tot += float(m.group(1))
    return tot if tot > 0 else None


def money_usd(s):
    if not s:
        return None
    s = str(s).replace(",", "")
    tot = 0.0
    m = re.search(r"([\d.]+)조", s)
    if m:
        tot += float(m.group(1)) * 1e12
    m = re.search(r"([\d.]+)억", s)
    if m:
        tot += float(m.group(1)) * 1e8
    return tot if tot > 0 else None


def tick_krx(p):
    """KRX 호가가격단위 (2023-01-25 개편, 코스피·코스닥 통일)."""
    a = abs(p)
    if a < 2000:
        return 1.0
    if a < 5000:
        return 5.0
    if a < 20000:
        return 10.0
    if a < 50000:
        return 50.0
    if a < 200000:
        return 100.0
    if a < 500000:
        return 500.0
    return 1000.0


def tick_coin(p):
    a = abs(p)
    if a < 10:
        return 0.01
    if a < 100:
        return 0.1
    if a < 500:
        return 1.0
    if a < 1000:
        return 5.0
    if a < 10000:
        return 10.0
    if a < 50000:
        return 100.0
    if a < 100000:
        return 500.0
    if a < 1000000:
        return 1000.0
    return 1000.0


def round_price(v, key=None, sym="", unit=None):
    """호가 단위 반올림: KRX 주식·ETF 틱, 업비트 코인 틱, USD/지수/금리 2자리."""
    if v is None or not math.isfinite(v):
        return None
    if key in UPBIT_KEYS:
        step = tick_coin(v)
    elif sym.endswith(".KQ") or sym.endswith(".KS") or key in ("KODEX_INVERSE",):
        step = tick_krx(v)
    else:
        step = 0.01
    r = round(math.floor(v / step + 0.5) * step, 4)
    if step >= 1:
        return float(int(round(r)))
    return round(r, 2)


def r2(v):
    return None if v is None else round(float(v), 2)


def fmt_num2(v):
    if v is None:
        return "–"
    return ("%.2f" % v).rstrip("0").rstrip(".")


def fmt_won(v, it):
    if v is None:
        return "–"
    if it.get("unit") == "$":
        return "$" + "{:,.2f}".format(v)
    if it.get("unit") == "원":
        return "{:,.0f}원".format(v)
    if it.get("unit") == "%":
        return "{:,.2f}%".format(v)
    return "{:,.2f}".format(v)


# ---------- 시리즈 로더 ----------
def fchart_bars(xml_bytes):
    x = xml_bytes.decode("euc-kr", errors="replace")
    root = ET.fromstring(x)
    rows = [it.attrib["data"].split("|") for it in root.findall(".//item")]
    out = []
    for r in rows:
        if len(r) < 6:
            continue
        try:
            out.append({"date": r[0], "open": float(r[1]), "high": float(r[2]),
                        "low": float(r[3]), "close": float(r[4]), "vol": float(r[5])})
        except Exception:
            continue
    out.sort(key=lambda b: b["date"])
    return out


def yahoo_bars(d):
    r = d["chart"]["result"][0]
    ts = r.get("timestamp") or []
    q = r["indicators"]["quote"][0]
    out = []
    for i, t in enumerate(ts):
        c = q["close"][i]
        h = q["high"][i] if i < len(q["high"]) else None
        l = q["low"][i] if i < len(q["low"]) else None
        o = q["open"][i] if i < len(q["open"]) else None
        if c is None or not (c > 0):
            continue
        # Yahoo 간헐 결측(시가·고가·저가 0/None) → 종가로 대체
        if not (h and h > 0):
            h = max(c, o if o and o > 0 else c)
        if not (l and l > 0):
            l = min(c, o if o and o > 0 else c)
        if not (o and o > 0):
            o = c
        dt = datetime.datetime.fromtimestamp(t, KST).strftime("%Y%m%d")
        out.append({"date": dt, "open": float(o), "high": float(h), "low": float(l), "close": float(c)})
    ded = {}
    for b in out:
        ded[b["date"]] = b
    return [ded[k] for k in sorted(ded.keys())]


def upbit_bars(arr):
    out = []
    for c in arr:
        dt = str(c.get("candle_date_time_kst", ""))[:10].replace("-", "")
        out.append({"date": dt, "open": float(c["opening_price"]), "high": float(c["high_price"]),
                    "low": float(c["low_price"]), "close": float(c["trade_price"])})
    out.sort(key=lambda b: b["date"])
    return out


# ---------- 통계 (build_health_gauge_ma20.py 와 동일) ----------
def series_stats(bars):
    closes = np.array([b["close"] for b in bars], dtype=float)
    highs = np.array([b["high"] for b in bars], dtype=float)
    lows = np.array([b["low"] for b in bars], dtype=float)
    dates = [b["date"] for b in bars]
    n = len(closes)
    res = {"n": n, "last": float(closes[-1]), "last_date": dates[-1]}
    if n >= 2:
        res["prev_close"] = float(closes[-2])
        res["chg_pct"] = (closes[-1] / closes[-2] - 1) * 100
    res["ma20"] = float(np.mean(closes[-20:])) if n >= 20 else None
    res["ma60"] = float(np.mean(closes[-60:])) if n >= 60 else None
    res["ma120"] = float(np.mean(closes[-120:])) if n >= 120 else None
    w = closes[-252:]
    res["mean_close_1y"] = float(np.mean(w))
    res["median_close_1y"] = float(np.median(w))

    k = min(P_WINDOW, n - 1)
    idx = list(range(n - k, n))
    up = np.array([(highs[i] / closes[i - 1] - 1) * 100 for i in idx])
    res["up_n"] = int(k)
    res["up_p50"] = float(np.percentile(up, 50))
    res["up_p75"] = float(np.percentile(up, 75))
    res["up_p90"] = float(np.percentile(up, 90))

    # (신) MA20_prev 대비 고가 상회율 — 최근 129거래일
    dist = []
    for i in idx:
        if i < 20:
            continue
        mprev = float(np.mean(closes[i - 20:i]))
        if mprev > 0 and highs[i] > 0:
            dist.append((highs[i] / mprev - 1) * 100.0)
    if len(dist) >= 5:
        res["ma20_dist_n"] = len(dist)
        res["ma20_p50"] = float(np.percentile(dist, 50))
        res["ma20_p75"] = float(np.percentile(dist, 75))
        res["ma20_p90"] = float(np.percentile(dist, 90))
    else:
        res["ma20_dist_n"] = len(dist)
        res["ma20_p50"] = res["ma20_p75"] = res["ma20_p90"] = None

    # 개미 털기(가짜 이탈) 통계 — 참고 통계로 유지
    def false_breaks(ma):
        ma_arr = np.array([np.mean(closes[i - ma + 1:i + 1]) if i >= ma - 1 else np.nan for i in range(n)])
        start = max(ma, n - FB_WINDOW)
        eps = []
        i = start
        while i < n:
            if not (ma_arr[i] == ma_arr[i]):
                i += 1
                continue
            if lows[i] < ma_arr[i] and (i == 0 or not (ma_arr[i - 1] == ma_arr[i - 1]) or closes[i - 1] >= ma_arr[i - 1]):
                j = i
                depth = (lows[i] / ma_arr[i] - 1) * 100
                while j < n and ma_arr[j] == ma_arr[j] and closes[j] < ma_arr[j]:
                    depth = min(depth, (lows[j] / ma_arr[j] - 1) * 100)
                    j += 1
                rec = (j - i) if j < n else None
                eps.append({"date": dates[i], "depth": float(depth), "recover_days": rec})
                i = j + 1
            else:
                i += 1
        return eps

    e20 = false_breaks(20)
    e60 = false_breaks(60)
    fake20 = [e for e in e20 if e["recover_days"] is not None and e["recover_days"] <= 3]
    fake60 = [e for e in e60 if e["recover_days"] is not None and e["recover_days"] <= 5]
    res["fb20_count"] = len(fake20)
    res["fb20_episodes"] = len(e20)
    res["fb20_fake_ratio"] = (len(fake20) / len(e20) * 100.0) if e20 else None
    res["fb20_avg"] = float(np.mean([e["depth"] for e in fake20])) if fake20 else None
    res["fb20_max"] = float(min(e["depth"] for e in fake20)) if fake20 else None
    res["fb20_same_day"] = sum(1 for e in fake20 if e["recover_days"] == 0)
    res["fb20_recent"] = [{"date": e["date"], "depth": r2(e["depth"]), "recover_days": e["recover_days"]}
                          for e in fake20[-3:]]
    res["fb60_count"] = len(fake60)
    res["fb60_episodes"] = len(e60)
    res["fb60_avg"] = float(np.mean([e["depth"] for e in fake60])) if fake60 else None
    return res


def clamp(v, lo, hi):
    return min(max(v, lo), hi)


def empty_valuation():
    return {"per": None, "eps": None, "fwd_per": None, "fwd_eps": None, "pbr": None, "bps": None,
            "div_yield": None, "dps": None, "market_cap_eok": None, "flow5_days": None,
            "flow5_net_eok": None, "flow5_pct_of_cap": None, "flow_mult": 1.0,
            "per_asof": None, "eps_asof": None, "pbr_asof": None, "div_asof": None}


# ---------- 종목 1개 계산 ----------
def build_item(it, fetcher, prev_item, breakouts):
    """watchlist 항목 1개 → health_gauge 항목 dict. 실패 시 예외(호출부가 직전 값 보존)."""
    key = it["key"]
    if key in SKIP_KEYS:
        return None
    typ = TYPE_MAP.get(key, "technical")
    asset = ASSET_CLASS.get(key, "stock")
    sym = str(it.get("symbol", ""))
    is_kr_stock = bool(re.match(r"^\d{6}\.(KS|KQ)$", sym))
    code = sym.split(".")[0] if is_kr_stock else None

    # ---- 원천 시리즈 ----
    if key in UPBIT_KEYS:
        bars = upbit_bars(fetch_upbit_days(fetcher, sym))
        src_note = "Upbit 일봉"
    elif key == "KOSPI":
        bars = fchart_bars(fetch_naver_fchart(fetcher, "KOSPI"))
        src_note = "Naver fchart 일봉"
    elif is_kr_stock:
        bars = fchart_bars(fetch_naver_fchart(fetcher, code))
        src_note = "Naver fchart 일봉"
    elif it.get("source") == "yahoo":
        bars = yahoo_bars(fetch_yahoo_chart(fetcher, sym))
        src_note = "Yahoo 일봉"
    else:
        raise RuntimeError("지원하지 않는 source: %r" % it.get("source"))
    if not bars or len(bars) < 5:
        raise RuntimeError("일봉 부족 (%s)" % key)

    st = series_stats(bars)
    price = st["last"]
    prev_val = (prev_item or {}).get("valuation") or {}
    prev_cp = (prev_item or {}).get("center_parts") or {}

    # ---- 밸류에이션(참고용) 원천: 공개 지표 — 실패하면 직전 valuation 보존 ----
    val = None
    val = {}
    try:
        if is_kr_stock:
            d = fetch_naver_integration(fetcher, code)
            ti = {x["code"]: x["value"] for x in d.get("totalInfos", [])}
            ti_desc = {x["code"]: x.get("valueDesc") for x in d.get("totalInfos", [])}
            val = dict(per=num(ti.get("per")), eps=num(ti.get("eps")),
                       fwd_per=num(ti.get("cnsPer")), fwd_eps=num(ti.get("cnsEps")),
                       pbr=num(ti.get("pbr")), bps=num(ti.get("bps")),
                       div_yield=num(ti.get("dividendYieldRatio")), dps=num(ti.get("dividend")),
                       market_cap_eok=money_krw_eok(ti.get("marketValue")),
                       per_asof=ti_desc.get("per"), eps_asof=ti_desc.get("eps"),
                       pbr_asof=ti_desc.get("pbr"), div_asof=ti_desc.get("dividendYieldRatio"))
            flow = None
            deals = d.get("dealTrendInfos") or []
            acc = 0.0
            cnt = 0
            for x in deals[:FLOW_WINDOW]:
                cp = num(x.get("closePrice"))
                f = num(x.get("foreignerPureBuyQuant"))
                o = num(x.get("organPureBuyQuant"))
                if cp is None:
                    continue
                acc += ((f or 0.0) + (o or 0.0)) * cp
                cnt += 1
            if cnt and val.get("market_cap_eok"):
                flow = {"days": cnt, "net_eok": acc / 1e8,
                        "pct_of_cap": (acc / 1e8) / val["market_cap_eok"] * 100}
            val["flow"] = flow
            etf = d.get("etfKeyIndicator") or {}
            if etf:
                val["etf_nav"] = num(etf.get("nav"))
                val["etf_div_ttm"] = etf.get("dividendYieldTtm")
                val["etf_deviation"] = etf.get("deviationRate")
            val["name_kr"] = d.get("stockName")
        elif key in US_NAVER_CODE:
            rc = US_NAVER_CODE[key]
            d = fetch_naver_world_basic(fetcher, rc)
            ti = {x.get("code"): x.get("value") for x in (d.get("stockItemTotalInfos") or [])}
            val = dict(per=num(ti.get("per")), eps=num(ti.get("eps")), fwd_per=None, fwd_eps=None,
                       pbr=num(ti.get("pbr")), bps=num(ti.get("bps")),
                       div_yield=num(ti.get("dividendYieldRatio")), dps=num(ti.get("dividend")),
                       market_cap_usd=money_usd(ti.get("marketValue")),
                       market_cap_eok=(money_usd(ti.get("marketValue")) / 1e8 if money_usd(ti.get("marketValue")) else None),
                       per_asof=None, eps_asof=None, pbr_asof=None, div_asof=None, flow=None,
                       name_kr=d.get("stockName"), industry=ti.get("industryGroupKor"))
        else:
            val = {}
        val_failed = False
    except Exception as exc:  # noqa: BLE001 — 밸류 fetch 실패는 가격 계산을 막지 않는다
        print("  [warn] %s valuation fetch 실패 → 직전 valuation 보존: %s" % (key, exc))
        val = None
        val_failed = True

    flow_pct = (val.get("flow") or {}).get("pct_of_cap") if isinstance(val, dict) else None
    flow_mult = 1.0 + (FLOW_K * flow_pct / 100.0) if flow_pct is not None else 1.0
    flow_mult = min(max(flow_mult, 0.9), 1.1)

    # ---- 중심선(z3) = MA20 ----
    ma20 = st["ma20"]
    if ma20 is None:
        ma20 = price
    z3 = round_price(ma20, key, sym)

    # ---- 129거래일 고가/MA20_prev 상회율 분포 → p75/p90 ----
    raw_p75 = st.get("ma20_p75")
    raw_p90 = st.get("ma20_p90")
    dist_n = st.get("ma20_dist_n", 0)
    if key in VOLATILE_KEYS:
        cl = CLAMP_VOLATILE
    elif asset == "stock" or typ in ("growth", "cyclical", "income", "theme"):
        cl = CLAMP_NORMAL if typ not in ("theme",) else CLAMP_VOLATILE
    else:
        cl = CLAMP_TECH
    p75_lo, p75_hi, p90_lo, p90_hi = cl
    if raw_p75 is None:
        p75c = p75_lo
        p90c = p90_lo
        clamped = True
    else:
        p75c = clamp(raw_p75, p75_lo, p75_hi)
        p90c = clamp(raw_p90 if raw_p90 is not None else p90_lo, p90_lo, p90_hi)
        p90c = max(p90c, p75c + 2.0)
        p90c = min(p90c, p90_hi)
        clamped = (abs(p75c - raw_p75) > 1e-9) or (raw_p90 is not None and abs(p90c - raw_p90) > 1e-9)

    z1 = round_price(z3 * (1 + STOP_PCT / 100.0), key, sym)
    z2 = round_price(z3 * (1 + SHAKEOUT_PCT / 100.0), key, sym)
    z4 = round_price(z3 * (1 + p75c / 100.0), key, sym)
    z4 = max(z4, z3)
    z5 = round_price(z3 * (1 + p90c / 100.0), key, sym)
    min_z5 = round_price(z4 * 1.02 + 1e-9, key, sym)
    if z5 < min_z5:
        z5 = min_z5
    if not (z1 < z2 < z3 < z4 < z5):
        raise RuntimeError("levels not increasing %s: %s %s %s %s %s" % (key, z1, z2, z3, z4, z5))

    lv_obj = {"z1_stop": z1, "z2_shakeout": z2, "z3_center": z3, "z4_p75": z4, "z5_p90": z5}
    b = [(z1 + z2) / 2.0, (z2 + z3) / 2.0, (z3 + z4) / 2.0, (z4 + z5) / 2.0]
    bounds = [round_price(x, key, sym) for x in b]
    price_r = round_price(price, key, sym)

    def zone_of_r(p):
        if p < bounds[0]:
            return 1
        if p < bounds[1]:
            return 2
        if p < bounds[2]:
            return 3
        if p < bounds[3]:
            return 4
        return 5

    zone_now = zone_of_r(price_r)

    fmt = lambda v: fmt_won(v, it)
    center_note = ("중심 = 20일선(MA20) %s (최근 20거래일 종가 평균) · "
                   "목표 p75 = 중심 × (1 + %s) [최근 %d거래일 고가/20일선 상회율 %s%s] · "
                   "과열 p90 = 중심 × (1 + %s) [%s%s] · 손절 −6%% · 털기 −3.5%% · 수급보정은 중심 계산에서 제외(참고용 valuation.flow_mult)"
                   % (fmt(z3), fmt_num2(p75c) + "%",
                      st.get("ma20_dist_n", 0),
                      ("p75 " + fmt_num2(raw_p75) + "%") if raw_p75 is not None else "표본부족",
                      (" → 클램프 " + fmt_num2(p75c) + "%") if (raw_p75 is not None and abs(p75c - raw_p75) > 1e-9) else "",
                      fmt_num2(p90c) + "%",
                      ("p90 " + fmt_num2(raw_p90) + "%") if raw_p90 is not None else "기본값",
                      (" → 클램프 " + fmt_num2(p90c) + "%") if (raw_p90 is not None and abs(p90c - raw_p90) > 1e-9) else ""))
    flow_ref = round(flow_mult, 5) if not val_failed else (prev_cp.get("flow_mult_ref") if prev_cp.get("flow_mult_ref") is not None else 1.0)
    center_parts = {
        "basis": "MA20",
        "ma20": z3,
        "ma20_raw": round(ma20, 2),
        "p75_gain_pct": round(p75c, 2),
        "p90_gain_pct": round(p90c, 2),
        "p75_raw_pct": r2(raw_p75),
        "p90_raw_pct": r2(raw_p90),
        "p75_clamp_pct": [p75_lo, p75_hi],
        "p90_clamp_pct": [p90_lo, p90_hi],
        "dist_days": dist_n,
        "clamped": bool(clamped),
        "flow_mult_ref": flow_ref,
    }

    st_out = {
        "asof": st["last_date"],
        "ma20": round_price(st["ma20"], key, sym) if st["ma20"] is not None else None,
        "ma60": round_price(st["ma60"], key, sym) if st["ma60"] is not None else None,
        "ma120": round_price(st["ma120"], key, sym) if st["ma120"] is not None else None,
        "below_ma60": (st["ma60"] is not None and price < st["ma60"]),
        "above_ma20": (st["ma20"] is not None and price >= st["ma20"]),
        "mean_close_1y": round_price(st["mean_close_1y"], key, sym) if asset == "stock" else None,
        "up_p50_pct": r2(st["up_p50"]), "up_p75_pct": r2(st["up_p75"]), "up_p90_pct": r2(st["up_p90"]),
        "up_window": st["up_n"],
        "ma20_p75_pct": round(p75c, 2), "ma20_p90_pct": round(p90c, 2),
        "near_p75_price": round_price(price * (1 + st["up_p75"] / 100.0), key, sym) if st["up_p75"] is not None else None,
        "near_p90_price": round_price(price * (1 + st["up_p90"] / 100.0), key, sym) if st["up_p90"] is not None else None,
        "fb20_count": st["fb20_count"], "fb20_episodes": st["fb20_episodes"], "fb20_fake_ratio_pct": r2(st["fb20_fake_ratio"]),
        "fb20_avg_pct": r2(st["fb20_avg"]), "fb20_max_pct": r2(st["fb20_max"]),
        "fb20_same_day": st["fb20_same_day"], "fb60_count": st["fb60_count"], "fb60_episodes": st["fb60_episodes"],
        "fb60_avg_pct": r2(st["fb60_avg"]),
        "shakeout_pct_used": SHAKEOUT_PCT, "shakeout_default": False,
        "fb20_recent": st.get("fb20_recent", []),
    }

    if val_failed:
        # 밸류 fetch 실패 → 직전 valuation 그대로 보존(옛 값 잔존이지만 깨진 0/None 보다 안전)
        val_out = dict(prev_val) if isinstance(prev_val, dict) and prev_val else empty_valuation()
        val_out["flow_mult"] = flow_ref
    else:
        val_out = {
            "per": r2(val.get("per")), "eps": r2(val.get("eps")),
            "fwd_per": r2(val.get("fwd_per")), "fwd_eps": r2(val.get("fwd_eps")),
            "pbr": r2(val.get("pbr")), "bps": r2(val.get("bps")),
            "div_yield": r2(val.get("div_yield")), "dps": r2(val.get("dps")),
            "market_cap_eok": (round(val["market_cap_eok"], 1) if val.get("market_cap_eok") else None),
            "flow5_days": (val.get("flow") or {}).get("days"),
            "flow5_net_eok": (round(val["flow"]["net_eok"], 1) if val.get("flow") else None),
            "flow5_pct_of_cap": (round(val["flow"]["pct_of_cap"], 4) if val.get("flow") else None),
            "flow_mult": round(flow_mult, 5),
            "per_asof": val.get("per_asof"), "eps_asof": val.get("eps_asof"),
            "pbr_asof": val.get("pbr_asof"), "div_asof": val.get("div_asof"),
        }
        if val.get("etf_nav") is not None:
            val_out["etf_nav"] = val["etf_nav"]
            val_out["etf_div_ttm"] = val.get("etf_div_ttm")
            val_out["etf_deviation"] = val.get("etf_deviation")

    name = it.get("name", key)
    short = re.sub(r"\s*\([^)]*\)\s*", "", name).strip() or key

    return {
        "key": key, "name": short, "code": code or sym,
        "asset_class": asset, "type": typ,
        "type_label": "20일선(MA20) 중심 · " + TYPE_LABEL.get(typ, typ),
        "type_short": TYPE_SHORT.get(typ, "MA20"),
        "asof": st["last_date"], "src": src_note,
        "currency": ("USD" if (it.get("unit") == "$") else ("KRW" if it.get("unit") == "원" else "")),
        "unit": it.get("unit", ""),
        "price": price_r, "prev_close": round_price(st.get("prev_close"), key, sym),
        "chg_pct": r2(st.get("chg_pct")),
        "levels": lv_obj, "bounds": bounds, "zone_now": zone_now,
        "center_basis": "MA20", "center_note": center_note, "center_parts": center_parts,
        "stats": st_out, "valuation": val_out,
        "existing": {"stop": it.get("stop"), "target": it.get("target"), "breakout": breakouts.get(key)},
        "state_pct_from_center": r2((price_r / z3 - 1) * 100),
    }


# ---------- SOXL·SOXS ↔ ^SOX 연동 (link_sox_etf.py 이식) ----------
def _r2_half_up(v):
    return math.floor(v * 100 + 0.5) / 100


def _gauge5_pos(a, price):
    if price < a[0]:
        span0 = max(a[1] - a[0], abs(a[0]) * 0.025, 1e-9)
        p = 20 - (a[0] - price) / span0 * 20
    elif price < a[1]:
        p = 20 + (price - a[0]) / (a[1] - a[0]) * 20
    elif price < a[2]:
        p = 40 + (price - a[1]) / (a[2] - a[1]) * 10
    elif price < a[3]:
        p = 50 + (price - a[2]) / (a[3] - a[2]) * 10
    elif price < a[4]:
        p = 60 + (price - a[3]) / (a[4] - a[3]) * 20
    else:
        span4 = max(a[4] - a[3], abs(a[4]) * 0.025, 1e-9)
        p = 80 + (price - a[4]) / span4 * 20
    return max(0.0, min(100.0, p))


def _gauge5_zone(a, price):
    if price < a[0]:
        return 1
    if price < a[1]:
        return 2
    if price < a[3]:
        return 3
    if price < a[4]:
        return 4
    return 5


def _legacy_bounds_zone(b, price):
    if price < b[0]:
        return 1
    if price < b[1]:
        return 2
    if price < b[2]:
        return 3
    if price < b[3]:
        return 4
    return 5


def _won(v):
    return "{:,.2f}".format(v)


def _sgn(v, digits=2):
    s = ("+" if v > 0 else "−") if abs(v) >= 10 ** (-(digits + 1)) else ""
    return s + ("{:.%df}" % digits).format(abs(v))


def apply_sox_link(d):
    """health_gauge dict d 를 제자리에서 갱신 — SOXL(3x 롱)·SOXS(−3x 숏)를 ^SOX MA20 5칸에 연동."""
    items = d["items"]
    if "SOX" not in items or "SOXL" not in items or "SOXS" not in items:
        return False
    sox = items["SOX"]
    S0 = float(sox["price"])
    ma20 = float(sox["center_parts"]["ma20"])
    L = [float(sox["levels"][k]) for k in LINK_KEYS]
    sox_zone = int(sox["zone_now"])
    sox_state = float(sox["state_pct_from_center"])
    sox_pos = _gauge5_pos(L, S0)
    p90 = float(sox["center_parts"]["p90_gain_pct"])
    p75 = float(sox["center_parts"]["p75_gain_pct"])
    assert _gauge5_zone(L, S0) == sox_zone, "SOX zone mismatch"
    pct_from_now = [(x / S0 - 1) * 100.0 for x in L]

    def scale_levels(anchor, k):
        raw = [anchor * (1 + k * (x / S0 - 1)) for x in L]
        if k > 0:
            lv = [_r2_half_up(v) for v in raw]
        else:
            lv = [_r2_half_up(v) for v in reversed(raw)]
        assert all(lv[i] > lv[i - 1] for i in range(1, 5)), lv
        return lv

    def bounds_of(lv):
        return [_r2_half_up((lv[i] + lv[i + 1]) / 2.0) for i in range(4)]

    def conv_price(v, anchor, k):
        return _r2_half_up(anchor * (1 + k * (v / S0 - 1)))

    sox_st = sox["stats"]

    def conv_stats(anchor, k, own_price):
        st = {}
        st["asof"] = sox_st["asof"]
        st["stats_basis"] = "SOX" if k > 0 else "SOX(역방향)"
        st["ma20"] = conv_price(ma20, anchor, k)
        st["ma60"] = conv_price(float(sox_st["ma60"]), anchor, k)
        st["ma120"] = conv_price(float(sox_st["ma120"]), anchor, k)
        st["below_ma60"] = bool(own_price < st["ma60"])
        st["above_ma20"] = bool(own_price >= st["ma20"])
        st["mean_close_1y"] = None
        for kk in ("up_p50_pct", "up_p75_pct", "up_p90_pct", "up_window", "ma20_p75_pct", "ma20_p90_pct"):
            st[kk] = sox_st.get(kk)
        st["near_p75_price"] = conv_price(float(sox_st["near_p75_price"]), anchor, k) if sox_st.get("near_p75_price") else None
        st["near_p90_price"] = conv_price(float(sox_st["near_p90_price"]), anchor, k) if sox_st.get("near_p90_price") else None
        for kk in ("fb20_count", "fb20_episodes", "fb20_fake_ratio_pct", "fb20_avg_pct", "fb20_max_pct",
                   "fb20_same_day", "fb60_count", "fb60_episodes", "fb60_avg_pct",
                   "shakeout_pct_used", "shakeout_default", "fb20_recent"):
            if kk in sox_st:
                st[kk] = sox_st[kk]
        st["stats_note"] = ("^SOX 6개월 통계를 %s 가격축으로 3배 단기 환산한 값 · 20일선 대비 p75 %.2f%% / p90 %.2f%% 는 ^SOX 원분포 그대로"
                            % ("SOXL" if k > 0 else "SOXS", sox_st["ma20_p75_pct"], sox_st["ma20_p90_pct"]))
        return st

    # ================= SOXL (3x 롱 · ^SOX 동방향) =================
    soxl = items["SOXL"]
    p_l = float(soxl["price"])
    lv_l = scale_levels(p_l, +3)
    b_l = bounds_of(lv_l)
    z_l = _gauge5_zone(lv_l, p_l)
    pos_l = _gauge5_pos(lv_l, p_l)
    assert z_l == sox_zone, ("SOXL zone", z_l, sox_zone)
    own_pct_l = [(v / p_l - 1) * 100.0 for v in lv_l]

    note_l = (
        "🎯 ^SOX 연동: 기초지수 필라반도체(^SOX) %s · 20일선(MA20) %s · MA20 대비 %s%% "
        "→ SOXL 가격축 3배 단기 환산 중심 $%s (현재가 대비 %s%%) · "
        "^SOX 5칸 경계 ×3: 손절 −6%% %s→$%s / 털기 −3.5%% %s→$%s / 중심 %s→$%s / "
        "목표 p75 %s%% %s→$%s / 과열 p90 %s%% %s→$%s · "
        "실전 기준: 손절 −10~11%%(≒ ^SOX −3.5%% = $%s 부근, 현재가 대비 %s%%) · 비중 일반주의 1/3 · "
        "최대 3~5거래일(1주) 컷 · 3배 ETF 변동성 끌림 때문에 SOXL 자체 MA20 대신 ^SOX MA20 기준으로 판정"
    ) % (
        _won(S0), _won(ma20), _sgn(sox_state), _won(lv_l[2]), _sgn(own_pct_l[2]),
        _won(L[0]), _won(lv_l[0]), _won(L[1]), _won(lv_l[1]), _won(L[2]), _won(lv_l[2]),
        _sgn(p75), _won(L[3]), _won(lv_l[3]), _sgn(p90), _won(L[4]), _won(lv_l[4]),
        _won(lv_l[1]), _sgn(own_pct_l[1]))
    soxl.update({
        "type_label": "필라반도체(^SOX) MA20 연동 · 3x 롱 · 비중 1/3 · 3~5일 컷",
        "type_short": "^SOX×3",
        "src": "Yahoo 일봉 · ^SOX 연동",
        "levels": dict(zip(LINK_KEYS, lv_l)),
        "bounds": b_l,
        "zone_now": z_l,
        "center_basis": "MA20",
        "center_note": note_l,
        "center_parts": {
            "basis": "MA20",
            "ma20": lv_l[2],
            "ma20_raw": lv_l[2],
            "p75_gain_pct": round((lv_l[3] / lv_l[2] - 1) * 100, 2),
            "p90_gain_pct": round((lv_l[4] / lv_l[2] - 1) * 100, 2),
            "p75_raw_pct": sox["center_parts"]["p75_raw_pct"],
            "p90_raw_pct": sox["center_parts"]["p90_raw_pct"],
            "p75_clamp_pct": [3.0, 30.0],
            "p90_clamp_pct": [5.0, 45.0],
            "dist_days": sox["center_parts"]["dist_days"],
            "clamped": bool(sox["center_parts"]["clamped"]),
            "flow_mult_ref": 1.0,
            "linked_to": "SOX",
            "underlying_ma20": ma20,
            "underlying_p75_gain_pct": sox["center_parts"]["p75_gain_pct"],
            "underlying_p90_gain_pct": sox["center_parts"]["p90_gain_pct"],
        },
        "link": {
            "underlying": "SOX",
            "underlying_code": "^SOX",
            "direction": "long",
            "leverage": 3,
            "zone_rule": "SOXL zone = ^SOX zone (동일 방향)",
            "state_rule": "state_pct_from_center = ^SOX MA20 대비 이격률 (%s ÷ %s − 1 = %s%%)" % (_won(S0), _won(ma20), _sgn(sox_state)),
            "formula": "SOXL_level_i = anchor × (1 + 3 × (^SOX_level_i ÷ ^SOX_anchor − 1))",
            "anchor": {"soxl_price": p_l, "sox_price": S0, "asof": sox["asof"]},
            "underlying_zone_now": sox_zone,
            "underlying_levels": dict(zip(LINK_KEYS, L)),
            "underlying_pct_from_anchor": dict(zip(LINK_KEYS, [round(x, 2) for x in pct_from_now])),
            "own_pct_from_anchor": dict(zip(LINK_KEYS, [round(x, 2) for x in own_pct_l])),
            "pos_pct_check": {"sox": round(sox_pos, 2), "own": round(pos_l, 2)},
        },
        "stats": conv_stats(p_l, +3, p_l),
        "state_pct_from_center": sox_state,
    })

    # ================= SOXS (−3x 숏 · ^SOX 역방향) =================
    soxs = items["SOXS"]
    p_s = float(soxs["price"])
    lv_s = scale_levels(p_s, -3)
    b_s = bounds_of(lv_s)
    z_s = _gauge5_zone(lv_s, p_s)
    pos_s = _gauge5_pos(lv_s, p_s)
    assert z_s == 6 - sox_zone, ("SOXS zone", z_s, sox_zone)
    assert abs((pos_s + sox_pos) - 100.0) < 0.1, ("SOXS mirror pos", pos_s, sox_pos)
    own_pct_s = [(v / p_s - 1) * 100.0 for v in lv_s]

    sox_plus35 = ma20 * 1.035
    soxs_at_plus35 = p_s * (1 - 3 * (sox_plus35 / S0 - 1))

    note_s = (
        "🎯 ^SOX 역연동: 기초지수 필라반도체(^SOX) %s · 20일선(MA20) %s · MA20 대비 %s%% "
        "→ SOXS 반대 방향 %s%% · SOXS 가격축 −3배 환산 중심 $%s · "
        "역방향 5칸: ^SOX 과열 p90 %s%% %s→$%s(Z1 · SOXS 가격상 손절 구간이지만 ^SOX 과열 = 헤지 검토 적기) / "
        "^SOX 목표 p75 %s%% %s→$%s / 중심 %s→$%s / ^SOX 털기 −3.5%% %s→$%s / "
        "^SOX 손절 −6%% %s→$%s(Z5 · 과열 = ^SOX 바닥 → 추격 금지) · "
        "실전 기준: 손절 −10~11%%(≒ ^SOX MA20 +3.5%% = $%s 부근) · 비중 1/3 · 최대 3~5거래일 컷"
    ) % (
        _won(S0), _won(ma20), _sgn(sox_state), _sgn(-sox_state), _won(lv_s[2]),
        _sgn(p90), _won(L[4]), _won(lv_s[0]),
        _sgn(p75), _won(L[3]), _won(lv_s[1]), _won(L[2]), _won(lv_s[2]),
        _won(L[1]), _won(lv_s[3]),
        _won(L[0]), _won(lv_s[4]),
        _won(soxs_at_plus35))
    soxs.update({
        "type_label": "필라반도체(^SOX) MA20 역연동 · -3x 헤지 · 비중 1/3 · 3~5일 컷",
        "type_short": "SOX역연동",
        "src": "Yahoo 일봉 · ^SOX 역연동",
        "levels": dict(zip(LINK_KEYS, lv_s)),
        "bounds": b_s,
        "zone_now": z_s,
        "center_basis": "MA20",
        "center_note": note_s,
        "center_parts": {
            "basis": "MA20",
            "ma20": lv_s[2],
            "ma20_raw": lv_s[2],
            "p75_gain_pct": round((lv_s[3] / lv_s[2] - 1) * 100, 2),
            "p90_gain_pct": round((lv_s[4] / lv_s[2] - 1) * 100, 2),
            "p75_raw_pct": sox["center_parts"]["p75_raw_pct"],
            "p90_raw_pct": sox["center_parts"]["p90_raw_pct"],
            "p75_clamp_pct": [3.0, 30.0],
            "p90_clamp_pct": [5.0, 45.0],
            "dist_days": sox["center_parts"]["dist_days"],
            "clamped": bool(sox["center_parts"]["clamped"]),
            "flow_mult_ref": 1.0,
            "linked_to": "SOX",
            "underlying_ma20": ma20,
            "underlying_p75_gain_pct": sox["center_parts"]["p75_gain_pct"],
            "underlying_p90_gain_pct": sox["center_parts"]["p90_gain_pct"],
        },
        "link": {
            "underlying": "SOX",
            "underlying_code": "^SOX",
            "direction": "inverse",
            "leverage": -3,
            "zone_rule": "SOXS zone = 6 − ^SOX zone (역방향: ^SOX Z5 과열 → SOXS Z1, ^SOX Z1 손절 → SOXS Z5)",
            "state_rule": "state_pct_from_center = −(^SOX MA20 대비 이격률) = %s%%" % _sgn(-sox_state),
            "formula": "SOXS_level_i = anchor × (1 − 3 × (^SOX_level_i ÷ ^SOX_anchor − 1)) → 레벨 순서 역배열(z1=^SOX z5 … z5=^SOX z1)",
            "anchor": {"soxs_price": p_s, "sox_price": S0, "asof": sox["asof"]},
            "underlying_zone_now": sox_zone,
            "underlying_levels": dict(zip(LINK_KEYS, L)),
            "underlying_pct_from_anchor": dict(zip(LINK_KEYS, [round(x, 2) for x in pct_from_now])),
            "own_pct_from_anchor": dict(zip(LINK_KEYS, [round(x, 2) for x in own_pct_s])),
            "pos_pct_check": {"sox": round(sox_pos, 2), "own": round(pos_s, 2),
                              "mirror_sum": round(pos_s + sox_pos, 2)},
        },
        "stats": conv_stats(p_s, -3, p_s),
        "state_pct_from_center": _r2_half_up(-sox_state),
    })

    d.setdefault("method", {})["linked"] = LINKED_METHOD
    for it in (soxl, soxs):
        a = [float(it["levels"][k]) for k in LINK_KEYS]
        assert all(a[i] > a[i - 1] for i in range(1, 5))
        b = it["bounds"]
        assert all(b[i] > b[i - 1] for i in range(1, 4))
        assert _gauge5_zone(a, it["price"]) == it["zone_now"]
        assert _legacy_bounds_zone(b, it["price"]) == it["zone_now"]
    assert soxl["zone_now"] == sox_zone and soxs["zone_now"] == 6 - sox_zone
    return True


def canon(obj):
    return json.dumps(obj, sort_keys=True, ensure_ascii=False, allow_nan=False)


def main(argv=None):
    ap = argparse.ArgumentParser(description="health_gauge.json 자동 재계산 (공개 API만)")
    ap.add_argument("--root", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                    help="저장소 루트 (watchlist.json · levels.json · health_gauge.json 위치)")
    ap.add_argument("--timeout", type=float, default=20.0)
    ap.add_argument("--retries", type=int, default=2)
    args = ap.parse_args(argv)

    if np is None:
        print("ERROR: numpy 가 필요합니다 — pip install numpy", file=sys.stderr)
        return 2
    root = os.path.abspath(args.root)
    wl_path = os.path.join(root, "watchlist.json")
    levels_path = os.path.join(root, "levels.json")
    out_path = os.path.join(root, "health_gauge.json")

    wl = json.load(open(wl_path, encoding="utf-8"))
    lv_cfg = json.load(open(levels_path, encoding="utf-8")) if os.path.exists(levels_path) else {}
    breakouts = lv_cfg.get("breakout", {}) if isinstance(lv_cfg, dict) else {}
    prev = None
    if os.path.exists(out_path):
        try:
            prev = json.load(open(out_path, encoding="utf-8"))
            if not isinstance(prev, dict) or not isinstance(prev.get("items"), dict):
                prev = None
        except Exception as exc:  # noqa: BLE001
            print("[warn] 직전 health_gauge.json 읽기 실패 → 새로 계산: %s" % exc)
            prev = None
    prev_items = (prev or {}).get("items") or {}

    fetcher = Fetcher(timeout=args.timeout, retries=args.retries)
    items = {}
    failed = []
    carried = []
    for it in wl:
        key = it.get("key")
        if not key or key in SKIP_KEYS:
            continue
        try:
            built = build_item(it, fetcher, prev_items.get(key), breakouts)
            if built is not None:
                items[key] = built
        except Exception as exc:  # noqa: BLE001 — 종목별 격리: 실패해도 전체를 깨지 않는다
            failed.append(key)
            old = prev_items.get(key)
            if isinstance(old, dict) and isinstance(old.get("levels"), dict):
                items[key] = json.loads(json.dumps(old))   # 직전 값 그대로 보존
                carried.append(key)
                print("[warn] %s 갱신 실패 → 직전 값 보존: %s" % (key, exc))
            else:
                print("[warn] %s 갱신 실패 · 직전 값 없음 → 건너뜀: %s" % (key, exc))

    # ---- existing(참고용 옛 watchlist 값) 은 항상 현재 watchlist/levels 에서 최신으로 동기화 ----
    for it in wl:
        key = it.get("key")
        if key in items:
            items[key]["existing"] = {
                "stop": it.get("stop"),
                "target": it.get("target"),
                "breakout": breakouts.get(key),
            }

    # ---- macro: 미 10년물 (TNX 가 있으면 그 값 사용, 없으면 직전 macro 보존) ----
    macro = dict((prev or {}).get("macro") or {})
    tnx = items.get("TNX")
    if tnx and tnx.get("price"):
        us10y = float(tnx["price"])
        prev_close = tnx.get("prev_close")
        macro.update({
            "us10y": round(us10y, 3),
            "us10y_prev": round(float(prev_close), 3) if prev_close is not None else macro.get("us10y_prev"),
            "us10y_symbol": "^TNX",
            "us10y_asof": "%s-%s-%s" % (str(tnx.get("asof", ""))[:4], str(tnx.get("asof", ""))[4:6], str(tnx.get("asof", ""))[6:8]),
            "base_rate": BASE_RATE,
            "rate_adj": round(BASE_RATE / us10y, 4) if us10y else macro.get("rate_adj"),
            "flow_k": FLOW_K, "flow_window": FLOW_WINDOW,
            "stop_pct": STOP_PCT, "shakeout_default_pct": SHAKEOUT_PCT,
            "shakeout_clamp": [-5.0, -1.5],
            "p_window_days": P_WINDOW, "fb_window_days": FB_WINDOW,
        })
    else:
        macro.setdefault("base_rate", BASE_RATE)
        macro.setdefault("flow_k", FLOW_K)
        macro.setdefault("flow_window", FLOW_WINDOW)
        macro.setdefault("stop_pct", STOP_PCT)
        macro.setdefault("shakeout_default_pct", SHAKEOUT_PCT)
        macro.setdefault("p_window_days", P_WINDOW)
        macro.setdefault("fb_window_days", FB_WINDOW)

    method = dict((prev or {}).get("method") or default_method())
    zones = (prev or {}).get("zones") if isinstance((prev or {}).get("zones"), list) and len((prev or {}).get("zones") or []) == 5 else ZONES

    new = {
        "version": (prev or {}).get("version") or "1.0",
        "title": (prev or {}).get("title") or "Dicle 5칸 체력 게이지",
        "updated_at": (prev or {}).get("updated_at") or "",
        "disclosure": (prev or {}).get("disclosure") or DISCLOSURE,
        "method": method,
        "macro": macro,
        "zones": zones,
        "items": items,
    }

    # ---- SOXL·SOXS ↔ ^SOX 연동 (실패해도 SOXL/SOXS 자체 계산값은 유지) ----
    try:
        apply_sox_link(new)
    except Exception as exc:  # noqa: BLE001
        print("[warn] ^SOX 연동 실패 → SOXL/SOXS 자체 계산값 유지: %s" % exc)

    # ---- 변경 감지 (updated_at 제외) ----
    if prev is not None and canon(new) == canon(prev):
        print("[skip] health_gauge.json 변경 없음 (%d종목 · %s)" % (len(items), new["updated_at"]))
        if failed:
            print("[note] 이번 실행 갱신 실패(직전 값 보존) 종목: %s" % ", ".join(failed))
        return 0

    now = datetime.datetime.now(KST)
    new["updated_at"] = now.strftime("%Y-%m-%dT%H:%M:%S+09:00")
    tmp_path = out_path + ".tmp"
    with open(tmp_path, "w", encoding="utf-8") as f:
        json.dump(new, f, ensure_ascii=False, indent=1, allow_nan=False)
    os.replace(tmp_path, out_path)
    print("wrote health_gauge.json items=%d updated_at=%s failed=%s carried=%s"
          % (len(items), new["updated_at"], failed, carried))
    # 요약표
    print("%-14s %12s %11s %11s %11s %11s %11s  z  %8s" % ("key", "price", "z1", "z2", "z3(MA20)", "z4", "z5", "state%"))
    for k, e in items.items():
        l = e["levels"]
        print("%-14s %12s %11s %11s %11s %11s %11s  %s  %+7.2f" % (
            k, _fmt0(e["price"]), _fmt0(l["z1_stop"]), _fmt0(l["z2_shakeout"]), _fmt0(l["z3_center"]),
            _fmt0(l["z4_p75"]), _fmt0(l["z5_p90"]), e.get("zone_now"), float(e.get("state_pct_from_center") or 0)))
    return 0


def _fmt0(v):
    if v is None:
        return "–"
    return ("%.4f" % v).rstrip("0").rstrip(".") if abs(v) < 100 else "{:,.0f}".format(v)


if __name__ == "__main__":
    sys.exit(main())

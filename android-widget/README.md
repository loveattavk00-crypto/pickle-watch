# DicleWidget — Dicle 상황판 안드로이드 네이티브 위젯

`Dicle 상황판` v5 웹앱(`https://loveattavk00-crypto.github.io/pickle-watch/`)의 디자인·계산식을
안드로이드 순정 위젯으로 옮긴 Kotlin 프로젝트입니다. **외부 광고·추적·계정 연동 없음, 개인정보 0건.**

## 위젯 2종

| 위젯 | 크기 | 구성 |
|---|---|---|
| **Dicle 4×2 컴팩트** | 4×2 | 상단 1줄 3대 신호등(VIX · VKOSPI · BTC DVOL) + 위험/경계/목표 근접 우선 핵심 4종목 2×2 + 우상단 [↻] + 마지막 갱신 시각 |
| **Dicle 4×4 전광판** | 4×4 | 상단 1줄 3대 신호등 + 전 종목 2열 전광판(2종목/행, 50dp 초슬림 → 23종목 12줄이 4×4 한 화면에 스크롤 없이 표시, 더 작게 줄인 경우만 스크롤) |

### v1.3 변경 — 원격 JSON 100% 제어 (APK 재설치 없이 종목·코인·신호등·테마 변경)
- **중복 타일 원격 제외**: `levels.json` 의 `tile_exclude`(없으면 기본 `["VIX", "VKOSPI"]`)를 읽어 하단 종목 타일에서 동적으로 제외. 상단 `VIX` 신호등과 중복되던 `VIX 공포` 타일 제거.
- **업비트 코인 동적 호출**: 하드코딩 대신 `watchlist.json` 에서 `source == "upbit"` 인 모든 종목의 `symbol` 을 모아 `/v1/ticker?markets=...` 로 호출(Bithumb 폴백도 `KRW-XRP → XRP_KRW` 처럼 동적 변환). 리플 `KRW-XRP` 연결 포함.
- **3대 신호등 5단 원격 테마 + `보정 VKOSPI`**: `levels.json` 의 `signals.bands` · `signals.dvol_bands` 로 배경색·테두리색·라벨(`과방심`·`정상`·`경계초입`·`고경계`·`공포극단`)을 적용. `VKOSPI` 는 원값을 보여 주며 판정은 `(VKOSPI / HV20) × 15` 보정값으로 계산(Yahoo `^KS11` 일봉 20일 역사적 변동성, 실패 시 `signals.vkospi_hv20_fallback` 38.54)하고 카드 하단에 `보정 16.4 · HV20 38.54` 병기. `signals.vkospi_hv20_norm=false` 면 원값 판정.
- **미국 프리/애프터마켓**: CNBC `ExtendedMktQuote.last` 가 유효한 정규장 외 세션(`PRE_*` / `AFT`·`POST_*`, 또는 `last_timedate` AM/PM 폴백)이면 실시간 프리/애프터 가격·등락률을 우선 표시하고 타일 이름 옆에 작은 **`PRE`/`AFT` 배지** 표시 (`IONQ`·`ANT`·`NVDA`·`SOXS` 등).
- **목표치 세로선 원격 색상**: `levels.json` 의 `theme.target_marker`(기본 핫핑크 `#f472b6`)를 모든 종목 게이지의 100% 목표치 세로선 색으로 적용.
- `default_watchlist.json`(24종목, 표시 23개 · 리플 포함) · `default_levels.json`(signals · tile_exclude · target_marker 포함) 최신 동기화, 미사용 `KBANK` 참조 정리, `versionCode 4` · `versionName "1.3.0"`.

### v1.2 변경
- **4색 온도계 전 종목 점등** (PC `오이 v11.5` · 웹 `Dicle 상황판` 과 100% 동일): `자동`·`2R` 종목도 `%` 구간대로 카드가 켜진다 (`자동`/`2R` 배지는 그대로 유지, 자동 범위 하단은 실제 손절가가 아니므로 `손절!` 대신 숫자 `%` + 빨강).
- 🔴 `0~19%` / `손절!` — `#991b1b` / `#f87171`
- 🧡 `20~39%` — 주황 RED-ORG `#d9461a` / `#fda47a`
- 🟢 `40~79%` — 초록 `#166534` / `#4ade80` (평온)
- 🩵 `80~100%` / `목표✓` / `돌파!` — 하늘 `#075985` / `#38bdf8`
- 기본 자산(`default_watchlist.json` 22종목 · `default_levels.json` 돌파선 4개)을 최신 `watchlist.json`·`levels.json` 과 바이트 단위로 동기화.
- **원격 `theme` 설정**: `levels.json` 의 `theme` 블록(`light_auto` · `thresholds` · `colors`)을 읽어 색·구간 기준·자동 점등 여부를 반영한다. 없거나 잘못된 hex·구간이면 위 4색 온도계 기본값으로 폴백 — 앞으로는 APK 재설치 없이 JSON 데이터만 고쳐 바꿀 수 있다.
  ```json
  "theme": {
    "light_auto": true,
    "thresholds": { "danger": 20, "warn": 40, "calm": 80 },
    "colors": {
      "danger": { "bg": "#991b1b", "border": "#f87171" },
      "warn":   { "bg": "#d9461a", "border": "#fda47a" },
      "calm":   { "bg": "#166534", "border": "#4ade80" },
      "over":   { "bg": "#075985", "border": "#38bdf8" }
    }
  }
  ```

### v1.1 변경
- **터치 동작 분리**: 종목 카드·목록 터치는 기본 **없음** (실수로 눌러도 앱/웹으로 안 튕김). 설정 앱에서 `없음 (기본)` / `새로고침` / `웹 상황판 열기` 선택.
- **제목 `Dicle 상황판`** 터치 → 웹 상황판 열기, 우상단 **[↻]** → 즉시 새로고침 (항상 고정).
- **배경 투명도 0~100%** · **카드 투명도 0~100%** 슬라이더(5% 단위, 기본 0% 불투명) + 설정 앱 상단 실시간 미리보기.
  투명도는 위젯 외곽 배경과 카드 배경·테두리에만 적용되며, **텍스트·흰색 게이지 바·형광 노랑 핀은 항상 100% 불투명**.
- **초슬림 4×4**: 행 높이 64dp→50dp, 신호등 56dp→42dp, 헤더 22dp→18dp, 패딩 6dp→4dp 압축으로 22종목 전체가 1화면에 들어간다.
- 잠금화면(`keyguard`) 위젯은 지원하지 않고 홈 화면(`home_screen`) 전용입니다.

### 디자인 (Dicle 상황판 v5와 100% 통일 · 4색 온도계)
- 🔴 `<20%` / `손절!` — 배경 `#991b1b` · 테두리 `#f87171`
- 🧡 `20~39%` (RED-ORG) — 배경 `#d9461a` · 테두리 `#fda47a`
- 🟢 `40~79%` (평온) — 배경 `#166534` · 테두리 `#4ade80`
- 🩵 `80%+` / `목표✓` / `돌파!` — 배경 `#075985` · 테두리 `#38bdf8`
- ⚪ 미수신(대기) — 배경 `#131c2e` · 테두리 `#273449`
- 게이지 바는 Canvas Bitmap으로 직접 그립니다: 어두운 트랙 + 흰색 `#f1f5f9` 채움 +
  25·50·75% 4등분 눈금(흰 바 위 어두운 컷, 3색 확장 게이지는 20·40·60%) +
  🔴/🟢/🩵 경계 틱 + **형광 노랑 `#ffe600` 핀 + 검정 1px 외곽선**.

## 데이터 (모두 공개 데이터)
- `watchlist.json` · `levels.json` — GitHub `loveattavk00-crypto/pickle-watch` `main`
- CNBC quote 웹서비스 — `.VIX`, `.KSVKOSPI`, `.KS11`, `.SOX`, 미국주식, 금, 원/달러, 미 10년물 (프리/애프터마켓 `ExtendedMktQuote` 포함)
- Upbit 공개 API (실패 시 Bithumb 보조) — `watchlist.json` 의 `source == "upbit"` 종목을 동적으로 호출 (`KRW-BTC`, `KRW-AVAX`, `KRW-XRP` …)
- Deribit 공개 API — `BTC DVOL`
- Yahoo `^KS11` 일봉 — VKOSPI 보정용 HV20(20일 역사적 변동성)
- TradingView 공개 스캐너 — 한국주식 (`KRX:005930` 등)
- 마지막 정상 스냅샷은 `SharedPreferences`에 캐싱 → 오프라인/일시 오류에도 빈 화면 없음.
  첫 실행 오프라인용 기본 목록은 `app/src/main/assets/default_*.json`에 내장.
- 갱신: `WorkManager` 15분 주기(네트워크 연결 시) + `android:updatePeriodMillis="1800000"` +
  위젯 [↻] 즉시 갱신.

## GitHub Actions로 APK 빌드 (1회 붙여넣기)

GitHub App 토큰에는 `workflows` 권한이 없어 `.github/workflows/`에 직접 푸시하지 않았습니다.
`android-widget/BUILD_WORKFLOW_TEMPLATE.yml` 내용을 그대로 복사해 GitHub 웹에서
`.github/workflows/build-apk.yml` 파일로 1회 만드시면 됩니다.

1. GitHub 저장소 → **Add file → Create new file**
2. 파일 이름: `.github/workflows/build-apk.yml`
3. `android-widget/BUILD_WORKFLOW_TEMPLATE.yml` 내용을 붙여 넣고 **Commit changes**
4. **Actions** 탭 → `Build DicleWidget APK` 실행 완료(~3분) 확인
5. **Releases** 페이지에서 최신 `DicleWidget APK (build #N)` → `app-debug.apk` 다운로드 → 폰에서 설치
   (또는 Actions 실행 화면 하단 **Artifacts → DicleWidget-debug-apk.zip** → 압축 풀기)

## 로컬 빌드

```bash
cd android-widget
./gradlew assembleDebug        # 또는 gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```
요구 환경: JDK 17, Android SDK platform 35 + build-tools 35.0.0, Gradle 8.9.

## 프로젝트 구조

```
android-widget/
├─ settings.gradle.kts · build.gradle.kts · gradle.properties
├─ gradle/wrapper/ (Gradle 8.9) · gradlew · gradlew.bat
├─ BUILD_WORKFLOW_TEMPLATE.yml   ← .github/workflows/build-apk.yml 로 붙여넣을 내용
└─ app/src/main/
   ├─ AndroidManifest.xml
   ├─ assets/default_watchlist.json · default_levels.json   (첫 실행 오프라인 기본값)
   ├─ java/com/dicle/widget/
   │  ├─ MainActivity.kt            (위젯 추가·새로고침·상태 표시)
   │  ├─ data/Models.kt
   │  ├─ data/GaugeMath.kt          (index.html 게이지·신호등 계산식 포팅)
   │  ├─ data/WidgetSettings.kt     (카드 터치 동작 · 배경/카드 투명도 설정 저장)
   │  ├─ data/QuoteFetcher.kt       (CNBC · Upbit/Bithumb · TradingView · Deribit)
   │  ├─ data/RefreshEngine.kt      (병렬 수집 + 캐시 병합)
   │  ├─ data/SnapshotStore.kt      (SharedPreferences 스냅샷 캐시)
   │  ├─ work/RefreshWorker.kt · RefreshScheduler.kt  (WorkManager 15분)
   │  └─ widget/
   │     ├─ WidgetModels.kt         (GaugeView · SignalView · 컴팩트 4종목 선정)
   │     ├─ WidgetRenderer.kt       (v5 디자인 Bitmap 렌더러)
   │     ├─ WidgetUpdater.kt        (RemoteViews 조립 · PendingIntent)
   │     ├─ WidgetProviders.kt      (4×2/4×4 AppWidgetProvider)
   │     ├─ DicleFullWidgetService.kt (전광판 스크롤 2열 ListView)
   │     └─ WidgetActionReceiver.kt ([↻] 즉시 갱신)
   └─ res/ (layout · drawable · values · xml · mipmap)
```

## 디자인 미리보기

실제 `WidgetRenderer`(Canvas Bitmap)로 렌더링한 미리보기 이미지입니다.

| 4×2 컴팩트 | 3대 신호등 | 전광판 카드 한 줄 |
|---|---|---|
| ![컴팩트](preview/compact_4x2_preview.png) | ![신호등](preview/signals_preview.png) | ![카드](preview/full_card_row_preview.png) |

| 4×4 초슬림 22종목 1화면 (투명도 0%) | 투명도 40% 적용 | 투명도 전/후 비교 |
|---|---|---|
| ![4x4 슬림](preview/full_4x4_slim_preview.png) | ![투명도 40%](preview/transparency_40_preview.png) | ![전후 비교](preview/transparency_before_after.png) |

## 개인정보
- 수집·저장하는 개인정보 없음. 계좌·보유수량·이메일·전화번호·위치 접근 없음.
- 인터넷 권한은 공개 시세 조회에만 사용합니다.

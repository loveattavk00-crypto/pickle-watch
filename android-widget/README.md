# DicleWidget — Dicle 상황판 안드로이드 네이티브 위젯

`Dicle 상황판` v5 웹앱(`https://loveattavk00-crypto.github.io/pickle-watch/`)의 디자인·계산식을
안드로이드 순정 위젯으로 옮긴 Kotlin 프로젝트입니다. **외부 광고·추적·계정 연동 없음, 개인정보 0건.**

## 위젯 2종

| 위젯 | 크기 | 구성 |
|---|---|---|
| **Dicle 4×2 컴팩트** | 4×2 | 상단 1줄 3대 신호등(VIX · VKOSPI · BTC DVOL) + 우상단 실시간 `TextClock`(HH:mm) · [↻] + 위험/경계/목표 근접 우선 핵심 4종목 2×2 |
| **Dicle 4×4 대시보드** | 4×4 | 왼쪽 = 날씨 블록 + 초대형 `TextClock`(v1.6부턴 가로 한 줄 `HH:mm`) + 날짜 · 오른쪽 = 코스피·나스닥·S&P500·VIX(+VKOSPI)·삼성전자·앤트로픽 6줄 스파크라인 · 하단 = 뉴스 헤드라인 4줄(탭하면 원문) |

## v1.6.1 — 네이티브 탁상시계 모드 + 겹침·잘림 수정 (`versionCode 8` · `1.6.1`)

- **앱 아이콘 = 네이티브 탁상시계 대시보드 (`DashboardActivity`, 런처 · 가로 고정 `sensorLandscape`)**:
  v1.5/v1.6 처럼 웹 `Dicle 상황판`을 여는 대신, 앱을 열면 곧바로 **천안 날씨 + 초대형 1초 시계(`HH:mm` + 작은 `:ss`) + 시세 6칸 스파크라인 + 주요 뉴스 4줄**이 전체화면 몰입(상태바·내비바 숨김 · `FLAG_KEEP_SCREEN_ON`)으로 뜬다. 태블릿을 시계 대용으로 세로/가로 어느 방향에 놓아도 `sensorLandscape` 로 가로 유지(180° 뒤집어도 회전).
  - 왼쪽 35%: `ClockPanelView` — 날씨 4줄(아이콘+기온 / 천안 최고·최저 / 미세 / 초미세, 폭에 맞춰 자동 축소) + 초대형 한 줄 시계 + `12.31 목` 날짜
  - 오른쪽 65%: `DashboardRenderer.drawMarketPanel` — 코스피·나스닥·S&P500·VIX(보조 VKOSPI)·삼성전자·앤트로픽 6줄(3색 직관 유지)
  - 하단 전 폭: 주요 뉴스 4줄(NewsFilter 적용 · 탭하면 원문 브라우저)
  - 상단 바: `갱신 HH:mm:ss` + 우상단 자동 흐림 미니 필 **[↻ 새로고침] [📊 Dicle 웹] [⚠/🔋 배터리 최적화] [⚙ 설정]** — 필은 패널 위에 겹치지 않고 상단 바에 있어 첫 시세 카드를 가리지 않는다.
  - **[📊 Dicle 웹]** 을 눌렀을 때만 기존 WebView `MainActivity`(Dicle 상황판)가 열리고, 뒤로가기(또는 WebView 필의 🗗)로 탁상시계에 복귀한다.
  - 배터리 최적화 제외(첫 실행 1회 팝업 · 필 ⚠/🔋 · `SettingsActivity` 상태/버튼)는 v1.6 그대로 유지.
  - 탁상시계는 캐시 스냅샷을 즉시 표시하고 5분 넘게 오래됐으면 자동으로 `RefreshEngine` 을 돌린다(갱신이 끝나면 prefs 리스너로 화면·위젯이 즉시 새로 그려진다).
- **4×4 위젯 · 전체화면 공용 시세 카드 겹침·잘림 수정 (`MarketRowSpec`)**
  - 원인: 카드 높이만 보고 글자 크기를 정하고(`h/33dp`), 스파크라인이 카드 폭 36%를 먹은 뒤 종목명·등락률을 같은 x 범위에 그려 폴드 좁은 위젯에서 `코1.. 16%` / `5,17…` 처럼 겹치고 잘렸다.
  - 수정: 텍스트 열과 스파크라인 열을 완전히 분리, 스파크라인 폭을 카드 폭 30% 이하로 축소, 한 줄의 두 텍스트(이름+등락률 / 현재가+보조값) 폭 합이 텍스트 열을 넘으면 **글자 크기를 비례 자동 축소** — `…` 말줄임 없이 전체가 들어간다.
  - 왼쪽 패널 비중을 0.42 → **0.35** (오른쪽 0.65)로 줄여 시세 6줄에 자리를 줬고, 왼쪽 날씨는 4줄(날씨 0.36 / 시계 0.56 / 날짜 0.08)로 재배분해 `천안 최고 +4° · 최저 -5°` · `미세 11 좋음` · `초미세 9 좋음` 이 절대 잘리지 않는다.
  - `WidgetUpdater` 가 날씨 비트맵을 왼쪽 패널 padding 2dp 안 실제 ImageView 픽셀 크기와 똑같이 그린다(fitXY 왜곡 제거).

## v1.6 — 별도 앱 `날씨시계피클` (기존 DicleWidget 과 동시 설치)

기존 `DicleWidget`(v1.3/v1.4/v1.5, `applicationId com.dicle.widget`)을 **덮어쓰지 않고 나란히 동시에 설치**되는 변형입니다.

- **새 applicationId `com.dicle.widget.dash`** · 앱 이름 **`날씨시계피클`** · `versionCode 7` · `versionName "1.6.0"`. Kotlin 패키지(`namespace com.dicle.widget`)와 서명 키스토어는 그대로 — 설치하면 런처·위젯 목록에 `날씨시계피클`(4×4 · 4×2) 이 따로 보인다. 갤럭시 폴드의 위젯 스택(겹치기)에 v1.3 위젯과 함께 넣어 스와이프로 오갈 수 있다.
- **배터리 최적화 제외(Doze 화이트리스트)**: `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 권한 추가. 첫 실행 때 아직 미허용이면 **딱 1회** `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 시스템 허용 팝업을 띄운다(`dicle_dashboard` SharedPreferences `battery_ask_shown` 으로 중복 방지). 팝업을 못 여는 기기는 배터리 최적화 설정 목록으로 안전 폴백.
  - 전체화면 우상단 미니 필에 **⚠(미허용 · 주황 강조) / 🔋(허용 · 흐리게)** 버튼 추가 — 누르면 재요청(이미 허용이면 설정 목록).
  - `SettingsActivity` 에 **"배터리 최적화 제외: 허용됨 / 미허용"** 상태 표시 + `배터리 최적화 제외 허용하기 (시스템 팝업)` 버튼.
- **뉴스 잡뉴스 필터(`NewsFilter`)**: `[인사]`·`인사]`·부고·동정·기부·나눔·사회공헌·봉사·캠페인·모집·선발·채용·취임·임명·승진·전보·화환·장학·후원·위촉·표창·훈포장·명예 같은 단순 인사·기부·행사 뉴스를 제외하고 주식·경제·실적·공시·정책·기술 핵심 뉴스만 위젯에 남긴다. 전부 걸러져 0건이면 원본을 그대로 유지(폐백).
- **4×4 위젯 시계 한 줄**: `TextClock` 포맷을 `HH\nmm`(2줄 "14" / "25" 로 깨짐) → **`HH:mm` 한 줄**(`singleLine`, `maxLines=1`, `letterSpacing=-0.02`)로 바꿨다. 글자 크기는 `DashboardLayout.clockFontDpFor()` 가 왼쪽 패널 안쪽 가로 폭 안에 `HH:mm` 5글자가 꼭 차는 크기를 계산한다(폭 280dp 부근 ≈ 44dp).
- 이전 v1.5 의 전체화면 몰입형 WebView 대시보드 · `FLAG_KEEP_SCREEN_ON` · 위젯 2종(4×4 · 4×2)은 그대로 유지. (v1.6.1 부터 앱 아이콘은 네이티브 탁상시계이고 WebView 는 [📊 Dicle 웹] 으로만 연다.)

## 앱 아이콘 = 전체화면 대시보드 (v1.5)

앱 아이콘을 누르면 `https://loveattavk00-crypto.github.io/pickle-watch/` 가 **진짜 전체화면 몰입형(상태바·내비게이션 바 숨김) WebView 대시보드**로 열립니다. 위젯 2종은 v1.4 와 100% 동일합니다.

### v1.5 변경 — 전체화면 앱 모드 + 위젯 설정 분리
- **`MainActivity` → 전체화면 WebView 대시보드**: JavaScript · `domStorageEnabled`(페이지의 `localStorage` — `dicle_avg_v1` 평단, `dicle_theme` 테마 유지) · `databaseEnabled` · 캐시(LOAD_DEFAULT) 활성, 핀치 줌 허용(버튼 숨김), `viewport` 메타 적용(wide viewport). 같은 GitHub Pages 호스트는 WebView 안에서, 외부 링크는 기본 브라우저로 엽니다.
- **진짜 전체화면 몰입**: `WindowCompat.setDecorFitsSystemWindows(false)` + `WindowInsetsControllerCompat.hide(systemBars())` · `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`(위에서 쓸어내리면 상태바·내비바가 잠시 나타났다 사라짐), 컷아웃 영역까지 꽉 채우는 테마(`AppTheme.Dashboard`).
- **`FLAG_KEEP_SCREEN_ON` 기본 ON**: 베드사이드·책상 상시 표시용. 대시보드 우상단 **[🔆]** 버튼 또는 위젯 설정 화면의 `앱 화면 항상 켜짐` 체크박스로 끄고 켜며, 설정은 `dicle_dashboard` SharedPreferences 에 저장됩니다.
- **우상단 작은 플로팅 필** (반투명 · 4.5초 뒤 자동으로 alpha 0.32 로 흐려짐, 터치하면 다시 선명):
  `↻` 대시보드 새로고침(페이지 자체 `refreshAll()` 로 no-store 재수집, 실패 시 전체 reload) · `🌓` 다크/라이트 테마 전환(페이지의 테마 버튼을 대신 클릭, localStorage 유지) · `🔆/🔅` 화면 항상 켜짐 · `⚙` 위젯 설정(`SettingsActivity`).
- **뒤로가기**: WebView 히스토리가 있으면 뒤로, 없으면 앱 종료.
- **오프라인·오류 안내**: 메인 프레임 로드 실패(네트워크 오류·HTTP 4xx/5xx) 시 `📡 대시보드를 불러오지 못했습니다` + 사유 + **[다시 시도]** 버튼. 로딩 중에는 화면 맨 위 3dp 진행 막대.
- **위젯 설정 화면 분리**: v1.4 의 설정 화면(터치 동작 · 배경/카드 투명도 · 위젯 추가 · 지금 새로고침 · 상태 표시)은 `SettingsActivity` 로 옮겨 대시보드 우상단 **[⚙]** 에서 엽니다. 설정 화면의 `전체화면 대시보드 열기` 버튼은 외부 브라우저 대신 앱 대시보드로 돌아갑니다. `앱 화면 항상 켜짐` 체크박스 추가.
- 패키지명 `com.dicle.widget` · 디버그 서명 동일(덮어쓰기 설치 가능). `versionCode 6` · `versionName "1.5.0"`. **위젯 4×4 · 4×2 · RefreshEngine · 원격 JSON 은 변경 없음.**

### v1.4 변경 — 대시보드 레이아웃 (TextClock · 날씨 · 스파크라인 · 3색 · 뉴스)
- **항상 흘러가는 시계 (`TextClock`)**: v1.3까지는 시계가 없거나 비트맵 글자라 갱신 때만 바뀌었다. v1.4 4×4는 안드로이드 네이티브 **`TextClock`**(`HH\nmm` — 시간/분 2줄 스택)과 날짜 `TextClock`(`M.d EEE`)을 레이아웃에 직접 두어 시스템이 매분 갱신한다 → Doze·배터리 최적화와 무관하게 절대 멈추지 않는다. 4×2 컴팩트 헤더에도 `TextClock`(HH:mm)을 넣었다.
- **초대형 · 고휘도 시계**: 왼쪽 패널의 날씨 블록 아래를 꽉 채우고, 글자 크기를 위젯 크기에서 자동 계산(4×4 기준 약 56dp, `sans-serif-condensed` Bold, 순백 `#FFFFFF`). 위젯을 키우면 시계도 함께 커진다(16~120dp).
- **오른쪽 시장 패널 단순화 + 스파크라인**: 22종목 숫자 타일을 없애고 **코스피 · 나스닥 · S&P500 · VIX(보조: VKOSPI) · 삼성전자 · 앤트로픽** 6줄만 남겼다. 각 줄은 현재가·등락률 + Yahoo 일중 5분봉 종가를 `Canvas`로 그린 **굵은 이어지는 선 차트(스파크라인)** — 전일 종가 흰 점선 기준선·아래로 사라지는 그라디언트 채움·현재가 점 포함. (CNBC `.IXIC`·`.SPX` 추가)
- **3색 직관 상태**: 좋음(안정) = **초록 `#22C55E`/`#4ADE80`** · 불장(강세/상승) = **빨강 `#EF4444`/`#FF5C5C`** · 나쁨(하락/위험) = **파랑 `#3B82F6`/`#60A5FA`**. 줄 배경 틴트·테두리·왼쪽 강조 바·차트선·등락률 글자에 연동된다. 지수·종목은 등락 방향(오르면 빨강·내리면 파랑·보합 초록), VIX 줄은 5단 구간(과방심=빨강 · 정상=초록 · 경계초입 이상=파랑)으로 정한다.
- **하단 뉴스 헤드라인**: 연합뉴스 경제 RSS 최신 헤드라인 4줄을 **제목만 크게**(약 12.4dp Bold 순백) 표시. 줄마다 원문 기사 URL로 `PendingIntent`가 걸려 있어 **탭하면 기본 브라우저로 본문이 열린다** (제목 줄 "📰 주요 뉴스" 터치는 웹 상황판).
- **전체 고휘도화**: 4×4 대시보드의 모든 글자는 순백 `#FFFFFF` 또는 고휘도 3색만 사용(회색 `#666/#888/#999` 제거). 4×2 컴팩트 글자색도 `#FFFFFF`/`#E6EEFF` 수준으로 올렸다.
- **날씨 블록**(신규): Open-Meteo 공개 API로 천안 성정동 고정 좌표의 현재 기온·날씨 아이콘/라벨·오늘 최고/최저·미세먼지(PM10·PM2.5 등급)를 표시. **기기 위치 권한은 쓰지 않는다.**
- `default_watchlist.json`(28종목) · `default_levels.json` 최신 동기화, `versionCode 5` · `versionName "1.4.0"`. 4×4 스크롤 ListView(`DicleFullWidgetService`)는 제거.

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
- CNBC quote 웹서비스 — `.VIX`, `.KSVKOSPI`, `.KS11`, `.SOX`, `.IXIC`(나스닥), `.SPX`(S&P500), 미국주식, 금, 원/달러, 미 10년물 (프리/애프터마켓 `ExtendedMktQuote` 포함)
- Yahoo chart 공개 API — 스파크라인용 일중 5분봉(`^KS11`·`^IXIC`·`^GSPC`·`^VIX`·`005930.KS`·`ANT`)
- Open-Meteo 공개 API — 천안(36.815, 127.114) 날씨·미세먼지 (기기 위치 권한 없음)
- 연합뉴스 RSS — `yna.co.kr/rss/economy.xml` 경제 헤드라인 (실패 시 `news.xml` 폴백, 제목·링크만 보관)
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
   │  ├─ MainActivity.kt            (v1.5 전체화면 몰입형 WebView 대시보드 · 플로팅 필 · 뒤로가기 · 오류 안내)
   │  ├─ DashboardWeb.kt            (대시보드 URL · 호스트 판정 · 새로고침/테마 JS · 설정 키 — 순수 로직)
   │  ├─ DashboardPrefs.kt          (화면 항상 켜짐 설정 저장)
   │  ├─ SettingsActivity.kt        (구 MainActivity: 위젯 추가·새로고침·터치/투명도 설정·상태 표시)
   │  ├─ data/Models.kt
   │  ├─ data/GaugeMath.kt          (index.html 게이지·신호등 계산식 포팅)
   │  ├─ data/WidgetSettings.kt     (카드 터치 동작 · 배경/카드 투명도 설정 저장)
   │  ├─ data/QuoteFetcher.kt       (CNBC · Upbit/Bithumb · TradingView · Deribit)
   │  ├─ data/RefreshEngine.kt      (병렬 수집 + 캐시 병합)
   │  ├─ data/SnapshotStore.kt      (SharedPreferences 스냅샷 캐시)
   │  ├─ work/RefreshWorker.kt · RefreshScheduler.kt  (WorkManager 15분)
   │  └─ widget/
   │     ├─ WidgetModels.kt         (GaugeView · SignalView · 컴팩트 4종목 선정 · 시장 패널 6줄)
   │     ├─ WidgetRenderer.kt       (4×2 컴팩트 Bitmap 렌더러 · 배경 패널)
   │     ├─ DashboardRenderer.kt    (v1.4 4×4: 날씨 Bitmap · 스파크라인 시장 패널 · 3색 팔레트 · 레이아웃 계산)
   │     ├─ WidgetUpdater.kt        (RemoteViews 조립 · TextClock 크기 · 뉴스 PendingIntent)
   │     ├─ WidgetProviders.kt      (4×2/4×4 AppWidgetProvider)
   │     └─ WidgetActionReceiver.kt ([↻] 즉시 갱신)
   └─ res/ (layout · drawable · values · xml · mipmap)
```

## 디자인 미리보기 (v1.4)

실제 `DashboardRenderer`·`WidgetRenderer`(Canvas Bitmap)로 렌더링하고 레이아웃 비율(330dp×330dp, xxhdpi)대로 합성한 미리보기입니다. (시계 자리는 실제 기기에서는 `TextClock`이 그린다)

| 4×4 대시보드 (실시간 데이터: 하락장) | 4×4 대시보드 (3색 혼합 장세 예시: 상승 빨강 · 정상 초록 · 하락 파랑) |
|---|---|
| ![4x4 대시보드](preview/full_4x4_v14_preview.png) | ![4x4 대시보드 3색](preview/full_4x4_v14_preview_mixed.png) |

<details><summary>구버전 미리보기 (v1.1~v1.3 전광판)</summary>

| 4×2 컴팩트 | 3대 신호등 | 전광판 카드 한 줄 |
|---|---|---|
| ![컴팩트](preview/compact_4x2_preview.png) | ![신호등](preview/signals_preview.png) | ![카드](preview/full_card_row_preview.png) |

</details>

## 개인정보
- 수집·저장하는 개인정보 없음. 계좌·보유수량·이메일·전화번호·위치 접근 없음(위치 권한 미요청 — 날씨는 천안 고정 좌표).
- 인터넷 권한은 공개 시세·차트·날씨·뉴스 헤드라인 조회에만 사용합니다.

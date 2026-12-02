# 실시간 시세 흐름 주석 (realtime-flow-comments) 보고서

- 종류: 변경
- 작업 브랜치: `worktree-realtime-flow-comments`
- 계획서: [plan.md](plan.md)
- 작성일: 2026-12-02

## 1. 결과 요약

실시간 시세가 지나는 길(브라우저 → nginx → edge-gateway → marketdata와 그 반대 방향)의 48개 지점에 `[실시간 A-01]` 같은 번호표 주석을 달고, 바로 아래 줄에 앞 단계와 다음 단계의 위치를 적었다. 번호표 전체를 순서대로 모은 지도 문서 [`docs/architecture/realtime-flow.md`](../../architecture/realtime-flow.md)를 새로 만들고 README에 링크했다. 사실과 다르거나 빠진 기존 주석 7곳도 바로잡았다. 프로그램 동작은 바꾸지 않았다: 바뀐 코드 줄은 모두 주석이나 빈 줄이고, 기존 테스트와 E2E가 전·후 모두 통과했다. 사용자 요청으로 흐름 하나씩(A → E) 달고 흐름마다 함께 따라 읽었으며, 흐름마다 커밋을 나눴다.

| 항목 | 결과 |
|---|---|
| 백엔드 테스트 | 233개 통과 / 0개 실패 |
| 프론트엔드 테스트 | 42개 통과 / 0개 실패 (테스트 파일 6개, 타입 검사 포함) |
| E2E 시나리오 | 4단계 중 4단계 통과 (전·후 모두) |
| 주석만 바뀌었나 | 주석이 아닌 줄 변경 0줄 |
| 지도와 코드의 번호표 | 48개로 같음 |

## 2. 화면

### 2-A. 전·후 비교 (변경)

주석과 문서만 바꾼 작업이라 화면은 같아야 한다. 가격은 실시간이라 숫자는 다르다. 전(main)은 `origin/main`(`eed96bd`)을 따로 꺼내 띄워서 찍었다.

#### 첫 화면

| 전 (main) | 후 (이 작업) |
|---|---|
| ![전](shots/before/01-first-screen.png) | ![후](shots/after/01-first-screen.png) |

종목 목록과 차트 범례가 같은 모양으로 나온다(흐름 A로 연결이 열리고, REST로 첫 값을 받았다).

#### 30초 동안 지켜보기

| 전 (main) | 후 (이 작업) |
|---|---|
| ![전](shots/before/02-live-30s.png) | ![후](shots/after/02-live-30s.png) |

범례가 바뀐 횟수: 전 28번, 후 22번(기준 15번 이상). 시세가 들어오는 빈도에 따라 달라지는 숫자이고, 둘 다 매초 시세가 들어온다는 것을 보여 준다(흐름 B).

#### 다른 종목 누르기

| 전 (main) | 후 (이 작업) |
|---|---|
| ![전](shots/before/03-switch-market.png) | ![후](shots/after/03-switch-market.png) |

목록에서 선택되지 않은 첫 종목(USDC)을 누르면 선택 표시가 옮겨 가고 차트가 USDC로 바뀐다. 바꾼 뒤 10초 동안 범례가 바뀐 횟수: 전 9번, 후 8번(기준 3번 이상). 옛 구독을 풀고(흐름 D) 새로 구독하는(A-11) 길이 그대로 동작한다.

## 3. 어떻게 구현했나

계획서 5.4절의 번호표 규칙대로 달았다. 첫 줄은 `[실시간 <흐름>-<두 자리 번호>]`와 한 문장, 둘째 줄은 `앞 … · 다음 …`, 셋째 줄은 그 자리에서만 알 수 있는 사실이 있을 때만 쓴다.

| 흐름 | 번호표 | 커밋 | 함께 바로잡은 기존 주석(계획서 5.7) |
|---|---|---|---|
| A 연결 열기 | 13개 | `1142034` | nginx.conf 머리: 연결 칸 기본값이 이 파일에 없다는 것 |
| B 매초 시세 전달 | 14개 | `920cea9` | `StreamWebSocketHandler`의 5초·1MB 한도가 사실상 안 쓰임, 게이트웨이 `EventsController`가 1초가 아니라 200ms마다 묶음을 받음, `HttpEventTransport`의 재시도 간격과 끝없는 큐, `GatewayFanout`이 JSON을 몇 번 만드는지 |
| C 생존 신호·다시 연결 | 10개 | `4d623d8` | 하트비트 주석의 "보낸"을 "보낼 줄에 넣은"으로, 쓰기 오류에 Tomcat 20초 제한 추가 |
| D 구독 바꾸기·닫기 | 7개 | `d3efce3` | 게이트웨이의 상대가 nginx라는 것과 nginx `send_timeout` 60초 |
| E 보고 있는 종목 알리기 | 4개 | `5d9609f` | — |

| 파일 | 한 일 |
|---|---|
| [`docs/architecture/realtime-flow.md`](../../architecture/realtime-flow.md) | 새로 만듦. 읽는 법, 구간 ①~⑤, 흐름 A~E 표와 알아 둘 사실, 코드 밖(nginx·Tomcat·Spring)에서 일어나는 일과 근거, 개발 서버 차이, 번호표 규칙, 알려진 개선 거리 |
| [`README.md`](../../../README.md) | 지도 문서 링크 한 줄 |
| [`frontend/nginx.conf`](../../../frontend/nginx.conf), [`frontend/src/api/stream.ts`](../../../frontend/src/api/stream.ts) 외 프론트엔드 5개 | 번호표 |
| [`StreamWebSocketHandler.kt`](../../../backend/services/edge-gateway/src/main/kotlin/com/anthill/gateway/realtime/StreamWebSocketHandler.kt) 외 게이트웨이 9개, event-bus 2개, marketdata 8개, `backend/docker-compose.yml` | 번호표와 기존 주석 정정 |

**계획과 달라진 점**

- **흐름 하나씩 진행.** 계획서는 한 번에 다는 순서였지만, 사용자가 "하나씩 구현하면서 이해해 가는 게 맞겠다"고 해서 흐름마다 달고 멈춰 함께 따라 읽었다(계획서 5.2절에 반영). 커밋도 흐름마다 나눴다.
- **"전" 화면을 구현 뒤에 찍음.** 구현을 시작할 때 Docker가 꺼져 있어 "전" 화면을 먼저 찍지 못했다. 대신 E2E 때 `origin/main`을 따로 꺼내(`git archive`) 띄우고 찍었다. 주석만 바꾼 작업이라 결과는 같다.
- **주석 양 상한을 넘은 파일 3개.** 계획서 5.5절의 상한("파일 줄 수의 20%와 6줄 중 큰 값")을 `frontend/nginx.conf`(22줄, 상한 약 8줄), 게이트웨이 `application.yml`(9줄, 상한 6줄), `SubscriptionRegistry.kt`(12줄, 상한 9줄)가 넘었다. nginx.conf는 38줄 파일에 계획이 번호표 7개를 배정해 처음부터 상한과 맞지 않았다. 넘친 줄은 대부분 "이 파일에 없는 기본값"(`send_timeout` 60초, Tomcat 칸 8192 등)이라, 사용자와 정해 그대로 두었다.
- **줄인 셋째 줄 2개.** `StreamWebSocketHandler.kt`는 상한(26줄)을 넘지 않게, 지도 문서에 이미 있는 셋째 줄 두 개(B-09의 `lastSentAt`, C-02의 막힌 세션)를 코드에서 뺐다.
- **확인하고 쓴 사실.** `close()`를 앱 코드에서 부르지 않는다는 것(테스트만 부른다)과, `ReconcilePlanner.due`가 보고 있는 종목을 맨 앞에 둔다는 것은 코드를 검색·확인한 뒤 주석에 썼다.

## 4. 테스트

동작을 바꾸지 않는 작업이라 새 테스트 코드는 쓰지 않았다(사용자 확인). 기존 테스트 전부와 정적 검사로 확인했다.

| 확인한 것 | 방법 | 결과 |
|---|---|---|
| 바뀐 줄이 모두 주석이나 빈 줄인가 | `git diff -U0 origin/main -- backend frontend`에서 주석이 아닌 `+`/`-` 줄 찾기 | 0줄. 작업 중 이 검사가 편집 실수 3번(`=` 뒤 공백이 사라짐)을 잡아 되돌렸다 |
| 지도 문서와 코드의 번호표가 같은가 | 두 목록을 `diff` | 차이 없음, 48개 |
| Kotlin 주석 안 `/*` 같은 실수로 컴파일이 깨지지 않았나 | `bash .claude/skills/work-implement/check-build.sh` | 통과 |
| `docker-compose.yml`의 설정 JSON이 깨지지 않았나 | `docker compose config -q`, JSON 값에 `edge-gateway:8080/internal/events`가 그대로 있는지 | 통과 |
| 주석을 단 `application.yml`을 서버가 읽는가 | 백엔드 컨텍스트 로드 테스트(전체 테스트에 포함) | 통과 |
| 백엔드 기존 테스트 전부 | `bash .claude/skills/work-test/run-tests.sh backend` | 233개 통과, 실패·오류 0 |
| 프론트엔드 기존 테스트와 타입 검사 | `bash .claude/skills/work-test/run-tests.sh frontend` | 42개 통과 |
| 린트 | `cd frontend && npm run lint` | 통과 |

실행한 명령과 마지막 출력:

```text
$ bash .claude/skills/work-test/run-tests.sh backend
BUILD SUCCESSFUL in 39s
=== 테스트 결과 ===
통과 | 백엔드 테스트 (gradlew test)

$ bash .claude/skills/work-test/run-tests.sh frontend
 Test Files  6 passed (6)
      Tests  42 passed (42)
=== 테스트 결과 ===
통과 | 프론트엔드 테스트 (vitest run, tsc -b)
```

## 5. E2E

시나리오 파일: [e2e.mjs](e2e.mjs). 컨테이너 전체 실행(`docker compose up -d --build`), 주소 http://localhost:3000(nginx를 거치는 실제 길). 전은 `origin/main` 사본, 후는 이 worktree로 각각 띄웠다.

| 순서 | 사용자가 한 일 | 기대한 결과 | 실제 결과 | 캡처 |
|---|---|---|---|---|
| 1 | 첫 화면을 연다 | 종목 목록 10줄 넘음, 범례 값 있음 | 통과 (전·후) | [01-first-screen.png](shots/after/01-first-screen.png) |
| 2 | 30초 동안 지켜본다 | 범례가 15번 이상 바뀜 | 통과 (전 28번, 후 22번) | [02-live-30s.png](shots/after/02-live-30s.png), [02-live-30s.txt](shots/after/02-live-30s.txt) |
| 3 | 선택되지 않은 첫 종목을 누른다 | 선택이 옮겨 가고, 10초 안에 범례가 3번 이상 바뀜 | 통과 (전 9번, 후 8번) | [03-switch-market.png](shots/after/03-switch-market.png), [03-switch-market.txt](shots/after/03-switch-market.txt) |
| 4 | `docker compose exec frontend nginx -t` | `syntax is ok`, `test is successful` | 통과 (전·후) | [04-nginx-test.txt](shots/after/04-nginx-test.txt) |
| 5 | 끝 | 화면 오류 없음 | 0건 (전·후) | [result.json](shots/after/result.json) |

"전"을 처음 돌렸을 때 1단계가 실패했다. 화면이 marketdata가 막 켜지는 순간에 열려 첫 종목 목록 요청이 실패한 것("종목 목록을 불러오지 못했습니다")으로, 이 작업과 무관한 시작 타이밍 문제다. API가 응답하는 것을 확인한 뒤 다시 돌려 통과했고, "후"는 처음부터 API 응답을 확인한 뒤 돌렸다.

## 6. 남은 것

- **알려진 개선 거리.** 번호표를 달며 찾은 것들을 지도 문서 7절에 모았다. 사용자와 정한 대로 하나씩 따로 작업한다.
  - nginx `worker_connections`(1024, 웹소켓 하나가 2칸)와 `send_timeout`(기본 60초)을 우리 설정으로 적기
  - 게이트웨이가 넘쳤을 때 응답 없는 채로 남지 않게: `-XX:+ExitOnOutOfMemoryError`, 힙 크기 명시, `max-connections` 조정
  - 열린 세션 수 지표
  - 첫 재연결이 0초라 게이트웨이 재시작 때 모든 탭이 한꺼번에 붙음
  - `/api`의 nginx → 게이트웨이 연결 재사용(`proxy_http_version 1.1`, upstream `keepalive`)
  - `ConcurrentWebSocketSessionDecorator`의 5초·1MB 한도 정리
- **시작 직후 종목 목록 실패.** E2E에서 본 대로, 전체를 막 띄운 직후 화면을 열면 종목 목록 첫 요청이 실패하고 웹소켓이 다시 붙기 전까지 다시 받지 않는다(지금 main에도 있는 동작). 이번 범위가 아니라 기록만 남긴다.
- **어댑터 → marketdata 흐름(`market.*`)은 번호표를 달지 않았다**(계획서 8절).

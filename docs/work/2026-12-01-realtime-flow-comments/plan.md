# 실시간 시세 흐름 주석 (realtime-flow-comments) 계획서

- 상태: 확정 (2026-12-01)
- 종류: 변경
- 작업 브랜치: `worktree-realtime-flow-comments`
- 작성일: 2026-12-01

## 1. 한눈에 보기

차트가 1초마다 움직이기까지 시세는 marketdata → edge-gateway → nginx → 브라우저를 지나간다. 지금은 이 길이 파일 10여 개에 흩어져 있다. 그래서 코드를 읽다가 "이 함수는 전체에서 몇 번째 단계이고, 앞 단계와 다음 단계는 어느 파일에 있지?"를 알기 어렵다. 이번 작업에서는 길 위의 각 지점에 `[실시간 B-09]` 같은 **번호표 주석**을 달고, 바로 아래 줄에 **앞 단계와 다음 단계가 있는 파일·함수**를 적는다. 그리고 번호표 전체를 순서대로 모은 **지도 문서** 하나를 둔다. `git grep` 한 번이면 한 흐름의 단계가 순서대로 나온다. 프로그램 동작은 하나도 바꾸지 않는다(주석과 문서만 바뀐다). 화면도 그대로다.

## 2. 지금은 어떻게 동작하나

**코드 동작.** 실시간 시세 길은 아래 다섯 구간으로 이루어진다(사용자가 읽은 해설 문서와 같은 번호).

| 구간 | 무엇이 오가나 | 어디서 |
|---|---|---|
| ① 브라우저 → nginx | 웹소켓 `/ws` | [`frontend/src/api/stream.ts`](../../../frontend/src/api/stream.ts), [`frontend/nginx.conf`](../../../frontend/nginx.conf) |
| ② nginx → 게이트웨이 | 웹소켓 터널(①과 1:1) | [`frontend/nginx.conf`](../../../frontend/nginx.conf) 20-28행, [`WebSocketConfig.kt`](../../../backend/services/edge-gateway/src/main/kotlin/com/anthill/gateway/config/WebSocketConfig.kt), [`StreamWebSocketHandler.kt`](../../../backend/services/edge-gateway/src/main/kotlin/com/anthill/gateway/realtime/StreamWebSocketHandler.kt) |
| ③ marketdata → 게이트웨이 | HTTP `POST /internal/events` (`chart.*`, 매초) | [`LivePublisher.kt`](../../../backend/services/marketdata-service/src/main/kotlin/com/anthill/marketdata/live/LivePublisher.kt), [`HttpEventTransport.kt`](../../../backend/libs/event-bus/src/main/kotlin/com/anthill/eventbus/HttpEventTransport.kt), 게이트웨이 [`EventsController.kt`](../../../backend/services/edge-gateway/src/main/kotlin/com/anthill/gateway/realtime/EventsController.kt) |
| ④ 게이트웨이 → marketdata | HTTP `POST /internal/events` (`realtime.viewing.v1`, 10초마다) | [`ViewingPublisher.kt`](../../../backend/services/edge-gateway/src/main/kotlin/com/anthill/gateway/realtime/ViewingPublisher.kt), marketdata [`ingest/EventsController.kt`](../../../backend/services/marketdata-service/src/main/kotlin/com/anthill/marketdata/ingest/EventsController.kt) |
| ⑤ `/api` REST | 브라우저 → nginx → 게이트웨이 라우트 → marketdata | [`frontend/src/api/client.ts`](../../../frontend/src/api/client.ts), nginx.conf 14-18행, 게이트웨이 [`application.yml`](../../../backend/services/edge-gateway/src/main/resources/application.yml) 5-9행 |

**주석의 현재 모습.** 파일마다 머리 주석(KDoc)은 잘 쓰여 있다. 하지만 다음 세 가지가 부족하다.

1. **파일 사이의 순서가 없다.** 예를 들어 `GatewayFanout.deliver`를 읽을 때 "이걸 누가 부르고, 다음은 `StreamWebSocketHandler.send`다"라는 정보가 코드에 없다(빈 연결은 [`GatewayConfig.kt`](../../../backend/services/edge-gateway/src/main/kotlin/com/anthill/gateway/config/GatewayConfig.kt) 70행 `GatewayFanout(registry, handler::send)`에 숨어 있다).
2. **우리 코드 밖에서 일어나는 단계가 안 보인다.** Tomcat의 Acceptor·Poller, 압축 협상, nginx 터널은 코드에 없어서 어디쯤에서 일어나는지 알 수 없다. `max-connections`(기본 8192), nginx `send_timeout`(기본 60초), `worker_connections`(이미지 기본 1024)처럼 설정 파일에 **적혀 있지 않은 기본값**이 동작을 정한다.
3. **사실과 다르거나 오해하기 쉬운 주석이 있다.** 대표적으로 `StreamWebSocketHandler`의 `sendTimeLimitMs`(5초)·`bufferSizeLimit`(1MB)는 실제로는 거의 쓰이지 않는다. 전체 목록은 5.7절에 있다.

사용자가 읽은 해설 문서(구간 ①~⑤, 연결 열기 1~13단계)는 저장소에 없다(`docs/` 아래를 찾아봄). 그래서 이번에 지도 문서로 저장소에 남긴다.

## 3. 로직 다이어그램

모든 다이어그램의 `A-01` 같은 번호가 이번에 코드에 새로 다는 번호표 주석이다. 동작은 바뀌지 않으므로 화살표 자체는 지금과 같다. 기존 주석을 바로잡는 곳에는 `(주석 정정)`을 붙였다.

### 3.1 전체 지도: 구간과 흐름 묶음

```mermaid
flowchart LR
    subgraph BR["브라우저"]
        UI["CandleChart · MarketList"]
        SC["StreamClient (stream.ts)"]
        CL["client.ts fetchCandles · fetchMarkets"]
    end
    NG["nginx (frontend/nginx.conf)"]
    subgraph GW["edge-gateway"]
        WS["StreamWebSocketHandler"]
        FO["GatewayFanout"]
        GEC["EventsController (/internal/events)"]
        HB["HeartbeatTicker"]
        VP["ViewingPublisher"]
        RT["/api/** 라우트 (application.yml)"]
    end
    subgraph MD["marketdata-service"]
        LP["LiveTickSchedule · LivePublisher"]
        MEC["EventsController (/internal/events)"]
        API["REST /api"]
    end
    MAP["docs/architecture/realtime-flow.md (새로 추가, 지도)"]
    UI --- SC
    SC ---|"구간 ① 웹소켓 (흐름 A B C D)"| NG
    NG ---|"구간 ② 터널"| WS
    LP -->|"구간 ③ chart. 매초 (흐름 B)"| GEC
    GEC --> FO --> WS
    HB -->|"흐름 C ping"| WS
    VP -->|"구간 ④ realtime.viewing 10초 (흐름 E)"| MEC
    UI --> CL
    CL -->|"구간 ⑤ REST (C-10)"| NG
    NG --> RT --> API
```

흐름 묶음은 다섯 개로 나눈다. 번호표의 알파벳이 묶음이다.

| 묶음 | 이름 | 단계 수 | 지나는 구간 |
|---|---|---|---|
| A | 연결 열기 (해설 문서의 1~13단계 그대로) | 13 | ① ② |
| B | 매초 시세 전달 | 14 | ③ → ② → ① |
| C | 생존 신호, 끊김 감지, 다시 연결 | 10 | ② ① ⑤ |
| D | 구독 바꾸기, 연결 닫기 | 7 | ① ② |
| E | 보고 있는 종목 알리기 | 4 | ④ |

묶음을 이렇게 나눈 이유: 사용자가 말한 네 흐름(연결 열기, 매초 시세, 하트비트·재연결, 구독 해제·닫기)에 구간 ④를 쓰는 흐름 하나를 더했다. ④는 단계가 4개뿐이지만 다른 흐름에 끼워 넣으면 "매초"와 "10초마다"가 섞여 헷갈린다. 구간 ⑤(REST)는 혼자서는 실시간 흐름이 아니라 재연결 뒤에 불리므로 C-10 한 단계로 둔다.

### 3.2 흐름 A: 연결 열기 (A-01 ~ A-13)

```mermaid
sequenceDiagram
    participant SC as StreamClient 브라우저
    participant NG as nginx
    participant TC as Tomcat
    participant WC as WebSocketConfig
    participant H as StreamWebSocketHandler
    participant R as SubscriptionRegistry
    SC->>NG: A-01 TCP 연결 (nginx 칸 1개째)
    SC->>NG: A-02 GET /ws, Upgrade, 압축 제안
    NG->>TC: A-03 TCP 연결 (nginx 칸 2개째, 임시 포트)
    TC->>TC: A-04 Acceptor가 max-connections 칸을 잡고 accept, Poller에 등록
    NG->>TC: A-05 Upgrade와 Connection 헤더를 다시 붙여 전달
    TC->>TC: A-06 Poller가 가상 스레드에 처리를 맡김
    TC->>WC: A-07 핸드셰이크, 출처 확인, 압축 협상
    TC-->>NG: A-08 101 응답 (permessage-deflate)
    NG-->>SC: A-09 101 전달, 이때부터 터널
    TC->>H: A-10 afterConnectionEstablished, 보낼 줄과 가상 스레드
    SC->>NG: A-11 onopen에서 subscribeTickers, subscribe
    NG->>TC: A-12 터널로 그대로 복사
    TC->>H: A-13 handleTextMessage
    H->>R: A-13 subscribe 또는 subscribeTickers
```

1. **A-01, A-02** 브라우저의 `StreamClient.connect()`가 `new WebSocket(url)`을 만든다. 브라우저가 nginx와 TCP 연결을 맺고(nginx 연결 칸 1개째), `GET /ws`에 `Upgrade: websocket`과 압축 제안을 담아 보낸다.
2. **A-03** nginx가 게이트웨이(`edge-gateway:8080`)로 새 TCP 연결을 연다. nginx 칸 2개째이고 nginx 쪽 임시 포트를 하나 쓴다. 그래서 웹소켓 하나가 nginx 칸 2개를 쓴다.
3. **A-04** Tomcat Acceptor는 연결 칸(`max-connections`, 기본 8192)이 남아 있어야 accept 한다. 받은 소켓은 Poller에 등록한다. 대기 줄(`accept-count`)은 100이다. 웹소켓은 닫힐 때까지 칸을 쥔다.
4. **A-05** `Upgrade`, `Connection`은 hop-by-hop 헤더라 nginx가 그냥 넘기지 않는다. 그래서 `proxy_set_header`로 다시 붙이고, `proxy_http_version 1.1`을 준다(기본 1.0이면 업그레이드가 안 된다).
5. **A-06** 읽을 게 생기면 Poller가 가상 스레드에 처리를 맡긴다(`spring.threads.virtual.enabled: true`).
6. **A-07, A-08** Spring이 출처(Origin)를 확인하고, Tomcat이 압축을 협상해 `101`에 `permessage-deflate;client_max_window_bits=15`를 담는다. 세션마다 Deflater·Inflater가 생긴다.
7. **A-09** nginx가 101을 브라우저에 넘기고, 그때부터 이 연결은 바이트만 복사하는 터널이 된다.
8. **A-10** 게이트웨이가 세션마다 보낼 줄(`Outbox`)과 보내기 전용 가상 스레드를 만든다.
9. **A-11, A-12** 브라우저 `onopen`이 기억해 둔 구독을 보낸다. 터널은 그대로 넘긴다.
10. **A-13** `handleTextMessage`가 읽어 `SubscriptionRegistry`에 넣는다.

### 3.3 흐름 B: 매초 시세 전달 (B-01 ~ B-14)

```mermaid
sequenceDiagram
    participant LT as LiveTickSchedule
    participant LP as LivePublisher
    participant LN as HttpEventTransport Lane
    participant GEC as EventsController 게이트웨이
    participant IN as EventInbox
    participant FO as GatewayFanout
    participant H as StreamWebSocketHandler
    participant VT as 세션 가상 스레드와 Tomcat
    participant NG as nginx 터널
    participant SC as StreamClient
    participant UI as CandleChart MarketList
    LT->>LP: B-01 1초마다 tick
    LP->>LN: B-02, B-03 publish, 받는 곳 큐에 넣기
    LN->>LN: B-04 200ms마다 큐 비우기
    LN->>GEC: B-05 POST /internal/events (주석 정정)
    GEC->>IN: B-06 fanout.batch 안에서 inbox.accept (주석 정정)
    IN->>FO: B-07 onCandle, onTicker로 모으기
    FO->>H: B-08 deliver, 세션마다 send
    H->>VT: B-09 보낼 줄에 넣기, 64개 넘으면 끊기
    VT->>NG: B-10 sendMessage, 압축해 소켓에 쓰기 (주석 정정)
    NG->>SC: B-11 바이트 복사
    SC->>SC: B-12 onmessage, 받은 시각 적기
    SC->>UI: B-13 dispatch, B-14 화면 반영
```

1. **B-01** marketdata `LiveTickSchedule.tick()`이 `@Scheduled(fixedRate = 1000)`으로 1초마다 `LivePublisher.tick()`을 부른다.
2. **B-02** 바뀐 진행 중 캔들, 정정, 바뀐 티커를 `chart.candle-update.v1`, `chart.ticker-update.v1`로 발행한다. 바뀐 게 없으면 보내지 않는다.
3. **B-03** `HttpEventTransport.publish`가 이벤트를 `EventEnvelope`로 싸서, type 접두어(`chart.`)가 맞는 받는 곳의 큐에 넣는다. 받는 곳 주소는 marketdata `application.yml` 20-22행, 컨테이너 실행에서는 `backend/docker-compose.yml` 69행이 정한다.
4. **B-04** 받는 곳 전용 가상 스레드(`Lane.loop`)가 200ms마다 큐를 비워 한 묶음으로 만든다.
5. **B-05** 묶음을 JSON 배열로 POST 한다. 실패하면 200·400·800ms 쉬고 다시 보낸다(처음 1번 + 재시도 3번, 한 번에 5초 제한). 그래도 안 되면 버리고 `anthill.events.dropped`를 올린다.
6. **B-06** 게이트웨이 `EventsController.receive`가 `fanout.batch { inbox.accept(batch) }`를 부른다.
7. **B-07** `EventInbox.accept`가 중복을 거르고 `CandleUpdateHandler`·`TickerUpdateHandler`에 넘긴다. 둘은 `GatewayFanout.onCandle`·`onTicker`로 묶음에 모아 둔다.
8. **B-08** `batch`가 끝나면(`finally`) `deliver`가 세션마다 메시지를 만든다. 티커 JSON은 한 번만 만들어 모든 세션이 같이 쓰고, 캔들 JSON은 세션마다 만든다.
9. **B-09** `StreamWebSocketHandler.send`가 세션 보낼 줄에 넣고 바로 돌아온다. 밀린 게 64개를 넘으면 그 연결을 끊는다(D-07).
10. **B-10** 세션 전용 가상 스레드가 `sendMessage`를 부르고, Tomcat이 압축해 소켓에 쓴다. 쓰기가 막히면 20초 뒤 오류가 난다.
11. **B-11** nginx 터널이 바이트를 브라우저 쪽으로 복사한다. 방향마다 버퍼가 하나(`proxy_buffer_size`)라, 브라우저가 못 받으면 게이트웨이 쪽 읽기를 멈춘다.
12. **B-12 ~ B-14** `onmessage`가 받은 시각을 적고, `dispatch`가 type을 보고 리스너에 나눠 주고, 차트와 종목 목록이 값을 반영한다.

### 3.4 흐름 C: 생존 신호, 끊김 감지, 다시 연결 (C-01 ~ C-10)

```mermaid
sequenceDiagram
    participant HB as HeartbeatTicker
    participant H as StreamWebSocketHandler
    participant NG as nginx
    participant SC as StreamClient
    participant UI as CandleChart MarketList
    participant API as REST 길 nginx api 라우트 marketdata
    loop 250ms마다
        HB->>H: C-01 tick
        H->>H: C-02 heartbeat, 1초 넘게 넣은 게 없는 세션에 ping (주석 보충)
    end
    H->>NG: ping은 B-09에서 B-11까지 같은 길
    NG->>SC: C-03 onmessage가 받은 시각 적기, dispatch는 ping을 버림
    loop 0.5초마다 (C-04 onopen에서 시작)
        SC->>SC: C-05 checkStale, 3초 무소식이면 stale
    end
    Note over SC: C-06 다른 계기 closed, connect-timeout, online, visibilitychange
    SC->>SC: C-07 discard, scheduleReconnect (첫 시도 0초)
    SC->>NG: C-08 connect 다시, A-01부터 같은 길, onopen이 구독 다시 보냄
    SC->>UI: C-08 onReconnect 리스너 부르기
    UI->>API: C-09 fetchCandles, fetchMarkets
    API-->>UI: C-10 nginx api, 게이트웨이 라우트, marketdata 응답
```

1. **C-01, C-02** `HeartbeatTicker.tick()`이 250ms마다 `heartbeat()`를 부른다. 마지막으로 보낼 줄에 넣은 지 1초가 넘은 세션에만 `{"type":"ping"}`을 넣는다. 그다음은 B-09 → B-11과 같은 길이다.
2. **C-03** 브라우저는 ping도 받은 시각(`lastMessageAt`)에 적고, `dispatch`에서는 버린다.
3. **C-04, C-05** `onopen`에서 0.5초마다 `checkStale`을 돌리는 타이머를 건다. 3초 넘게 아무것도 못 받으면 소켓을 버리고 다시 연결을 예약한다(이유 `stale`).
4. **C-06** 다른 계기: 소켓 닫힘(`closed`), 5초 안에 안 열림(`connect-timeout`), 네트워크 돌아옴(`online` → `reconnectNow`), 탭이 다시 보임(`visibilitychange` → `checkNow`).
5. **C-07** `discard`가 옛 소켓을 떼어 닫고, `scheduleReconnect`가 기다린 뒤 `connect`를 부른다. 첫 시도는 0초, 그 뒤 1→2→…→30초에 ×0.5~1 무작위.
6. **C-08** 다시 열리면 A-01부터 같은 길을 간다. `onopen`이 구독을 다시 보내고(A-11), 두 번째 열림부터 `onReconnect` 리스너를 부른다.
7. **C-09, C-10** 차트는 `fetchCandles` → `mergeLatest`, 종목 목록은 `fetchMarkets`로 끊긴 동안 놓친 값을 채운다. 이 요청은 구간 ⑤(nginx `/api/` → 게이트웨이 라우트 → marketdata)로 간다.

### 3.5 흐름 D: 구독 바꾸기, 연결 닫기 (D-01 ~ D-07)

```mermaid
sequenceDiagram
    participant UI as CandleChart
    participant SC as StreamClient
    participant NG as nginx
    participant H as StreamWebSocketHandler
    participant R as SubscriptionRegistry
    UI->>SC: D-01 종목이나 단위를 바꾸면 정리 함수에서 unsubscribe
    SC->>NG: D-02 op unsubscribe 보내기
    NG->>H: 터널로 그대로
    H->>R: D-03 handleTextMessage, unsubscribe
    Note over SC: D-04 탭을 닫거나 discard가 옛 소켓을 닫음
    SC->>NG: 닫기
    NG->>H: D-05 한쪽이 닫히면 다른 쪽도 닫음, 타이머 (주석 보충)
    H->>R: D-06 afterConnectionClosed, forget, remove
    Note over H: D-07 64개 밀림 또는 쓰기 오류면 drop으로 스스로 끊음
    H-->>SC: D-07 끊기면 브라우저 onclose, C-06으로
```

1. **D-01** 차트에서 종목·단위를 바꾸면 `useEffect` 정리 함수가 리스너를 떼고 `stream.unsubscribe`를 부른다. 이어서 새 효과가 `subscribe`(A-11 길)를 보낸다.
2. **D-02, D-03** `{"op":"unsubscribe"}`가 게이트웨이에 가고 `SubscriptionRegistry.unsubscribe`가 뺀다.
3. **D-04** 브라우저 쪽 닫힘은 탭 닫기·페이지 이동(브라우저가 닫음)과, 재연결 전에 `discard`가 옛 소켓을 닫을 때다. `StreamClient.close()`는 지금 앱 코드에서 부르지 않는다(테스트만).
4. **D-05** nginx는 한쪽이 닫히면 다른 쪽도 닫는다. 타이머는 넷이다: 게이트웨이 읽기 대기 `proxy_read_timeout 1h`, 게이트웨이 쓰기 막힘 `proxy_send_timeout 1h`, 브라우저 쓰기 막힘 `send_timeout`(이 파일에 없어 기본 60초), 브라우저 읽기 대기(타이머 없음).
5. **D-06** 게이트웨이가 닫힘이나 전송 오류를 받으면 `forget`이 보내기 스레드를 멈추고 구독을 지운다.
6. **D-07** 게이트웨이가 스스로 끊는 경우(밀린 게 64개 넘음, 쓰기 오류)는 `drop`이 잊은 뒤 따로 가상 스레드에서 닫는다. 브라우저에는 `onclose`로 보이고 C-06으로 이어진다.

### 3.6 흐름 E: 보고 있는 종목 알리기 (E-01 ~ E-04)

```mermaid
sequenceDiagram
    participant VP as ViewingPublisher
    participant R as SubscriptionRegistry
    participant LN as HttpEventTransport 게이트웨이
    participant MEC as EventsController marketdata
    participant VH as ViewingHandler
    participant VT as ViewingTracker
    participant RC as Reconciler
    VP->>R: E-01 10초마다 viewed
    VP->>LN: E-02 realtime.viewing.v1 발행, B-03에서 B-05와 같은 방식
    LN->>MEC: E-02 POST /internal/events
    MEC->>VH: E-03 EventInbox.accept, ViewingHandler.handle
    VH->>VT: E-03 update
    RC->>VT: E-04 정합성 검사 순서를 정할 때 viewed
```

1. **E-01** `ViewingPublisher.publish()`가 10초마다 `SubscriptionRegistry.viewed()`(차트로 보고 있는 종목, 티커만 보는 것은 빼고)를 모은다. 빈 목록도 보낸다.
2. **E-02** 게이트웨이의 `HttpEventTransport`가 B-03~B-05와 같은 방식으로 marketdata에 POST 한다. 받는 곳은 게이트웨이 `application.yml` 17-19행, `backend/docker-compose.yml` 83행.
3. **E-03** marketdata `EventsController.receive` → `EventInbox.accept` → `ViewingHandler.handle` → `ViewingTracker.update`.
4. **E-04** `Reconciler.runDue`가 `viewing.viewed()`로 보고 있는 종목을 먼저 검사한다. 30초 넘게 소식이 없는 게이트웨이의 보고는 버린다.

## 4. ER 다이어그램

DB는 건드리지 않는다. 이 작업이 주석을 다는 흐름에서 오가는 **메시지와 메모리 속 자료**를 그린다. **스키마 변경 없음, 메시지 모양 변경 없음.**

```mermaid
erDiagram
    EventEnvelope ||--|| CandleUpdateEvent : "payload 구간3"
    EventEnvelope ||--|| TickerSnapshot : "payload 구간3"
    EventEnvelope ||--|| ViewingEvent : "payload 구간4"
    CandleUpdateEvent ||--o{ CandleItem : "GatewayFanout이 바꿈"
    TickerSnapshot ||--o{ TickerItem : "GatewayFanout이 바꿈"
    StreamMessage ||--|{ CandleItem : "type candles"
    StreamMessage ||--|{ TickerItem : "type tickers"
    SubscriptionRegistry ||--o{ Outbox : "세션 id로 이어짐"
    ViewingTracker ||--o{ ViewingEvent : "gatewayId별 최신 보고"
    EventEnvelope {
        UUID eventId "EventInbox 중복 거르기"
        String type "chart. 또는 realtime. 접두어"
        Int version
        String key
        Instant occurredAt
        String producer
        JsonNode payload
    }
    CandleUpdateEvent {
        InstrumentId instrument
        CandleUnit unit
        Instant start
        Candle candle "REMOVED면 null"
        CandleState state "LIVE CLOSED CORRECTED REMOVED"
    }
    TickerSnapshot {
        InstrumentId instrument
        BigDecimal tradePrice
        BigDecimal signedChangeRate
        BigDecimal accTradePrice24h
        Candle day
    }
    ViewingEvent {
        String gatewayId
        Set instruments "InstrumentId 집합"
        Instant at
    }
    StreamMessage {
        String type "candles 또는 tickers"
        List items
    }
    CandleItem {
        InstrumentId market
        CandleUnit unit
        CandleState state
        Instant time
        Candle candle
    }
    TickerItem {
        InstrumentId market
        BigDecimal price
        BigDecimal changeRate
        BigDecimal amount24h
    }
    SubscriptionRegistry {
        HashMap byKey "종목 단위 쌍에서 세션들로"
        HashMap bySession "세션에서 구독들로"
        HashSet tickers "티커 구독 세션"
    }
    Outbox {
        WebSocketSession session "ConcurrentWebSocketSessionDecorator"
        ExecutorService executor "세션 전용 가상 스레드"
        Instant lastSentAt "줄에 넣은 시각"
        AtomicInteger pending "밀린 메시지 수"
    }
    ViewingTracker {
        ConcurrentHashMap reports "gatewayId별 ViewingEvent"
    }
```

- 클래스 이름은 코드 그대로다: `EventEnvelope`(event-bus), `CandleUpdateEvent`·`TickerSnapshot`·`ViewingEvent`(market-contract), `StreamMessage`·`CandleItem`·`TickerItem`(`GatewayFanout.kt`), `Outbox`(`StreamWebSocketHandler` 안 private 클래스).
- 클래스가 없는 메시지: 브라우저 → 게이트웨이 `{"op":"subscribe"|"unsubscribe","market","unit"}`, `{"op":"subscribeTickers"}`(`handleTextMessage`가 JSON 트리로 읽음), 게이트웨이 → 브라우저 `{"type":"ping"}`(`StreamWebSocketHandler.PING`), `{"type":"error","message"}`.
- 바뀌는 점 없음. 마이그레이션 없음.

## 5. 세부 설계

### 5.1 바꾸는 파일

모든 변경은 주석(Kotlin/TS의 `//`·KDoc, nginx·YAML의 `#`)과 문서다. 코드 줄은 한 줄도 바꾸지 않는다.

| 파일 | 새로 만듦 / 고침 | 하는 일 |
|---|---|---|
| `docs/architecture/realtime-flow.md` | 새로 만듦 | 지도 문서. 구간 ①~⑤, 흐름 A~E의 단계 표 전체, 코드 밖 단계(nginx·Tomcat) 설명, 따라 읽는 `git grep` 명령, 번호표 규칙(5.8절) |
| `README.md` | 고침 | 맨 위 "구조 보고서" 줄 아래에 지도 문서 링크 한 줄. 없으면 지도 문서를 찾을 길이 없어서 |
| `frontend/nginx.conf` | 고침 | A-03, A-05, A-09, A-12, B-11, D-05, C-10. 파일에 없는 기본값(`worker_connections`, `send_timeout`) 밝히기 |
| `frontend/vite.config.ts` | 고침 | 번호표 없이 한 줄: "개발 서버에서는 nginx 단계(A-03 등)를 이 프록시가 한다. 지도: …" |
| `frontend/src/api/stream.ts` | 고침 | A-01, A-02, A-11, B-12, B-13, C-03 ~ C-08, D-02, D-04 |
| `frontend/src/api/client.ts` | 고침 | C-10 (`getJson`) |
| `frontend/src/chart/CandleChart.tsx` | 고침 | A-11(부르는 곳), B-14, C-09, D-01 |
| `frontend/src/markets/MarketList.tsx` | 고침 | A-11(부르는 곳), B-14, C-09 |
| `backend/services/edge-gateway/src/main/resources/application.yml` | 고침 | A-04, A-06, C-10, E-02(받는 곳) |
| `backend/services/edge-gateway/.../config/WebSocketConfig.kt` | 고침 | A-07, A-08 |
| `backend/services/edge-gateway/.../config/GatewayConfig.kt` | 고침 | E-02 (`eventPublisher`) |
| `backend/services/edge-gateway/.../realtime/StreamWebSocketHandler.kt` | 고침 | A-10, A-13, B-09, B-10, C-02, D-03, D-06, D-07 + 기존 주석 정정(5.7의 1~3번) |
| `backend/services/edge-gateway/.../realtime/SubscriptionRegistry.kt` | 고침 | A-13, D-03, D-06, E-01 (받는 쪽 함수에 번호표) |
| `backend/services/edge-gateway/.../realtime/EventsController.kt` | 고침 | B-06, B-07(핸들러 두 개) + 정정(5.7의 4번) |
| `backend/services/edge-gateway/.../realtime/GatewayFanout.kt` | 고침 | B-07(`onCandle`·`onTicker`), B-08 + 보충(5.7의 6번) |
| `backend/services/edge-gateway/.../realtime/HeartbeatTicker.kt` | 고침 | C-01 |
| `backend/services/edge-gateway/.../realtime/ViewingPublisher.kt` | 고침 | E-01 |
| `backend/libs/event-bus/src/main/kotlin/com/anthill/eventbus/HttpEventTransport.kt` | 고침 | B-03, B-04, B-05 (E-02도 같은 코드라고 적음) + 정정(5.7의 5번) |
| `backend/libs/event-bus/src/main/kotlin/com/anthill/eventbus/EventInbox.kt` | 고침 | B-07, E-03 |
| `backend/services/marketdata-service/.../config/MarketdataConfig.kt` | 고침 | B-01 (`LiveTickSchedule.tick`) |
| `backend/services/marketdata-service/.../live/LivePublisher.kt` | 고침 | B-02 |
| `backend/services/marketdata-service/src/main/resources/application.yml` | 고침 | B-03(받는 곳 `events.subscribers`) |
| `backend/services/marketdata-service/.../ingest/EventsController.kt` | 고침 | E-03 |
| `backend/services/marketdata-service/.../ingest/Handlers.kt` | 고침 | E-03 (`ViewingHandler`만) |
| `backend/services/marketdata-service/.../live/ViewingTracker.kt` | 고침 | E-03(`update`), E-04(`viewed`) |
| `backend/services/marketdata-service/.../sync/Reconciler.kt` | 고침 | E-04 (`runDue`의 `viewing.viewed()` 줄 위) |
| `backend/docker-compose.yml` | 고침 | B-03(marketdata의 받는 곳), E-02(게이트웨이의 받는 곳). 주석은 `SPRING_APPLICATION_JSON:` 키 **위**에만 단다(5.3) |

`...`는 `src/main/kotlin/com/anthill/gateway` 또는 `src/main/kotlin/com/anthill/marketdata`를 줄인 것이다. 테스트 파일은 고치지 않는다.

### 5.2 구현 순서

**사용자 요청으로 흐름 하나씩 진행한다(2026-12-01).** 사용자가 "하나씩 구현하면서 이해해 가는 게 맞을 것 같다, 한 번에 모든 것을 이해하지는 못하겠다"고 했다. 그래서 아래 순서로, 흐름마다 멈춘다.

| 차례 | 하는 일 | 함께 하는 기존 주석 정정(5.7) | 끝나면 |
|---|---|---|---|
| 0 | 지도 문서 뼈대: 읽는 법, 구간 ①~⑤, 번호표 규칙. 흐름 표는 비워 둔다 | — | 바로 1로 |
| 1 | 흐름 A(연결 열기) 번호표 13개 + 지도 문서 A 표 | 7(nginx 머리) | 컴파일·타입 검사 → 사용자와 A를 번호 순서대로 따라 읽기 → **멈춤** |
| 2 | 흐름 B(매초 시세) 14개 + B 표 | 1, 4, 5, 6 | 같음 |
| 3 | 흐름 C(하트비트·재연결) 10개 + C 표 | 3 | 같음 |
| 4 | 흐름 D(구독 바꾸기·닫기) 7개 + D 표 | 2 | 같음 |
| 5 | 흐름 E(보고 있는 종목) 4개 + E 표, 지도 4~7절, README 링크 | — | 6절 전체 검사 → 테스트 단계로 |

흐름마다 커밋을 하나씩 나눈다(사용자가 요청하면). 아래 1~7은 흐름마다 그 흐름에 해당하는 부분만 한다.

1. **지도 문서 뼈대를 만든다.** `docs/architecture/realtime-flow.md`에 5.8절 목차대로 쓰고, 5.6절 단계 표 48줄(A 13, B 14, C 10, D 7, E 4)을 옮긴다. 표의 번호표는 코드와 같은 꼴 `[실시간 A-01]`로 적는다(6절의 빠짐 검사가 이 꼴을 찾는다).
   - 확인: 표에 48줄이 있고 번호가 빠짐없이 이어진다.
2. **marketdata와 event-bus에 번호표를 단다.** B-01 ~ B-05, E-03, E-04. `HttpEventTransport` 주석 정정(5.7의 5번).
   - 확인: `cd backend && ./gradlew :libs:event-bus:compileKotlin :services:marketdata-service:compileKotlin`
3. **게이트웨이에 번호표를 달고 기존 주석을 바로잡는다.** A-04, A-06, A-07, A-08, A-10, A-13, B-06 ~ B-10, C-01, C-02, C-10(라우트), D-03, D-06, D-07, E-01, E-02. 5.7의 1~4, 6번.
   - 확인: `cd backend && ./gradlew :services:edge-gateway:compileKotlin`
4. **설정 파일에 번호표를 단다.** `frontend/nginx.conf`, `backend/docker-compose.yml`, 두 `application.yml`, `vite.config.ts`.
   - 확인: `docker compose config -q`(저장소 최상위, YAML이 깨지지 않았는지). nginx는 7절 E2E에서 `nginx -t`로 확인.
5. **프론트엔드에 번호표를 단다.** `stream.ts`, `client.ts`, `CandleChart.tsx`, `MarketList.tsx`.
   - 확인: `cd frontend && npx tsc -b && npm run lint`
6. **README에 지도 링크를 단다.**
7. **흐름마다 한 번씩 따라 읽는다.** `git grep -nF "[실시간 A-" -- backend frontend | LC_ALL=C sort -t'[' -k2`로 A부터 E까지 차례로 띄우고, 각 번호표의 "앞·다음" 줄이 가리키는 곳에 실제로 그 번호표가 있는지 본다.
   - 확인: 6절의 "주석만 바뀌었나", "번호표 빠짐" 검사가 통과한다.

### 5.3 예외와 경계 상황

주석 작업이라 "실행 중 예외"는 없다. 대신 주석을 잘못 넣으면 빌드나 설정이 깨지는 곳, 그리고 앞으로 코드가 바뀔 때 생길 일을 정리한다.

- **Kotlin 블록 주석은 겹칠 수 있다.** Kotlin은 `/* … /* … */ … */`처럼 주석 안의 `/*`를 새 주석의 시작으로 본다. 그래서 KDoc(`/** … */`) 안에 `/api/**`나 `/internal/*`를 쓰면 주석이 닫히지 않아 컴파일이 깨진다. 이런 경로는 `//` 줄 주석에만 쓰거나 "/api 아래 전체"처럼 풀어 쓴다. TS 블록 주석에서는 `*/`를 쓰면 주석이 끝나니 같은 이유로 피한다. 번호표는 모두 `//` 줄 주석이라 이 문제가 없다.
- **docker-compose의 `>-` 안에는 주석을 넣지 않는다.** `SPRING_APPLICATION_JSON: >-` 아래 들여쓴 줄은 모두 값(JSON 글자)이다. 거기에 `#`을 넣으면 JSON이 깨져 서비스가 설정을 못 읽는다. 주석은 `SPRING_APPLICATION_JSON:` 키 바로 위 줄에 단다.
- **코드 줄 끝에 주석을 붙이지 않는다.** `proxy_read_timeout 1h;  # …`처럼 붙이면 "코드 줄이 바뀌었는지" 검사(6절)에 걸리고 줄이 길어진다. 주석은 늘 자기 줄에 둔다.
- **KDoc과 선언 사이에 끼우지 않는다.** 번호표 `//` 블록은 KDoc이 있으면 KDoc **위**에 둔다. KDoc과 `fun` 사이에 두면 IDE가 문서를 못 찾을 수 있다.
- **JSX 안에 넣지 않는다.** `CandleChart.tsx`, `MarketList.tsx`의 번호표는 `useEffect` 본문(일반 JS)에만 단다.
- **한 함수가 여러 흐름에 걸칠 때.** 번호표는 한 줄에 하나만 쓴다(`[실시간 B-09]`). 여러 흐름이 지나면 번호표 줄을 여러 개 쌓는다. `[실시간 A-09 · B-11]`처럼 한 줄에 몰면 `git grep -F "[실시간 B-"`에 안 걸린다.
- **우리 코드에 없는 단계(Tomcat, nginx 내부).** 그 동작을 정하는 설정이 있는 파일에 번호표를 단다(A-04 → 게이트웨이 `application.yml`의 `server.port` 위). 설정 값이 파일에 없고 기본값으로 정해지면 "기본값 N, 이 파일에 없음"이라고 적는다.
- **나중에 코드가 바뀔 때.** 주석에 행 번호는 쓰지 않는다(금방 틀어진다). 파일·함수 이름만 쓴다. 지도 문서의 "번호표 규칙" 절에 두 가지를 적는다. (1) 함수 이름을 바꾸거나 단계를 옮기면 번호표, 앞·다음 줄, 지도 표를 같이 고친다. (2) 두 단계 사이에 새 단계를 끼울 때는 뒤 번호를 모두 밀지 않고 `B-09a`처럼 글자를 붙인다(다른 번호표를 모두 고치지 않아도 되도록).
- **같은 이름 파일.** `EventsController.kt`, `application.yml`은 게이트웨이와 marketdata 둘 다에 있다. 그래서 앞·다음 줄은 늘 `서비스/파일#함수` 꼴로 쓴다(5.4).

### 5.4 번호표 규칙 (표기법)

**모양.** 두 줄이 기본이고, 꼭 필요한 사실이 있을 때만 셋째 줄을 쓴다.

```kotlin
// [실시간 B-09] 세션 보낼 줄에 넣고 바로 돌아온다. 밀린 게 64개를 넘으면 끊는다(D-07).
//   앞 B-08 gateway/GatewayFanout.kt#deliver, C-02 gateway/StreamWebSocketHandler.kt#heartbeat · 다음 B-10 이 함수 안 executor 블록
```

- 첫 줄: `[실시간 <묶음>-<두 자리 번호>]` + 그 단계에서 일어나는 일 한 문장. 네트워크를 건너는 단계면 문장 앞에 구간을 적는다(예: `(구간 ③)`).
- 둘째 줄: 두 칸 들여 `앞 <번호> <위치> · 다음 <번호> <위치>`. 갈림길이면 쉼표로 둘 다 적는다. 흐름의 처음·끝이면 `앞 없음`, `다음 없음(끝)`.
- 셋째 줄(선택): 그 자리에서만 알 수 있는 사실 하나(예: "lastSentAt은 실제로 쓴 시각이 아니라 줄에 넣은 시각이다").
- 번호는 두 자리(`A-01`)로 쓴다. `sort`로 줄 세울 때 `A-10`이 `A-2` 앞에 오지 않게 하려는 것이다.
- **위치 꼴**: `서비스/파일#함수`. 서비스는 `브라우저`, `nginx`, `gateway`, `marketdata`, `event-bus` 중 하나. 함수가 없는 곳은 `nginx/nginx.conf location = /ws`, `gateway/application.yml server.port`처럼 설정 이름을 쓴다. 저장소 최상위의 파일은 경로 그대로(`backend/docker-compose.yml`).
- **주석 기호**: Kotlin·TS는 `//`, nginx·YAML은 `#`. 번호표 글자는 어디서나 같다.
- **놓는 자리**: 함수 단계면 함수 선언 바로 위(KDoc이 있으면 KDoc 위). 함수 안의 한 줄이 단계면(예: B-10의 `executor.execute`, C-03의 `lastMessageAt = this.now()`) 그 줄 바로 위.
- **파일 머리 한 줄**: 번호표가 3개 이상인 파일만, 파일 맨 위 KDoc이나 첫 주석 끝에 `실시간 흐름 지도: docs/architecture/realtime-flow.md (이 파일: A-10, A-13, B-09, …)`를 한 줄 넣는다. 이 줄은 `[실시간 `으로 시작하지 않아 검색 결과를 어지럽히지 않는다.

**따라 읽는 법**(지도 문서에도 적는다):

```bash
# 흐름 B를 1번부터 순서대로
git grep -nF "[실시간 B-" -- backend frontend | LC_ALL=C sort -t'[' -k2
# 앞·다음 줄까지 함께 보기(파일 순서로 나온다)
git grep -nF -A1 "[실시간 B-" -- backend frontend
```

`git grep`은 `node_modules`, `build` 같은 추적하지 않는 폴더를 보지 않아서 빠르다. `-- backend frontend`로 지도 문서 자체는 뺀다.

**nginx·YAML 예시**:

```nginx
    # [실시간 A-05] (구간 ②) Upgrade·Connection은 hop-by-hop 헤더라 그냥 넘어가지 않는다. 여기서 다시 붙인다.
    #   앞 A-04 gateway/application.yml server.port · 다음 A-06 gateway/application.yml spring.threads.virtual.enabled
    #   proxy_http_version 1.1이 없으면 기본 1.0이라 업그레이드가 안 된다.
    proxy_http_version 1.1;
```

### 5.5 주석 양 기준

코드보다 주석이 더 눈에 띄지 않게 다음을 지킨다.

1. **번호표 한 블록은 2줄, 많아야 3줄.** 그보다 긴 설명(실측 수치, nginx 소스 동작, 이유)은 지도 문서로 보낸다. 코드에는 "자세한 것은 지도 B-11" 같은 말도 쓰지 않는다(지도는 머리 한 줄로 이미 안내됨).
2. **파일 하나에 새로 더하는 주석 줄은 그 파일 줄 수의 20%와 6줄 중 큰 값을 넘지 않는다.** 예: `StreamWebSocketHandler.kt`(130줄) → 26줄, `stream.ts`(273줄) → 54줄, `WebSocketConfig.kt`(15줄) → 6줄. 넘으면 셋째 줄(사실)부터 지도로 옮긴다.
3. **코드가 이미 말하는 것은 다시 쓰지 않는다.** "pending을 1 올린다" 대신 "왜 여기서 끊는지, 다음은 어디인지"를 쓴다.
4. **기존 KDoc과 겹치면 기존 것을 고친다.** 같은 말을 번호표에 또 쓰지 않는다.
5. **번호표는 단계마다 되도록 한 곳.** 같은 일을 하는 계기가 여러 곳일 때만(C-06의 다섯 계기, A-11을 부르는 화면 두 곳) 같은 번호표를 여러 곳에 단다.

### 5.6 단계 목록 (지도 문서에 그대로 옮길 표)

"앞·다음"은 따로 적지 않으면 바로 윗줄·아랫줄이다. 행 번호는 지금(origin/main `eed96bd`) 기준이고 구현할 때 찾기 위한 것이다. 주석에는 행 번호를 쓰지 않는다.

**흐름 A: 연결 열기 (구간 ① ②)**

| 번호표 | 일어나는 일 | 주석을 다는 곳 | 셋째 줄 사실 (있으면) |
|---|---|---|---|
| A-01 | 브라우저가 nginx와 TCP 연결을 맺는다(nginx 칸 1개째) | `frontend/src/api/stream.ts` `connect` 151행 `createSocket` 위 | 칸 수(`worker_connections` 1024)는 이미지 기본 `/etc/nginx/nginx.conf`에 있다 |
| A-02 | `GET /ws`에 `Upgrade`와 압축 제안을 담아 보낸다 | 같은 자리(A-01 아래 줄) | 압축 제안은 브라우저가 알아서 붙인다 |
| A-03 | nginx가 게이트웨이로 새 TCP 연결을 연다(칸 2개째, 임시 포트) | `frontend/nginx.conf` `location = /ws`의 `proxy_pass` 21행 위 | 웹소켓 하나가 nginx 칸 2개를 쓴다 |
| A-04 | Tomcat Acceptor가 `max-connections` 칸을 잡고 accept, Poller에 등록 | 게이트웨이 `application.yml` 1행 `server.port` 위 | 8192·`accept-count` 100은 Spring Boot 기본값이라 이 파일에 없다. 웹소켓은 닫힐 때까지 칸을 쥔다 |
| A-05 | nginx가 `Upgrade`·`Connection`을 다시 붙여 전달 | `nginx.conf` 22-24행 위 | 5.4 예시 참고 |
| A-06 | Poller가 가상 스레드에 처리를 맡긴다 | 게이트웨이 `application.yml` 4행 `threads.virtual.enabled` 위 | |
| A-07 | Spring 핸드셰이크, 출처 확인, 압축 협상 | `WebSocketConfig.kt` `registerWebSocketHandlers` 12행 위 | 출처 목록은 `anthill.ws.allowed-origins`(기본 `*`) |
| A-08 | `101`에 `permessage-deflate;client_max_window_bits=15`를 담아 돌려준다 | 같은 자리(A-07 아래) | 세션마다 Deflater·Inflater(힙 밖 약 88KB 유휴, 시세가 흐를 때 267KB) |
| A-09 | nginx가 101을 넘기고 터널이 된다 | `nginx.conf` 26행 `proxy_read_timeout` 위 | 터널은 프레임을 읽지 않고 바이트만 복사 |
| A-10 | 세션마다 보낼 줄(`Outbox`)과 보내기 전용 가상 스레드를 만든다 | `StreamWebSocketHandler.kt` `afterConnectionEstablished` 50행 위 | |
| A-11 | 브라우저 `onopen`이 기억한 구독을 보낸다 | `stream.ts` `onopen` 159행 위(주 위치), `subscribe` 83행·`subscribeTickers` 95행 위, `MarketList.tsx` 43행·`CandleChart.tsx` 157행 위(부르는 곳) | 열리기 전에 부른 `subscribe`는 `send`가 버리고, `onopen`이 `subs`·`tickers`를 보고 다시 보낸다 |
| A-12 | nginx가 터널로 그대로 넘긴다 | `nginx.conf` A-09 아래 줄 | |
| A-13 | `handleTextMessage`가 읽어 구독 목록에 넣는다 | `StreamWebSocketHandler.kt` `handleTextMessage` 58행 위, `SubscriptionRegistry.kt` `subscribe` 16행 KDoc 위·`subscribeTickers` 32행 위 | 잘못된 요청이면 `error`를 B-09 길로 보낸다. 캔들 구독은 세션당 50개까지 |

**흐름 B: 매초 시세 전달 (구간 ③ → ② → ①)**

| 번호표 | 일어나는 일 | 주석을 다는 곳 | 셋째 줄 사실 (있으면) |
|---|---|---|---|
| B-01 | 1초마다 tick | `MarketdataConfig.kt` `LiveTickSchedule.tick` 192행 위 | `anthill.jobs.enabled=true`일 때만 이 빈이 생긴다 |
| B-02 | 바뀐 캔들·정정·티커를 `chart.*`로 발행 | `LivePublisher.kt` `tick` 30행 위 | |
| B-03 | 봉투로 싸서 접두어가 맞는 받는 곳 큐에 넣기 | `HttpEventTransport.kt` `publish` 37행 위, marketdata `application.yml` 20행 위, `backend/docker-compose.yml` 67행(`SPRING_APPLICATION_JSON:`) 위 | 큐에 크기 제한이 없다 |
| B-04 | 200ms마다 큐를 비워 한 묶음으로 | `HttpEventTransport.kt` `Lane.loop` 53행 위 | 한 tick이 두 묶음으로 나뉘거나, 재시도 중이면 여러 tick이 한 묶음에 합쳐질 수 있다 |
| B-05 | (구간 ③) JSON 배열로 POST, 실패 시 다시, 끝내 실패면 버리고 `anthill.events.dropped` | `HttpEventTransport.kt` `Lane.deliver` 66행 위 | |
| B-06 | (구간 ③) 게이트웨이가 받아 묶음 처리 시작 | 게이트웨이 `EventsController.kt` `receive` 32행 위 | |
| B-07 | 중복 거르기, 핸들러가 `GatewayFanout`에 모으기 | `EventInbox.kt` `accept` 22행 위, 게이트웨이 `EventsController.kt` `CandleUpdateHandler` 16행·`TickerUpdateHandler` 22행 위, `GatewayFanout.kt` `onCandle` 47행 위 | `EventInbox`는 marketdata도 같이 쓴다(E-03, 어댑터 이벤트) |
| B-08 | 묶음이 끝나면 세션마다 메시지 만들기 | `GatewayFanout.kt` `deliver` 57행 위 | 다음 `send`는 `GatewayConfig.gatewayFanout`의 `handler::send`로 이어져 있다 |
| B-09 | 보낼 줄에 넣고 바로 돌아오기, 64개 넘으면 끊기 | `StreamWebSocketHandler.kt` `send` 83행 KDoc 위 | `lastSentAt`은 줄에 넣은 시각 |
| B-10 | (구간 ②) 세션 가상 스레드가 `sendMessage`, Tomcat이 압축해 쓰기 | 같은 파일 93행 `out.executor.execute` 위 | 막히면 20초(`org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT` 기본) 뒤 오류 → D-07 |
| B-11 | (구간 ② → ①) 터널이 바이트 복사 | `nginx.conf` A-12 아래 줄 | 방향마다 버퍼 하나(`proxy_buffer_size`), 차면 게이트웨이 쪽 읽기를 멈춰 게이트웨이까지 밀린다 |
| B-12 | 받은 시각 적기 | `stream.ts` `onmessage` 170행 위 | 첫 메시지에서 실패 횟수를 0으로 |
| B-13 | type을 보고 리스너에 나눠 주기 | `stream.ts` `dispatch` 242행 위 | |
| B-14 | 화면 반영 | `CandleChart.tsx` `onCandles` 150행 위, `MarketList.tsx` `onTickers` 44행 위 | 차트는 첫 REST 전에 온 캔들을 `pending`에 모았다가 반영 |

**흐름 C: 생존 신호, 끊김 감지, 다시 연결**

| 번호표 | 일어나는 일 | 주석을 다는 곳 | 셋째 줄 사실 (있으면) |
|---|---|---|---|
| C-01 | 250ms마다 heartbeat | `HeartbeatTicker.kt` `tick` 11행 위 | |
| C-02 | 1초 넘게 넣은 게 없는 세션에 ping, 다음은 B-09 | `StreamWebSocketHandler.kt` `heartbeat` 108행 KDoc 위 | 막힌 세션은 데이터가 계속 줄에 들어가 ping을 받지 않는다 |
| C-03 | ping도 받은 시각에 적기, `dispatch`는 버림 | `stream.ts` 172행 `this.lastMessageAt = this.now()` 위, 249행 위 | |
| C-04 | 0.5초마다 `checkStale` 타이머 걸기 | `stream.ts` 164행 위 | |
| C-05 | 3초 무소식이면 버리고 다시 연결 예약(`stale`) | `stream.ts` `checkStale` 187행 KDoc 위 | |
| C-06 | 다른 계기: `closed`, `connect-timeout`, `online`, `visibilitychange` | `stream.ts` `onclose` 180행, `connectTimer` 154행, `reconnectNow` 122행, `checkNow` 131행, `sharedStream` 267행 위 | |
| C-07 | 옛 소켓 버리기, 기다린 뒤 `connect` | `stream.ts` `discard` 196행·`scheduleReconnect` 215행 위 | 첫 시도 0초, 그 뒤 1→30초에 ×0.5~1 |
| C-08 | 다시 열리면 A-01부터, `onopen`이 구독 재전송과 `onReconnect` 호출 | `stream.ts` 168행 `if (again)` 위 | 첫 열림에는 `onReconnect`를 부르지 않는다 |
| C-09 | 화면이 REST로 놓친 값 채우기 | `CandleChart.tsx` 201행, `MarketList.tsx` 55행 위 | |
| C-10 | (구간 ⑤) REST 길: `fetch` → nginx `/api/` → 게이트웨이 라우트 → marketdata | `client.ts` `getJson` 3행 위, `nginx.conf` `location /api/` 14행 위, 게이트웨이 `application.yml` 5행 위 | `/api`는 `proxy_http_version` 기본 1.0이고 upstream keepalive가 없어 요청마다 nginx→게이트웨이 새 TCP 연결 |

**흐름 D: 구독 바꾸기, 연결 닫기**

| 번호표 | 일어나는 일 | 주석을 다는 곳 | 셋째 줄 사실 (있으면) |
|---|---|---|---|
| D-01 | 종목·단위를 바꾸면 정리 함수가 리스너 떼고 `unsubscribe` | `CandleChart.tsx` 216행 `return () => {` 위 | 이어서 새 효과가 `subscribe`(A-11) |
| D-02 | `{"op":"unsubscribe"}` 보내기 | `stream.ts` `unsubscribe` 90행 위 | |
| D-03 | 게이트웨이가 구독 목록에서 빼기 | `StreamWebSocketHandler.kt` 66행 위, `SubscriptionRegistry.kt` `unsubscribe` 26행 위 | |
| D-04 | 브라우저 쪽 닫힘: 탭 닫기·페이지 이동, 재연결 전 `discard` | `stream.ts` `close` 144행 위, `discard` 196행 위(C-07 아래 줄) | `close()`는 지금 앱 코드에서 부르지 않는다 |
| D-05 | nginx는 한쪽이 닫히면 다른 쪽도 닫음, 네 타이머 | `nginx.conf` B-11 아래 줄 | `send_timeout`은 이 파일에 없어 기본 60초, 브라우저 읽기 대기는 타이머 없음 |
| D-06 | 닫힘·전송 오류를 받으면 세션 잊기 | `StreamWebSocketHandler.kt` `handleTransportError` 76행·`afterConnectionClosed` 81행 위, `SubscriptionRegistry.kt` `remove` 34행 위 | |
| D-07 | 게이트웨이가 스스로 끊기(64개 밀림, 쓰기 오류) | `StreamWebSocketHandler.kt` `drop` 116행 위 | 브라우저에는 `onclose` → C-06 |

**흐름 E: 보고 있는 종목 알리기 (구간 ④)**

| 번호표 | 일어나는 일 | 주석을 다는 곳 | 셋째 줄 사실 (있으면) |
|---|---|---|---|
| E-01 | 10초마다 차트로 보는 종목 모으기 | `ViewingPublisher.kt` `publish` 17행 위, `SubscriptionRegistry.kt` `viewed` 43행 KDoc 위 | 빈 목록도 보낸다 |
| E-02 | (구간 ④) B-03~B-05와 같은 방식으로 POST | `GatewayConfig.kt` `eventPublisher` 48행 위, 게이트웨이 `application.yml` 17행 위, `backend/docker-compose.yml` 82행 위 | |
| E-03 | marketdata가 받아 `ViewingTracker`에 적기 | marketdata `ingest/EventsController.kt` `receive` 16행 위, `EventInbox.kt` `accept`(B-07 아래 줄), `Handlers.kt` `ViewingHandler` 77행 위, `ViewingTracker.kt` `update` 13행 위 | |
| E-04 | 정합성 검사 순서를 정할 때 쓰기 | `ViewingTracker.kt` `viewed` 15행 위, `Reconciler.kt` 58행 위 | 30초 넘게 소식 없는 게이트웨이 보고는 버린다 |

### 5.7 바로잡거나 보충할 기존 주석

동작은 고치지 않고, 주석의 내용만 사실에 맞춘다. 문제를 고치자는 말(TODO)은 쓰지 않는다(9절 결정 3).

| # | 파일·위치 | 지금 주석 | 바꿀 내용 |
|---|---|---|---|
| 1 | `StreamWebSocketHandler.kt` 클래스 KDoc 25-27행, 생성자 `sendTimeLimitMs`·`bufferSizeLimit` | 세션 보내기를 `ConcurrentWebSocketSessionDecorator`에 맡긴다는 듯 읽히고, 5초/1MB 한도에 대한 설명이 없다 | (정정) "데코레이터는 다른 스레드가 보내는 중일 때만 5초/1MB를 검사한다. 이 핸들러는 세션마다 보내는 스레드가 하나라 사실상 쓰이지 않는다. 실제로 막는 것은 `maxPending`(64)과 Tomcat 블로킹 쓰기 제한(20초)이다." KDoc 안이므로 `/*` 꼴은 쓰지 않는다 |
| 2 | 같은 KDoc 25-26행 "쓰기가 막힌 클라이언트(잠든 노트북, 가득 찬 TCP 버퍼)" | 게이트웨이가 브라우저와 바로 이어진 것처럼 읽힌다 | (보충) "컨테이너 실행에서 게이트웨이의 상대는 nginx다. 브라우저가 못 받으면 nginx 버퍼(방향마다 하나)가 차고, nginx가 게이트웨이 쪽 읽기를 멈춰야 여기까지 밀린다. nginx는 브라우저 쓰기가 60초(`send_timeout` 기본) 막히면 양쪽을 닫는다." |
| 3 | 같은 KDoc 31행 "죽은 연결은 쌓인 ping이 [maxPending]이나 쓰기 오류에 걸려 정리된다" | 맞지만 어떤 쓰기 오류인지 빠졌다. `heartbeat` KDoc의 "보낸 게 없는"은 실제로 소켓에 쓴 시각처럼 읽힌다 | (보충) 쓰기 오류에 "Tomcat 블로킹 쓰기 20초 제한"을 넣는다. `heartbeat` KDoc의 "보낸 게 없는"을 "보낼 줄에 넣은 게 없는"으로 바꾼다(`lastSentAt`은 `send`에서 줄에 넣을 때 적는다, 91행) |
| 4 | 게이트웨이 `EventsController.kt` 28행 "marketdata가 1초마다 보내는 `chart.*` 묶음을 받는다. 한 묶음은 세션마다 메시지 하나로 나간다." | 묶음은 1초가 아니라 200ms마다 모아 보낸다. 세션마다 메시지는 많아야 둘(candles 하나, tickers 하나)이다 | (정정) "marketdata가 1초마다 만든 `chart.*` 이벤트를 200ms마다 모아 보낸 묶음을 받는다. 한 묶음은 세션마다 candles 메시지 하나와 tickers 메시지 하나(있을 때)로 나간다." |
| 5 | `HttpEventTransport.kt` 18-21행 "[maxRetries]번 재시도" | 횟수·간격·시간 제한이 빠졌고 큐에 끝이 없다는 사실이 없다 | (보충) "처음 1번 + 재시도 [maxRetries]번(200·400·800ms 쉼), 한 번에 5초 제한. 큐에는 크기 제한이 없다." |
| 6 | `GatewayFanout.kt` 21-24행 | 맞다. 다만 JSON을 몇 번 만드는지 없다 | (보충) "tickers JSON은 묶음마다 한 번 만들어 모든 세션이 같이 쓰고, candles JSON은 세션마다 구독이 달라 따로 만든다." |
| 7 | `frontend/nginx.conf` 1-2행 머리 주석 | 연결 칸·타이머 기본값이 이 파일에 없다는 말이 없다 | (보충) "`worker_processes`·`worker_connections`(이미지 기본 auto·1024)는 이미지의 `/etc/nginx/nginx.conf`에 있다. 웹소켓 하나가 칸 2개를 쓴다." |

이 밖의 기존 주석(`stream.ts`의 `StreamClient` KDoc, `HeartbeatTicker`, `SubscriptionRegistry`, `ViewingPublisher`, `LivePublisher`, `WsProperties`, `application.yml`의 `heartbeat-idle`)은 코드와 맞는 것을 확인했다. 그대로 둔다.

### 5.8 지도 문서(`docs/architecture/realtime-flow.md`) 목차

1. **이 문서를 읽는 법**: 번호표가 무엇인지, 5.4의 `git grep` 명령 두 개.
2. **구간 ①~⑤**: 3.1의 flowchart와 구간 표.
3. **흐름 A~E 단계 표**: 5.6의 표에서 "주석을 다는 곳" 열을 행 번호 없이 `서비스/파일#함수` 꼴로 바꿔 옮긴다. 번호표 열은 `[실시간 A-01]` 꼴.
4. **코드 밖에서 일어나는 일**: nginx 터널(바이트 복사, 방향마다 버퍼 하나, 네 타이머, 연결 칸 2개), Tomcat(Acceptor·Poller·`max-connections` 8192·`accept-count` 100, 가상 스레드, 압축과 메모리 수치, 블로킹 쓰기 20초), Spring 데코레이터 한도. 근거(nginx 1.28 `ngx_http_upstream_process_upgraded`, Tomcat 11.0.27 `countUpOrAwaitConnection`, Spring 7.0.10)와 실측 수치는 여기에만 자세히 적는다.
5. **개발 서버에서 다른 점**: 5173에서는 nginx 자리에 Vite 프록시(`frontend/vite.config.ts`)가 선다.
6. **번호표 규칙**: 5.4와 5.5 요약, 코드를 바꿀 때 함께 고칠 것(5.3의 "나중에 코드가 바뀔 때").
7. **알려진 개선 거리**: 8절에 미룬 목록. 코드에는 TODO로 쓰지 않고 여기에만 모은다.

## 6. 테스트 후보

동작을 바꾸지 않으므로 새 테스트 코드는 쓰지 않는다. 기존 테스트가 그대로 통과하는지와, 정말 주석만 바뀌었는지를 확인한다.

| 확인하려는 것 | 종류 | 위치·명령 |
|---|---|---|
| 백엔드 기존 테스트 전부 통과(컴파일, 컨텍스트 로드로 YAML 확인 포함) | 통합 | `bash .claude/skills/work-test/run-tests.sh backend` (`StreamWebSocketHandlerTest.kt`, `StreamWebSocketHandlerSendTest.kt`, `SubscriptionRegistryTest.kt`, `ViewingPublisherTest.kt`, `EdgeGatewayApplicationTests.kt` 등) |
| 프론트엔드 기존 테스트와 타입 검사 통과 | 단위 | `bash .claude/skills/work-test/run-tests.sh frontend` (`stream.test.ts` 등, `tsc -b`) |
| 린트 통과 | 정적 검사 | `cd frontend && npm run lint` |
| backend·frontend에서 바뀐 줄이 모두 주석이나 빈 줄인가 | 정적 검사 | 아래 명령 1. 출력이 비어 있어야 한다 |
| 지도 문서의 번호표와 코드의 번호표가 같은가(빠짐·남음 없음, 48개) | 정적 검사 | 아래 명령 2. 출력이 비어 있고, 셈이 48이어야 한다 |
| compose 파일이 깨지지 않았나 | 정적 검사 | 저장소 최상위에서 `docker compose config -q` |

```bash
# 1. 주석·빈 줄 말고 바뀐 줄이 있으면 출력된다
git diff -U0 origin/main -- backend frontend \
  | grep -E '^[+-]' | grep -vE '^(\+\+\+|---) ' \
  | grep -vE '^[+-][[:space:]]*(//|/\*|\*|#|$)'

# 2. 코드와 지도의 번호표 집합 비교, 그리고 개수
diff <(git grep -ohE '\[실시간 [A-E]-[0-9]{2}[a-z]?\]' -- backend frontend | sort -u) \
     <(grep -ohE '\[실시간 [A-E]-[0-9]{2}[a-z]?\]' docs/architecture/realtime-flow.md | sort -u)
git grep -ohE '\[실시간 [A-E]-[0-9]{2}[a-z]?\]' -- backend frontend | sort -u | wc -l
```

명령 1은 5.3의 "코드 줄 끝에 주석을 붙이지 않는다"를 지켜야 통과한다. `docker-compose.yml`에서 `>-` 안에 `#`을 넣는 실수는 명령 1을 통과하므로, `docker compose config`로 보고 7절 E2E에서 서비스가 제대로 이어지는지(차트가 움직이는지)로 한 번 더 확인한다.

## 7. E2E 시나리오와 캡처할 화면

전체를 `docker compose up -d --build`로 띄우고 http://localhost:3000 에서 한다(nginx를 거치는 실제 길). 시나리오는 `docs/work/2026-12-01-realtime-flow-comments/e2e.mjs`에 틀(`e2e-template.mjs`)을 복사해 쓴다. 동작이 바뀌지 않는 작업이라 전·후가 **같아야** 통과다. 가격은 실시간이라 숫자는 다르지만 화면 구성과 "움직인다"는 사실이 같아야 한다.

| 순서 | 사용자가 하는 일 | 기대하는 결과 | 캡처 파일 | 전 화면도 캡처 |
|---|---|---|---|---|
| 1 | 첫 화면을 연다 | 종목 목록이 10줄 넘게 있고, 차트 범례(`.legend dd`)에 값이 있다 | `01-first-screen.png` | 예 |
| 2 | 30초 동안 지켜본다 | 범례 글자가 15번 이상 바뀐다(흐름 A·B가 이어져 있다). `pageErrors`가 없다 | `02-live-30s.png` | 예 |
| 3 | 목록에서 지금 선택되지 않은 첫 종목(`.market-row:not([aria-current])`)을 누른다 | 범례가 새 종목 값으로 바뀌고, 10초 안에 3번 이상 다시 바뀐다(흐름 D의 unsubscribe와 A-11의 subscribe가 이어진다) | `03-switch-market.png` | 예 |
| 4 | (스크립트) `docker compose exec frontend nginx -t` | `syntax is ok`, `test is successful` | `04-nginx-test.txt` (화면 캡처 없음) | 아니오 |
| 5 | 끝 | `result.json`의 `pageErrors`가 비어 있다 | (`result.json`) | 아니오 |

## 8. 하지 않는 것

- **동작 변경 전부.** 이번 작업은 주석과 문서만 바꾼다. 아래 개선 거리는 이번 조사에서 찾았지만, 사용자와 정한 대로 작업 하나에 PR 하나씩 다음 작업들로 미룬다. 지도 문서 7절("알려진 개선 거리")에 목록만 남긴다.
  - nginx `worker_connections`(1024, 웹소켓 하나가 칸 2개)와 `send_timeout`(기본 60초)을 우리 설정으로 명시·조정하기
  - JVM `-XX:+ExitOnOutOfMemoryError`, 힙 크기 명시, Tomcat `max-connections` 조정(세션마다 힙 약 127KB, 압축용 힙 밖 메모리 88~267KB)
  - 열린 세션 수 지표(게이트웨이 메트릭)
  - 재연결 첫 시도가 즉시(0초)라 게이트웨이 재시작 때 모든 브라우저가 한꺼번에 붙는 문제
  - `/api` upstream keepalive와 `proxy_http_version 1.1`(지금은 요청마다 새 TCP 연결)
  - `ConcurrentWebSocketSessionDecorator`의 5초/1MB 한도 정리(빼거나 실제로 쓰이게 바꾸기)
- **이름 바꾸기, 함수 나누기 같은 리팩터링.** 주석을 달다 보면 손대고 싶어지지만 동작 변경이 섞이면 "주석만 바뀌었나" 검사가 무의미해진다.
- **어댑터 → marketdata 흐름(`market.*` 이벤트) 번호표.** 브라우저까지 가는 실시간 길은 marketdata의 tick에서 시작한다. 어댑터 쪽은 필요하면 다른 묶음 문자로 다음에 단다.
- **테스트 파일 주석.** 테스트는 흐름을 따라 읽는 대상이 아니다.
- **새 테스트 코드.** 바뀌는 동작이 없다(6절).
- **주석에 행 번호 쓰기.** 코드가 바뀌면 바로 틀어진다(5.3).

## 9. 확인이 필요한 결정

사용자가 2026-12-01에 세 가지 모두 추천안으로 정했다: 1은 A(새 지도 문서), 2는 A(`[실시간 A-07]`), 3은 A(사실만 적기). 계획서 확정은 아직 아니다.

| 결정할 것 | 선택지 | 추천과 이유 |
|---|---|---|
| 1. 전체 순서(목차)를 어디에 둘까 | A. 새 문서 `docs/architecture/realtime-flow.md` + README 링크<br>B. `StreamWebSocketHandler.kt` 머리 주석에 목차<br>C. 따로 두지 않고 번호표와 `git grep`만 | **A.** 흐름이 프론트엔드·nginx·백엔드 세 모듈에 걸쳐 있어서 어느 한 코드 파일에 두기 어색하다. 문서는 표와 다이어그램을 쓸 수 있고, 실측 수치 같은 긴 설명을 코드 밖으로 빼서 주석을 짧게 유지할 수 있다(5.5). 대신 코드를 바꿀 때 문서도 함께 고쳐야 하는 부담이 생긴다(6절 명령 2가 빠짐을 잡는다). B는 코드 안에 있어 잊히지 않지만 Kotlin 파일 머리가 50줄 넘게 길어진다. C는 가장 가볍지만 코드 밖 단계(Tomcat·nginx) 설명을 둘 곳이 없다. 파일 이름에 날짜를 붙이지 않는 것은 한 시점의 보고서가 아니라 코드와 함께 고쳐 나가는 문서라서다 |
| 2. 번호표 글자 | A. `[실시간 A-07]` (한국어)<br>B. `[RT-A07]` (영어) | **A.** 사용자가 든 예(`[실시간 흐름 B-3]`)와 가깝고, 처음 보는 사람도 뜻을 바로 안다. `git grep -F`는 한국어도 그대로 찾는다. 단점은 터미널·IDE 검색창에서 한·영 전환을 한 번 해야 한다는 것이다. B는 치기 쉽지만 "RT"가 무엇인지 따로 알아야 한다 |
| 3. 이번에 찾은 문제(예: 5초/1MB 한도가 사실상 안 쓰임)를 코드 주석에 어떻게 남길까 | A. 사실만 적고, 고칠 거리는 지도 문서 "알려진 개선 거리"에만 모은다<br>B. 사실 + 그 자리에 `TODO(다음 작업)` 한 줄 | **A.** TODO는 고쳐질 때까지 코드에 남아 주석 양을 늘리고, 다음 작업 PR들이 각자 지우는 것을 잊기 쉽다. 목록이 한곳에 있으면 다음 작업을 고를 때 보기 쉽다. B는 코드를 읽다가 바로 "고칠 곳"임을 알 수 있다는 장점이 있다 |

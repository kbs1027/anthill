# 실시간 시세 흐름 지도

차트가 1초마다 움직이기까지 시세가 지나는 길을 번호로 정리한 문서다. 코드 곳곳에 `[실시간 A-01]` 같은 **번호표 주석**이 달려 있고, 이 문서는 그 번호표를 순서대로 모은 목차다.

## 1. 읽는 법

번호표는 `[실시간 <흐름>-<두 자리 번호>]` 꼴이다. 번호표 바로 아래 줄에는 앞 단계와 다음 단계가 어디 있는지 `서비스/파일#함수` 꼴로 적혀 있다.

```kotlin
// [실시간 A-10] 핸드셰이크가 끝나면 세션마다 보낼 줄(Outbox)과 보내기 전용 가상 스레드를 만든다.
//   앞 A-08 gateway/WebSocketConfig.kt#registerWebSocketHandlers · 다음 A-11 브라우저/stream.ts#connect onopen
```

한 흐름을 1번부터 순서대로 보려면 저장소 최상위에서 이렇게 한다.

```bash
# 흐름 A를 번호 순서대로
git grep -nF "[실시간 A-" -- backend frontend | LC_ALL=C sort -t'[' -k2
# 앞·다음 줄까지 함께 보기(파일 순서로 나온다)
git grep -nF -A1 "[실시간 A-" -- backend frontend
```

`-- backend frontend`는 이 문서를 결과에서 빼려는 것이다.

## 2. 구간

시세가 지나는 길은 다섯 구간이다. ①과 ②는 하나의 웹소켓이 nginx에서 둘로 나뉜 것이다.

| 구간 | 무엇이 오가나 | 연결을 거는 쪽 | 얼마나 유지 |
|---|---|---|---|
| ① 브라우저 → nginx | 웹소켓 `/ws` | 브라우저 | 탭이 열려 있는 동안 |
| ② nginx → 게이트웨이 | 웹소켓 터널(①과 1:1 짝) | nginx | ①과 같이 열리고 같이 닫힘 |
| ③ marketdata → 게이트웨이 | HTTP `POST /internal/events` (`chart.*`, 매초) | marketdata | keep-alive로 재사용 |
| ④ 게이트웨이 → marketdata | HTTP `POST /internal/events` (`realtime.viewing.v1`, 10초마다) | 게이트웨이 | keep-alive로 재사용 |
| ⑤ `/api` REST | 브라우저 → nginx → 게이트웨이 라우트 → marketdata | 각 단계의 앞쪽 | 요청 하나 동안 |

③과 ④는 nginx를 거치지 않고 Docker 네트워크에서 서비스끼리 바로 오간다.

```mermaid
flowchart LR
    B["브라우저 StreamClient"] ---|"① 웹소켓"| N["nginx"]
    N ---|"② 터널"| G["edge-gateway"]
    M["marketdata"] -->|"③ chart. 매초"| G
    G -->|"④ realtime.viewing 10초"| M
    B -.->|"⑤ /api"| N
```

## 3. 흐름

흐름은 다섯 묶음이다. 번호표의 알파벳이 묶음이다.

| 묶음 | 이름 | 단계 수 | 지나는 구간 |
|---|---|---|---|
| A | 연결 열기 | 13 | ① ② |
| B | 매초 시세 전달 | 14 | ③ → ② → ① |
| C | 생존 신호, 끊김 감지, 다시 연결 | 10 | ② ① ⑤ |
| D | 구독 바꾸기, 연결 닫기 | 7 | ① ② |
| E | 보고 있는 종목 알리기 | 4 | ④ |

### 흐름 A: 연결 열기

탭을 열면 `sharedStream()`이 웹소켓 하나를 열고, 화면이 원하는 구독을 보낸다. 우리 코드에 없는 단계(nginx, Tomcat 안에서 일어나는 일)는 그 동작을 정하는 설정 파일에 번호표를 달았다.

| 번호표 | 일어나는 일 | 번호표가 있는 곳 |
|---|---|---|
| `[실시간 A-01]` | (구간 ①) 브라우저가 nginx와 TCP 연결을 맺는다. nginx 연결 칸 1개째 | 브라우저/stream.ts#connect |
| `[실시간 A-02]` | (구간 ①) `GET /ws`에 `Upgrade: websocket`과 압축 제안을 담아 보낸다 | 브라우저/stream.ts#connect |
| `[실시간 A-03]` | (구간 ②) nginx가 게이트웨이로 TCP 연결을 새로 연다. nginx 칸 2개째, 임시 포트 1개 | nginx/nginx.conf `location = /ws` |
| `[실시간 A-04]` | (구간 ②) Tomcat Acceptor가 연결 칸(`max-connections`)을 잡고 받아 Poller에 등록한다 | gateway/application.yml `server.port` |
| `[실시간 A-05]` | (구간 ②) nginx가 `Upgrade`·`Connection` 헤더를 다시 붙여 넘긴다 | nginx/nginx.conf `location = /ws` |
| `[실시간 A-06]` | Poller가 읽을 것이 생긴 연결을 가상 스레드에 맡긴다 | gateway/application.yml `spring.threads.virtual.enabled` |
| `[실시간 A-07]` | (구간 ②) Spring이 핸드셰이크한다. 출처(Origin) 확인, 압축 협상 | gateway/WebSocketConfig.kt#registerWebSocketHandlers |
| `[실시간 A-08]` | Tomcat이 `101`에 `permessage-deflate`를 담아 답한다. 세션마다 압축기·해제기가 생긴다 | gateway/WebSocketConfig.kt#registerWebSocketHandlers |
| `[실시간 A-09]` | (구간 ② → ①) nginx가 101을 브라우저에 넘기고, 이때부터 터널이 된다 | nginx/nginx.conf `location = /ws` |
| `[실시간 A-10]` | 세션마다 보낼 줄(`Outbox`)과 보내기 전용 가상 스레드를 만든다 | gateway/StreamWebSocketHandler.kt#afterConnectionEstablished |
| `[실시간 A-11]` | (구간 ①) 열리면 기억해 둔 구독을 보낸다. 화면은 `subscribe`·`subscribeTickers`로 구독을 요청한다 | 브라우저/stream.ts#connect onopen, #subscribe, MarketList.tsx, CandleChart.tsx |
| `[실시간 A-12]` | (구간 ① → ②) 터널이 구독 메시지를 그대로 넘긴다 | nginx/nginx.conf `location = /ws` |
| `[실시간 A-13]` | (구간 ②) 구독 메시지를 읽어 구독 목록에 넣는다 | gateway/StreamWebSocketHandler.kt#handleTextMessage, SubscriptionRegistry.kt#subscribe, #subscribeTickers |

알아 둘 사실:

- **nginx 연결 칸.** `worker_processes`(auto = CPU 수)와 `worker_connections`(1024)는 우리 `nginx.conf`가 아니라 이미지 안의 `/etc/nginx/nginx.conf`에 있다. 이 칸 수에는 게이트웨이 쪽으로 연 연결도 들어가서, 웹소켓 하나가 칸 2개를 쓴다.
- **hop-by-hop 헤더.** `Upgrade`와 `Connection`은 "이 연결 한 구간에서만" 뜻이 있는 헤더라 프록시가 다음 구간에 넘기지 않는다. 그래서 nginx가 다시 붙인다. nginx가 upstream에 쓰는 HTTP 기본 버전은 1.0이고, 업그레이드는 1.1에만 있어서 `proxy_http_version 1.1`도 필요하다.
- **Tomcat 연결 칸.** Acceptor는 `accept()` 하기 **전에** 빈 칸을 기다린다(Tomcat 11.0.27 `Acceptor`의 `countUpOrAwaitConnection`). 칸은 Spring Boot 기본 8192, 다 차면 운영체제가 대기 줄(`accept-count` 기본 100)에 쌓고, 그것도 차면 새 연결은 시간 초과가 난다. 웹소켓은 닫힐 때까지 칸 하나를 쥔다.
- **압축.** 브라우저가 압축을 제안하고 Tomcat이 받아들인다(`permessage-deflate;client_max_window_bits=15`). nginx는 이 헤더를 그대로 넘길 뿐 압축에 관여하지 않는다. Tomcat은 메시지 사이에 압축 사전을 기억하므로, 세션마다 압축기 메모리가 붙어 있다(실측: 힙 밖 약 88KB, 시세가 흐르면 약 267KB).
- **터널.** 101을 넘긴 뒤 nginx는 웹소켓 프레임을 읽지 않고 바이트만 양쪽으로 옮긴다(nginx 1.28 `ngx_http_upstream_upgrade`).

### 흐름 B: 매초 시세 전달

marketdata가 1초마다 바뀐 시세를 모아 게이트웨이로 보내고(구간 ③), 게이트웨이가 연결마다 나눠 nginx 터널(②)과 브라우저(①)로 내려보낸다.

| 번호표 | 일어나는 일 | 번호표가 있는 곳 |
|---|---|---|
| `[실시간 B-01]` | 1초마다 `LivePublisher.tick`을 부른다 | marketdata/MarketdataConfig.kt#LiveTickSchedule.tick |
| `[실시간 B-02]` | 바뀐 캔들·정정·티커를 `chart.*` 이벤트로 만든다. 바뀐 게 없으면 아무것도 내지 않는다 | marketdata/LivePublisher.kt#tick |
| `[실시간 B-03]` | 이벤트를 봉투로 싸서 받는 곳의 큐에 넣고 바로 돌아온다. 받는 곳은 설정이 정한다 | event-bus/HttpEventTransport.kt#publish, marketdata/application.yml `events.subscribers`, backend/docker-compose.yml |
| `[실시간 B-04]` | 받는 곳 전용 가상 스레드가 200ms마다 큐를 비워 한 묶음으로 만든다 | event-bus/HttpEventTransport.kt#Lane.loop |
| `[실시간 B-05]` | (구간 ③) 묶음을 JSON 배열로 POST 한다. 끝내 실패하면 버린다 | event-bus/HttpEventTransport.kt#Lane.deliver |
| `[실시간 B-06]` | (구간 ③) 게이트웨이가 묶음을 받는다. `batch` 블록이 끝날 때 한 번에 내보낸다 | gateway/EventsController.kt#receive |
| `[실시간 B-07]` | 중복을 거르고, 핸들러가 `GatewayFanout`의 묶음에 모은다 | event-bus/EventInbox.kt#accept, gateway/EventsController.kt 핸들러, gateway/GatewayFanout.kt#onCandle |
| `[실시간 B-08]` | 세션마다 보낼 메시지를 만든다 | gateway/GatewayFanout.kt#deliver |
| `[실시간 B-09]` | 세션 보낼 줄에 넣고 바로 돌아온다. 64개 넘게 밀리면 끊는다 | gateway/StreamWebSocketHandler.kt#send |
| `[실시간 B-10]` | (구간 ②) 세션 전용 가상 스레드가 꺼내 보낸다. Tomcat이 압축해 소켓에 쓴다 | gateway/StreamWebSocketHandler.kt#send 안 executor 블록 |
| `[실시간 B-11]` | (구간 ② → ①) 터널이 바이트를 브라우저로 옮긴다 | nginx/nginx.conf `location = /ws` |
| `[실시간 B-12]` | (구간 ①) 받은 시각을 적고 `dispatch`로 넘긴다 | 브라우저/stream.ts#connect onmessage |
| `[실시간 B-13]` | type을 보고 리스너에 나눠 준다 | 브라우저/stream.ts#dispatch |
| `[실시간 B-14]` | 차트와 종목 목록이 값을 반영한다 | 브라우저/CandleChart.tsx onCandles, MarketList.tsx onTickers |

알아 둘 사실:

- **1초와 200ms.** 이벤트는 1초마다 만들어지지만(B-01), 보내는 쪽은 200ms마다 큐를 비운다(B-04). 그래서 대개는 1초에 POST 하나지만, 한 tick의 이벤트가 두 POST로 나뉠 수 있다. 그러면 그 초에는 세션마다 메시지가 두 번 나간다.
- **재시도와 버리기.** POST가 실패하면 200·400·800ms 쉬고 다시 보낸다(처음 1번 + 재시도 3번, 한 번에 5초 제한). 그래도 안 되면 버리고 `anthill.events.dropped`를 올린다. 큐에는 크기 제한이 없다.
- **JSON을 몇 번 만드나.** tickers JSON은 묶음마다 한 번 만들어 모든 세션이 같이 쓴다. candles JSON은 세션마다 구독이 달라서 따로 만든다. 압축은 Tomcat이 세션마다 따로 한다.
- **보내기를 나누는 이유.** `send`(B-09)는 줄에 넣기만 하고 돌아온다. 실제로 쓰는 것은 세션마다 하나씩 있는 가상 스레드다(B-10). 그래서 느린 브라우저 하나가 다른 세션이나 marketdata의 POST 처리를 붙잡지 않는다.
- **막힌 연결을 끊는 것.** 세션은 `ConcurrentWebSocketSessionDecorator`(5초·1MB 한도)로 감싸여 있지만, 이 데코레이터는 다른 스레드가 이미 보내는 중일 때만 한도를 검사한다(Spring Framework 7.0.10). 세션마다 보내는 스레드가 하나라 사실상 쓰이지 않는다. 실제로 끊는 것은 밀린 메시지 64개(`maxPending`)와 Tomcat 블로킹 쓰기 제한(기본 20초, `org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT`)이다.
- **nginx는 쌓아 두지 않는다.** 터널 버퍼는 방향마다 하나(`proxy_buffer_size`, 메모리 페이지 1개)다. 브라우저가 못 받으면 nginx는 게이트웨이 쪽에서 더 읽지 않고, 그 압력이 커널 TCP 버퍼를 거쳐 게이트웨이의 쓰기(B-10)까지 전달된다.

### 흐름 C: 생존 신호, 끊김 감지, 다시 연결

두 갈래다. 게이트웨이는 보낼 것이 없는 연결에 "살아 있다" 신호(ping)를 보내고(C-01 ~ C-03), 브라우저는 일정 시간 아무것도 못 받거나 다른 계기가 생기면 연결을 버리고 다시 붙는다(C-04 ~ C-08). 다시 붙은 뒤에는 끊긴 동안 놓친 값을 REST로 채운다(C-09, C-10).

| 번호표 | 일어나는 일 | 번호표가 있는 곳 |
|---|---|---|
| `[실시간 C-01]` | 250ms마다 `heartbeat`를 부른다 | gateway/HeartbeatTicker.kt#tick |
| `[실시간 C-02]` | 1초 넘게 보낼 줄에 넣은 게 없는 세션에 ping을 넣는다. 그다음은 B-09 → B-11과 같은 길 | gateway/StreamWebSocketHandler.kt#heartbeat |
| `[실시간 C-03]` | ping도 시세도 받은 시각에 적고, ping은 화면에 넘기지 않고 버린다 | 브라우저/stream.ts#connect onmessage, #dispatch |
| `[실시간 C-04]` | 열리면 0.5초마다 `checkStale`을 도는 타이머를 건다 | 브라우저/stream.ts#connect onopen |
| `[실시간 C-05]` | 3초 무소식이면 반쯤 끊긴 것으로 보고 다시 연결한다(이유 `stale`) | 브라우저/stream.ts#checkStale |
| `[실시간 C-06]` | 다른 계기: 소켓 닫힘(`closed`), 5초 안에 안 열림(`connect-timeout`), 네트워크 돌아옴(`online`), 탭이 다시 보임(`visibilitychange`) | 브라우저/stream.ts#connect onclose·connectTimer, #reconnectNow, #checkNow, #sharedStream |
| `[실시간 C-07]` | 옛 소켓을 버리고, 기다린 뒤 `connect`를 부른다 | 브라우저/stream.ts#discard, #scheduleReconnect |
| `[실시간 C-08]` | 다시 열리면 A-01부터 같은 길. 구독을 다시 보내고(A-11), 두 번째 열림부터 `onReconnect`를 부른다 | 브라우저/stream.ts#connect onopen |
| `[실시간 C-09]` | 화면이 끊긴 동안 놓친 값을 REST로 다시 받는다 | 브라우저/CandleChart.tsx, MarketList.tsx의 onReconnect |
| `[실시간 C-10]` | (구간 ⑤) REST 길: `fetch` → nginx `/api/` → 게이트웨이 라우트 → marketdata | 브라우저/client.ts#getJson, nginx/nginx.conf `location /api/`, gateway/application.yml 라우트 |

알아 둘 사실:

- **왜 250ms마다 보나.** 게이트웨이가 1초마다 확인하면 정상일 때도 메시지 사이가 2초까지 벌어질 수 있어 브라우저의 3초 판정에 너무 가깝다. 250ms마다 보면 사이가 많아야 약 1.25초다.
- **ping은 줄에 넣은 시각으로 고른다.** `lastSentAt`은 소켓에 실제로 쓴 시각이 아니라 보낼 줄에 넣은 시각이다. 보내기가 막힌 세션은 시세가 계속 줄에 들어가므로 ping을 받지 않는다. 그런 세션은 밀린 메시지 64개나 Tomcat 20초 제한으로 정리된다(흐름 D).
- **pong은 없다.** 게이트웨이는 브라우저의 응답을 기다리지 않는다. 끊김 판단은 브라우저가 한다.
- **시각을 비교한다.** 백그라운드 탭에서는 브라우저가 타이머를 늦게 돌리는데, `checkStale`은 타이머 횟수가 아니라 "지금 시각 − 마지막으로 받은 시각"을 보므로 잘못 판단하지 않는다.
- **다시 연결 간격.** 첫 시도는 즉시(0초), 그 뒤 1 → 2 → 4 … 30초에 ×0.5~1 무작위를 곱한다. 실패 횟수는 연결이 열린 뒤 첫 메시지를 받아야 0이 된다(받자마자 끊는 서버에 즉시 재시도를 끝없이 반복하지 않게). 첫 시도가 0초라, 게이트웨이가 재시작되면 모든 탭이 같은 순간에 다시 붙는다.
- **REST 길(구간 ⑤).** nginx의 `/api/`에는 `proxy_http_version`이 없어 기본 1.0이고 upstream keepalive도 없다. 그래서 요청마다 nginx → 게이트웨이 TCP 연결을 새로 열고 닫는다. 재연결 폭주는 곧 REST 폭주이기도 하다.

### 흐름 D: 구독 바꾸기, 연결 닫기

두 갈래다. 차트에서 종목·단위를 바꾸면 옛 구독을 푼다(D-01 ~ D-03). 연결은 브라우저 쪽(D-04)이나 게이트웨이 쪽(D-07)에서 닫히고, nginx가 반대쪽도 닫으며(D-05), 게이트웨이가 그 세션을 잊는다(D-06).

| 번호표 | 일어나는 일 | 번호표가 있는 곳 |
|---|---|---|
| `[실시간 D-01]` | 종목·단위를 바꾸면 차트의 정리 함수가 리스너를 떼고 옛 구독을 푼다 | 브라우저/CandleChart.tsx 정리 함수 |
| `[실시간 D-02]` | (구간 ①) 기억에서 빼고 `{"op":"unsubscribe"}`를 보낸다 | 브라우저/stream.ts#unsubscribe |
| `[실시간 D-03]` | 게이트웨이가 구독 목록에서 뺀다 | gateway/StreamWebSocketHandler.kt#handleTextMessage, SubscriptionRegistry.kt#unsubscribe |
| `[실시간 D-04]` | 브라우저 쪽 닫힘: 탭 닫기·페이지 이동, 다시 연결 전 `discard` | 브라우저/stream.ts#close, #discard |
| `[실시간 D-05]` | nginx는 한쪽이 닫히면 남은 것을 비우고 다른 쪽도 닫는다 | nginx/nginx.conf `location = /ws` |
| `[실시간 D-06]` | 게이트웨이가 닫힘·전송 오류를 받으면 세션을 잊는다 | gateway/StreamWebSocketHandler.kt#handleTransportError, #afterConnectionClosed, SubscriptionRegistry.kt#remove |
| `[실시간 D-07]` | 게이트웨이가 스스로 끊는다: 밀린 메시지 64개 초과, 쓰기 실패 | gateway/StreamWebSocketHandler.kt#drop |

알아 둘 사실:

- **구독을 바꾸는 순서.** React는 효과의 의존값(`market`, `unit`)이 바뀌면 옛 효과의 정리 함수(D-01)를 먼저 부르고, 새 값으로 효과를 다시 돌린다. 그래서 "옛 구독 풀기(D-02) → 새 구독(A-11)" 순서가 된다.
- **`close()`는 앱에서 부르지 않는다.** `sharedStream()`은 탭이 살아 있는 동안 하나뿐이고 앱 코드는 `close()`를 부르지 않는다(테스트만 부른다). 앱이 실제로 소켓을 닫는 곳은 다시 연결하기 전의 `discard`다.
- **nginx 터널의 기다림 한도.** 터널에는 타이머가 셋 있고, 모두 "막혀서 기다리는 동안"에만 돈다. 게이트웨이에서 읽기를 기다림 → `proxy_read_timeout`(1시간), 게이트웨이로 쓰기가 막힘 → `proxy_send_timeout`(1시간), **브라우저로 쓰기가 막힘 → `send_timeout`**(`proxy_`가 아니다. 우리 설정에 없어 기본 60초). 브라우저에서 읽기를 기다리는 타이머는 없다(nginx 1.28 `ngx_http_upstream_process_upgraded`).
- **게이트웨이가 끊는 두 경우.** 보낼 줄에 64개 넘게 밀리면 `send`가 바로 끊는다(B-09). 쓰기가 막혀 Tomcat 블로킹 쓰기 제한(기본 20초)이 지나면 오류가 나고 끊는다(B-10). 끊을 때는 막힌 연결의 닫기도 막힐 수 있어 따로 가상 스레드에서 닫는다.
- **브라우저는 어떻게 아나.** 어느 쪽에서 닫혔든 브라우저에는 `onclose`로 보이고, 흐름 C(C-06)로 이어져 다시 연결한다.

### 흐름 E: 보고 있는 종목 알리기

다른 흐름과 방향이 반대다(구간 ④, 게이트웨이 → marketdata). 게이트웨이가 "지금 차트로 보고 있는 종목"을 10초마다 알리면, marketdata는 정합성 검사(업비트·바이낸스 캔들과 맞는지 다시 확인하는 일)를 그 종목부터 한다.

| 번호표 | 일어나는 일 | 번호표가 있는 곳 |
|---|---|---|
| `[실시간 E-01]` | 10초마다 차트로 보는 종목(티커만 보는 것은 빼고)을 모아 `realtime.viewing.v1`로 낸다. 빈 목록도 보낸다 | gateway/ViewingPublisher.kt#publish, SubscriptionRegistry.kt#viewed |
| `[실시간 E-02]` | (구간 ④) B-03 ~ B-05와 같은 `HttpEventTransport`가 marketdata로 POST 한다 | gateway/GatewayConfig.kt#eventPublisher, gateway/application.yml `events.subscribers`, backend/docker-compose.yml |
| `[실시간 E-03]` | (구간 ④) marketdata가 받아 `ViewingTracker`에 게이트웨이별 최신 보고로 적는다 | marketdata/EventsController.kt#receive, event-bus/EventInbox.kt#accept, marketdata/Handlers.kt#ViewingHandler, marketdata/ViewingTracker.kt#update |
| `[실시간 E-04]` | 정합성 검사 순서를 정할 때 보고 있는 종목을 맨 앞에 둔다 | marketdata/ViewingTracker.kt#viewed, marketdata/Reconciler.kt#runDue |

알아 둘 사실:

- **게이트웨이 여러 대.** 보고는 `gatewayId`(게이트웨이가 켜질 때 정하는 무작위 값)별로 따로 적는다. `viewed()`는 30초 안에 소식이 있던 게이트웨이들의 종목을 합친다. 게이트웨이가 죽으면 30초 뒤 그 보고는 빠진다.
- **검사 순서.** `ReconcilePlanner.due`는 보고 있는 종목 → 24시간 거래대금 큰 순 → 짧은 단위 순으로 줄 세운다.

## 4. 코드 밖에서 일어나는 일

번호표는 그 동작을 정하는 설정 파일에 달았지만, 실제 동작은 nginx와 Tomcat 안에 있다. 근거와 기본값을 모아 둔다.

| 어디서 | 무엇이 | 우리 값 | 근거 |
|---|---|---|---|
| nginx | 워커 수, 워커당 연결 칸 | `auto`(CPU 수), 1024 (이미지 기본, 우리 파일에 없음) | nginx 공식 패키지 `alpine/nginx.conf` |
| nginx | 연결 칸에 게이트웨이 쪽 연결도 들어감 → 웹소켓 하나가 2칸 | — | nginx 문서 `worker_connections` |
| nginx | 101 이후 터널: 프레임을 읽지 않고 바이트만 복사, 방향마다 버퍼 하나 | `proxy_buffer_size` 기본(메모리 페이지 1개) | nginx 1.28 `ngx_http_upstream_upgrade`, `ngx_http_upstream_process_upgraded` |
| nginx | 터널 타이머: 게이트웨이 읽기 / 게이트웨이 쓰기 / 브라우저 쓰기 / 브라우저 읽기 | 1시간 / 1시간 / **60초(기본)** / 없음 | 같은 함수 |
| Tomcat | 연결 칸이 있어야 accept, 칸이 차면 대기 줄 | 8192, 100 (Spring Boot 기본) | Tomcat 11.0.27 `Acceptor`(`countUpOrAwaitConnection`), Spring Boot 4.1.2 설정 메타데이터 |
| Tomcat | 읽을 것이 생긴 연결을 실행기에 맡김 | 가상 스레드 | `spring.threads.virtual.enabled` |
| Tomcat | 압축(permessage-deflate) 협상, 세션마다 압축기·해제기 | `client_max_window_bits=15` | Tomcat 11.0.27 `PerMessageDeflate`, 응답 헤더 실측 |
| Tomcat | 블로킹 쓰기 제한 | 20초 (기본) | Tomcat 11.0.27 `websocket/Constants.DEFAULT_BLOCKING_SEND_TIMEOUT` |
| Spring | `ConcurrentWebSocketSessionDecorator`는 다른 스레드가 보내는 중일 때만 5초·1MB 한도를 검사 | 세션마다 보내는 스레드가 하나라 사실상 안 쓰임 | Spring Framework 7.0.10 `sendMessage` |

실측(로컬, M1 Pro): 연결 하나가 쓰는 메모리는 힙 약 127KB, 힙 밖(압축 상태) 약 88KB(연결만 열림)에서 약 267KB(시세가 흐름)였다.

## 5. 개발 서버에서 다른 점

`npm run dev`(http://localhost:5173)로 띄우면 nginx 자리에 Vite 프록시(`frontend/vite.config.ts`)가 선다. A-03, A-05, A-09, A-12, B-11, C-10, D-05처럼 nginx에 단 번호표의 단계를 개발 서버에서는 Vite가 한다. 타이머와 연결 칸 같은 nginx 설정은 개발 서버에는 해당하지 않는다.

## 6. 번호표 규칙

코드를 고칠 때 번호표도 함께 맞춘다.

- **모양.** 첫 줄은 `[실시간 A-07]`과 그 단계에서 일어나는 일 한 문장이다. 네트워크를 건너는 단계면 앞에 구간을 적는다(`(구간 ②)`). 둘째 줄은 두 칸 들여 `앞 <번호> <위치> · 다음 <번호> <위치>`를 적는다. 셋째 줄은 그 자리에서만 알 수 있는 사실이 있을 때만 쓴다.
- **위치 꼴.** `서비스/파일#함수`. 서비스는 `브라우저`, `nginx`, `gateway`, `marketdata`, `event-bus` 중 하나다. 함수가 없는 곳은 설정 이름을 쓴다(`gateway/application.yml server.port`).
- **놓는 자리.** 함수 단계면 함수 바로 위(KDoc이 있으면 KDoc 위), 함수 안 한 줄이 단계면 그 줄 바로 위. 코드 줄 끝에 붙이지 않는다.
- **한 줄에 번호표 하나.** 여러 흐름이 지나는 곳은 번호표 줄을 쌓는다. `[실시간 A-09 · B-11]`처럼 몰면 검색에 안 걸린다.
- **길이.** 번호표 한 블록은 2~3줄. 그보다 긴 설명은 이 문서에 쓴다.
- **행 번호는 쓰지 않는다.** 코드가 바뀌면 바로 틀어진다.
- **함수 이름을 바꾸거나 단계를 옮기면** 번호표, 앞·다음 줄, 이 문서의 표를 함께 고친다. 두 단계 사이에 새 단계를 끼우면 뒤 번호를 밀지 않고 `B-09a`처럼 글자를 붙인다.
- **주석 안에서 조심할 것.** Kotlin은 주석 안의 `/*`를 새 주석의 시작으로 보므로 KDoc에 `/api/**` 같은 경로를 쓰지 않는다. `docker-compose.yml`의 `>-` 아래 줄은 모두 값이라 거기에 `#` 주석을 넣지 않는다.

## 7. 알려진 개선 거리

번호표를 달며 찾은 것들이다. 코드에는 사실만 적고, 고칠 거리는 여기에만 모은다. 하나씩 따로 작업한다.

| 거리 | 관련 번호표 | 지금 | 생각해 볼 방향 |
|---|---|---|---|
| nginx 연결 칸과 타이머를 우리 설정으로 적기 | A-03, D-05 | `worker_connections` 1024(웹소켓 하나가 2칸), 브라우저 쓰기 `send_timeout` 기본 60초가 파일에 없음 | 값을 명시하고, 칸을 올릴 때 `worker_rlimit_nofile`도 함께 |
| 게이트웨이가 넘쳤을 때 멈춘 채 남지 않게 | A-04, B-10 | 힙 크기를 정하지 않음, OOM이면 응답 없는 프로세스로 남음, Tomcat 칸 8192 | `-XX:+ExitOnOutOfMemoryError`, 힙 크기 명시, `max-connections`를 힙 한도 아래로 |
| 열린 세션 수 지표 | A-10, D-06 | 지금 몇 개가 열려 있는지 볼 지표가 없음 | 세션 수 게이지 |
| 재시작 때 한꺼번에 다시 붙음 | C-07 | 첫 재연결이 0초라 모든 탭이 같은 순간에 붙음 | 첫 시도에도 짧은 무작위 대기 |
| `/api`도 연결을 재사용 | C-10 | nginx → 게이트웨이가 HTTP/1.0, keepalive 없음 → 요청마다 새 TCP 연결 | `proxy_http_version 1.1`과 upstream `keepalive` |
| 데코레이터 한도 정리 | B-09, B-10 | 5초·1MB 한도가 사실상 쓰이지 않음 | 빼거나, 실제로 쓰이게 바꾸기 |

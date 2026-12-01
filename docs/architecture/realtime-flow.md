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

다음 차례에 채운다.

### 흐름 C: 생존 신호, 끊김 감지, 다시 연결

다음 차례에 채운다.

### 흐름 D: 구독 바꾸기, 연결 닫기

다음 차례에 채운다.

### 흐름 E: 보고 있는 종목 알리기

다음 차례에 채운다.

## 4. 번호표 규칙

코드를 고칠 때 번호표도 함께 맞춘다.

- **모양.** 첫 줄은 `[실시간 A-07]`과 그 단계에서 일어나는 일 한 문장이다. 네트워크를 건너는 단계면 앞에 구간을 적는다(`(구간 ②)`). 둘째 줄은 두 칸 들여 `앞 <번호> <위치> · 다음 <번호> <위치>`를 적는다. 셋째 줄은 그 자리에서만 알 수 있는 사실이 있을 때만 쓴다.
- **위치 꼴.** `서비스/파일#함수`. 서비스는 `브라우저`, `nginx`, `gateway`, `marketdata`, `event-bus` 중 하나다. 함수가 없는 곳은 설정 이름을 쓴다(`gateway/application.yml server.port`).
- **놓는 자리.** 함수 단계면 함수 바로 위(KDoc이 있으면 KDoc 위), 함수 안 한 줄이 단계면 그 줄 바로 위. 코드 줄 끝에 붙이지 않는다.
- **한 줄에 번호표 하나.** 여러 흐름이 지나는 곳은 번호표 줄을 쌓는다. `[실시간 A-09 · B-11]`처럼 몰면 검색에 안 걸린다.
- **길이.** 번호표 한 블록은 2~3줄. 그보다 긴 설명은 이 문서에 쓴다.
- **행 번호는 쓰지 않는다.** 코드가 바뀌면 바로 틀어진다.
- **함수 이름을 바꾸거나 단계를 옮기면** 번호표, 앞·다음 줄, 이 문서의 표를 함께 고친다. 두 단계 사이에 새 단계를 끼우면 뒤 번호를 밀지 않고 `B-09a`처럼 글자를 붙인다.
- **주석 안에서 조심할 것.** Kotlin은 주석 안의 `/*`를 새 주석의 시작으로 보므로 KDoc에 `/api/**` 같은 경로를 쓰지 않는다. `docker-compose.yml`의 `>-` 아래 줄은 모두 값이라 거기에 `#` 주석을 넣지 않는다.

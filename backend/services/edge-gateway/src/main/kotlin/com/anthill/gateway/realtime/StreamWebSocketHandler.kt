package com.anthill.gateway.realtime

import com.anthill.contract.CandleUnit
import com.anthill.contract.ContractJson
import com.anthill.contract.InstrumentId
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.TextWebSocketHandler
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import java.util.logging.Logger

/**
 * `/ws`. 클라이언트 → {"op":"subscribe"|"unsubscribe","market":"UPBIT:KRW-BTC","unit":"1m"} | {"op":"subscribeTickers"}.
 * 잘못된 요청에는 {"type":"error","message":…}를 보내고 연결은 유지한다.
 * 보내기는 세션마다 자기 대기열과 가상 스레드에서 한다. 쓰기가 막힌 클라이언트(잠든 노트북, 가득 찬 TCP 버퍼)가
 * 보내는 쪽(marketdata 이벤트 처리)과 다른 세션을 붙잡지 않는다. 컨테이너 실행에서 이 핸들러의 상대는 nginx라, 브라우저가 못 받으면
 * nginx 버퍼가 차고 nginx가 읽기를 멈춰야 여기까지 밀린다(nginx는 브라우저 쓰기가 60초 막히면 닫는다). 밀린 메시지가 [maxPending]을 넘으면 그 연결을 끊는다
 * (메시지를 버리면 마감·정정이 빠진 차트가 남으므로 끊고, 클라이언트는 다시 붙어 최신 구간을 새로 받는다).
 * 세션은 ConcurrentWebSocketSessionDecorator로 감싸지만, 데코레이터는 다른 스레드가 이미 보내는 중일 때만
 * [sendTimeLimitMs](5초)·[bufferSizeLimit](1MB)를 검사한다. 이 핸들러는 세션마다 보내는 스레드가 하나라 이 한도는
 * 사실상 쓰이지 않는다. 막힌 연결을 실제로 끊는 것은 [maxPending]과 Tomcat 블로킹 쓰기 제한(기본 20초)이다.
 *
 * [heartbeatIdle](기본 1초) 동안 보낼 줄에 넣은 게 없는 연결에는 {"type":"ping"}을 보낸다([heartbeat]).
 * 브라우저는 ping이든 데이터든 3초 동안 아무것도 못 받으면 끊긴 것으로 보고 다시 연결한다(반쯤 끊긴 연결 감지).
 * pong은 받지 않는다. 죽은 연결은 쌓인 ping이 [maxPending]이나 쓰기 오류(Tomcat 블로킹 쓰기 제한 기본 20초)에 걸려 정리된다.
 *
 * 실시간 흐름 지도: docs/architecture/realtime-flow.md (이 파일: A-10, A-13, B-09, B-10, C-02, D-03, D-06, D-07)
 */
class StreamWebSocketHandler(
    private val registry: SubscriptionRegistry,
    private val sendTimeLimitMs: Int = 5_000,
    private val bufferSizeLimit: Int = 1 shl 20,
    private val maxPending: Int = 64,
    private val clock: Clock = Clock.systemUTC(),
    private val heartbeatIdle: Duration = Duration.ofSeconds(1),
) : TextWebSocketHandler() {

    private class Outbox(val session: WebSocketSession, val executor: ExecutorService, @Volatile var lastSentAt: Instant) {
        val pending = AtomicInteger()
    }

    private val log = Logger.getLogger(StreamWebSocketHandler::class.java.name)
    private val mapper = ContractJson.mapper()
    private val sessions = ConcurrentHashMap<String, Outbox>()

    // [실시간 A-10] 핸드셰이크가 끝나면 세션마다 보낼 줄(Outbox)과 보내기 전용 가상 스레드를 만든다.
    //   앞 A-08 gateway/WebSocketConfig.kt#registerWebSocketHandlers · 다음 A-11 브라우저/stream.ts#connect onopen
    override fun afterConnectionEstablished(session: WebSocketSession) {
        sessions[session.id] = Outbox(
            ConcurrentWebSocketSessionDecorator(session, sendTimeLimitMs, bufferSizeLimit),
            Executors.newSingleThreadExecutor(Thread.ofVirtual().name("ws-send-${session.id}").factory()),
            clock.instant(),
        )
    }

    // [실시간 A-13] (구간 ②) 구독 메시지를 읽어 구독 목록에 넣는다. 잘못된 요청이면 error를 보내고 연결은 그대로 둔다.
    //   앞 A-12 nginx/nginx.conf location = /ws · 다음 gateway/SubscriptionRegistry.kt#subscribe, #subscribeTickers
    override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
        try {
            val req = mapper.readTree(message.payload)
            when (val op = req.path("op").asString("")) {
                "subscribe", "unsubscribe" -> {
                    val market = InstrumentId.parse(req.path("market").asString(""))
                    val code = req.path("unit").asString("")
                    val unit = requireNotNull(CandleUnit.fromCode(code)) { "unknown unit $code" }
                    // [실시간 D-03] unsubscribe면 구독 목록에서 뺀다. 이 (종목, 단위)의 캔들은 이 세션에 더 가지 않는다.
                    //   앞 D-02 브라우저/stream.ts#unsubscribe · 다음 D-03 gateway/SubscriptionRegistry.kt#unsubscribe
                    if (op == "subscribe") registry.subscribe(session.id, market, unit) else registry.unsubscribe(session.id, market, unit)
                }
                "subscribeTickers" -> registry.subscribeTickers(session.id)
                else -> throw IllegalArgumentException("unknown op '$op'")
            }
        } catch (e: Exception) {
            send(session.id, mapper.writeValueAsString(mapOf("type" to "error", "message" to (e.message ?: "bad request"))))
        }
    }

    // [실시간 D-06] 전송 오류나 닫힘(아래 afterConnectionClosed)을 받으면 세션을 잊는다. 보내기 스레드를 멈추고 구독을 지운다.
    //   앞 D-05 nginx/nginx.conf location = /ws · 다음 D-06 gateway/SubscriptionRegistry.kt#remove
    override fun handleTransportError(session: WebSocketSession, exception: Throwable) {
        forget(session.id)
        if (session.isOpen) session.close(CloseStatus.SERVER_ERROR)
    }

    override fun afterConnectionClosed(session: WebSocketSession, status: CloseStatus) = forget(session.id)

    // [실시간 B-09] 세션 보낼 줄에 넣고 바로 돌아온다. 밀린 게 64개(maxPending)를 넘으면 그 연결을 끊는다.
    //   앞 B-08 gateway/GatewayFanout.kt#deliver · 다음 B-10 이 함수 안 executor 블록
    /** 막히지 않는다: 세션 대기열에 넣고 바로 돌아온다. */
    fun send(sessionId: String, json: String) {
        val out = sessions[sessionId] ?: return
        if (out.pending.incrementAndGet() > maxPending) {
            log.fine("session $sessionId is $maxPending messages behind, closing")
            drop(sessionId, out)
            return
        }
        out.lastSentAt = clock.instant()
        try {
            // [실시간 B-10] (구간 ②) 세션 전용 가상 스레드가 줄에서 차례로 꺼내 보낸다. Tomcat이 압축해 소켓에 쓴다.
            //   앞 B-09 · 다음 B-11 nginx/nginx.conf location = /ws
            //   소켓이 막히면 여기서 기다리다 20초(Tomcat 블로킹 쓰기 제한 기본값) 뒤 오류가 나고 drop으로 끊는다.
            out.executor.execute {
                try {
                    out.session.sendMessage(TextMessage(json))
                } catch (e: Exception) {
                    log.log(Level.FINE, "closing broken session $sessionId", e)
                    drop(sessionId, out)
                } finally {
                    out.pending.decrementAndGet()
                }
            }
        } catch (_: RejectedExecutionException) {
            // 이미 닫는 중
        }
    }

    // [실시간 C-02] ping을 넣을 세션을 고른다. 넣은 ping은 시세와 같은 길(B-09 → B-11)로 간다.
    //   앞 C-01 gateway/HeartbeatTicker.kt#tick · 다음 C-03 브라우저/stream.ts#connect onmessage
    /** [heartbeatIdle] 넘게 보낼 줄에 넣은 게 없는 세션에 ping을 보낸다. 데이터가 계속 가는 세션에는 보내지 않는다. */
    fun heartbeat() {
        val now = clock.instant()
        for ((id, out) in sessions) {
            if (Duration.between(out.lastSentAt, now) >= heartbeatIdle) send(id, PING)
        }
    }

    // [실시간 D-07] 게이트웨이가 스스로 끊는다. 밀린 메시지가 64개를 넘었거나(B-09) 쓰기가 실패했을 때(B-10).
    //   앞 이 파일 send · 다음 D-05 nginx/nginx.conf location = /ws, 브라우저에서는 C-06(onclose)
    private fun drop(sessionId: String, out: Outbox) {
        forget(sessionId)
        // 막힌 연결은 닫기도 막힐 수 있어 따로 닫는다.
        Thread.ofVirtual().start { runCatching { out.session.close(CloseStatus.SESSION_NOT_RELIABLE) } }
    }

    private fun forget(sessionId: String) {
        sessions.remove(sessionId)?.executor?.shutdownNow()
        registry.remove(sessionId)
    }

    companion object {
        const val PING = """{"type":"ping"}"""
    }
}

package com.anthill.eventbus

import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.logging.Level
import java.util.logging.Logger

/** [types]는 type 이름의 접두어 목록이다 (예: `market.`). */
data class Subscriber(val types: List<String>, val url: URI)

/**
 * 1단계 전송: 받는 곳마다 큐 하나와 스레드 하나를 두고 [flushInterval]마다 쌓인 이벤트를 JSON 배열로 POST 한다.
 * 스레드가 하나라 받는 곳별 순서가 지켜진다. 실패하면 처음 1번에 더해 [maxRetries]번 다시 보낸다
 * (200·400·800ms 쉼, 한 번에 5초 제한). 그래도 안 되면 버린 뒤 [onDropped]로 알린다. 큐에는 크기 제한이 없다.
 *
 * 실시간 흐름 지도: docs/architecture/realtime-flow.md (이 파일: B-03, B-04, B-05. 흐름 E의 E-02도 이 코드로 보낸다)
 */
class HttpEventTransport(
    private val producer: String,
    subscribers: List<Subscriber>,
    private val mapper: JsonMapper,
    private val clock: Clock,
    private val flushInterval: Duration = Duration.ofMillis(200),
    private val maxRetries: Int = 3,
    private val retryBase: Duration = Duration.ofMillis(200),
    private val http: HttpClient = HttpClient.newHttpClient(),
    private val onDropped: (Int) -> Unit = {},
) : EventPublisher, AutoCloseable {

    private val log = Logger.getLogger(HttpEventTransport::class.java.name)
    private val lanes = subscribers.map { Lane(it) }

    // [실시간 B-03] 이벤트를 봉투(EventEnvelope)로 싸서, type 접두어가 맞는 받는 곳의 큐에 넣고 바로 돌아온다.
    //   앞 B-02 marketdata/LivePublisher.kt#tick · 다음 B-04 이 파일 Lane.loop
    override fun publish(type: String, key: String, payload: Any) {
        val targets = lanes.filter { lane -> lane.subscriber.types.any { type.startsWith(it) } }
        if (targets.isEmpty()) return
        val envelope = EventEnvelope(
            UUID.randomUUID(), type, versionOf(type), key, clock.instant(), producer, mapper.valueToTree(payload),
        )
        targets.forEach { it.queue.add(envelope) }
    }

    override fun close() = lanes.forEach { it.stop() }

    private inner class Lane(val subscriber: Subscriber) {
        val queue = LinkedBlockingQueue<EventEnvelope>()
        @Volatile private var running = true
        private val worker = Thread.ofVirtual().name("events->${subscriber.url}").start { loop() }

        // [실시간 B-04] 받는 곳 전용 가상 스레드가 200ms(flushInterval)마다 큐를 비워 한 묶음으로 만든다.
        //   앞 B-03 이 파일 publish · 다음 B-05 이 파일 Lane.deliver
        //   한 tick의 이벤트가 두 묶음으로 나뉘거나, 재시도로 늦어지면 여러 tick이 한 묶음에 합쳐질 수 있다.
        private fun loop() {
            while (running) {
                try {
                    Thread.sleep(flushInterval)
                } catch (_: InterruptedException) {
                    if (!running) return
                }
                val batch = ArrayList<EventEnvelope>()
                queue.drainTo(batch)
                if (batch.isNotEmpty()) deliver(batch)
            }
        }

        // [실시간 B-05] (구간 ③) 묶음을 JSON 배열 하나로 POST 한다. 끝내 실패하면 버리고 onDropped로 알린다(메트릭 anthill.events.dropped).
        //   앞 B-04 이 파일 Lane.loop · 다음 B-06 gateway/EventsController.kt#receive
        private fun deliver(batch: List<EventEnvelope>) {
            val body = mapper.writeValueAsString(batch)
            for (attempt in 0..maxRetries) {
                if (attempt > 0) {
                    try {
                        Thread.sleep(retryBase.multipliedBy(1L shl (attempt - 1)))
                    } catch (_: InterruptedException) {
                        if (!running) return
                    }
                }
                if (send(body)) return
            }
            log.warning("dropped ${batch.size} events for ${subscriber.url}")
            onDropped(batch.size)
        }

        private fun send(body: String): Boolean = try {
            val request = HttpRequest.newBuilder(subscriber.url)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() in 200..299
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            log.log(Level.FINE, "event delivery failed for ${subscriber.url}", e)
            false
        }

        fun stop() {
            running = false
            worker.interrupt()
        }
    }

    private fun versionOf(type: String): Int = type.substringAfterLast(".v", "1").toIntOrNull() ?: 1
}

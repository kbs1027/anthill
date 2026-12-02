package com.anthill.gateway.realtime

import com.anthill.contract.CandleUpdateEvent
import com.anthill.contract.EventTypes
import com.anthill.contract.TickerSnapshot
import com.anthill.eventbus.EventEnvelope
import com.anthill.eventbus.EventHandler
import com.anthill.eventbus.EventInbox
import com.anthill.eventbus.InboxResult
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

// [실시간 B-07] 이벤트 종류별 핸들러. 캔들은 onCandle, 티커는 onTicker로 GatewayFanout의 묶음에 모은다.
//   앞 B-07 event-bus/EventInbox.kt#accept · 다음 B-07 gateway/GatewayFanout.kt#onCandle, #onTicker
class CandleUpdateHandler(private val fanout: GatewayFanout) : EventHandler<CandleUpdateEvent> {
    override val type = EventTypes.CHART_CANDLE_UPDATE
    override val payloadType = CandleUpdateEvent::class.java
    override fun handle(key: String, payload: CandleUpdateEvent, envelope: EventEnvelope) = fanout.onCandle(payload)
}

class TickerUpdateHandler(private val fanout: GatewayFanout) : EventHandler<TickerSnapshot> {
    override val type = EventTypes.CHART_TICKER_UPDATE
    override val payloadType = TickerSnapshot::class.java
    override fun handle(key: String, payload: TickerSnapshot, envelope: EventEnvelope) = fanout.onTicker(payload)
}

/**
 * marketdata가 1초마다 만든 `chart.*` 이벤트를 200ms마다 모아 보낸 묶음을 받는다.
 * 한 묶음은 세션마다 candles 메시지 하나와 tickers 메시지 하나(있을 때)로 나간다.
 */
@RestController
class EventsController(private val inbox: EventInbox, private val fanout: GatewayFanout) {

    // [실시간 B-06] (구간 ③) 게이트웨이가 묶음을 받는다. batch 블록 안에서 받은 이벤트를 모았다가 블록이 끝날 때 한 번에 내보낸다.
    //   앞 B-05 event-bus/HttpEventTransport.kt#Lane.deliver · 다음 B-07 event-bus/EventInbox.kt#accept
    @PostMapping("/internal/events")
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun receive(@RequestBody batch: List<EventEnvelope>): InboxResult = fanout.batch { inbox.accept(batch) }
}

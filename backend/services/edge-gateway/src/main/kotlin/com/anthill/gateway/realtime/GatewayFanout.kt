package com.anthill.gateway.realtime

import com.anthill.contract.Candle
import com.anthill.contract.CandleState
import com.anthill.contract.CandleUnit
import com.anthill.contract.CandleUpdateEvent
import com.anthill.contract.ContractJson
import com.anthill.contract.InstrumentId
import com.anthill.contract.TickerSnapshot
import java.math.BigDecimal
import java.time.Instant
import java.util.logging.Level
import java.util.logging.Logger

data class CandleItem(val market: InstrumentId, val unit: CandleUnit, val state: CandleState, val time: Instant, val candle: Candle?)

data class TickerItem(val market: InstrumentId, val price: BigDecimal, val changeRate: BigDecimal, val amount24h: BigDecimal)

data class StreamMessage(val type: String, val items: List<Any>)

/**
 * 받은 이벤트를 구독 세션에 나눠 보낸다. [batch] 안에서 받은 이벤트는 모아 두었다가
 * 세션마다 메시지 하나({"type":"candles"} 하나, {"type":"tickers"} 하나)로 보낸다.
 * tickers JSON은 묶음마다 한 번 만들어 모든 세션이 같이 쓰고, candles JSON은 세션마다 구독이 달라 따로 만든다.
 */
class GatewayFanout(private val registry: SubscriptionRegistry, private val sender: (session: String, json: String) -> Unit) {
    private val log = Logger.getLogger(GatewayFanout::class.java.name)
    private val mapper = ContractJson.mapper()
    private val current = ThreadLocal<Batch>()

    private class Batch {
        val candles = ArrayList<CandleUpdateEvent>()
        val tickers = ArrayList<TickerSnapshot>()
    }

    fun <T> batch(block: () -> T): T {
        if (current.get() != null) return block()
        val b = Batch()
        current.set(b)
        try {
            return block()
        } finally {
            current.remove()
            deliver(b)
        }
    }

    // [실시간 B-07] batch 안에서 불리면 묶음에 모아 두기만 한다(아래 onTicker도 같다). batch 밖이면 바로 내보낸다.
    //   앞 B-07 gateway/EventsController.kt 핸들러 · 다음 B-08 이 파일 deliver(batch가 끝날 때)
    fun onCandle(e: CandleUpdateEvent) {
        val b = current.get()
        if (b != null) b.candles += e else deliver(Batch().also { it.candles += e })
    }

    fun onTicker(t: TickerSnapshot) {
        val b = current.get()
        if (b != null) b.tickers += t else deliver(Batch().also { it.tickers += t })
    }

    // [실시간 B-08] 묶음이 끝나면 세션마다 보낼 메시지를 만들어 sender에 넘긴다.
    //   앞 B-07 이 파일 onCandle, onTicker · 다음 B-09 gateway/StreamWebSocketHandler.kt#send
    //   sender는 GatewayConfig.gatewayFanout에서 handler::send로 이어 두었다.
    private fun deliver(b: Batch) {
        if (b.candles.isNotEmpty()) {
            val perSession = LinkedHashMap<String, MutableList<CandleItem>>()
            for (e in b.candles) {
                val item = CandleItem(e.instrument, e.unit, e.state, e.start, e.candle)
                for (s in registry.sessionsFor(e.instrument, e.unit)) perSession.getOrPut(s) { ArrayList() } += item
            }
            perSession.forEach { (s, items) -> send(s, mapper.writeValueAsString(StreamMessage("candles", items))) }
        }
        if (b.tickers.isNotEmpty()) {
            val sessions = registry.tickerSessions()
            if (sessions.isNotEmpty()) {
                val json = mapper.writeValueAsString(
                    StreamMessage("tickers", b.tickers.map { TickerItem(it.instrument, it.tradePrice, it.signedChangeRate, it.accTradePrice24h) }),
                )
                sessions.forEach { send(it, json) }
            }
        }
    }

    private fun send(session: String, json: String) = try {
        sender(session, json)
    } catch (e: Exception) {
        log.log(Level.FINE, "send to $session failed", e)
    }
}

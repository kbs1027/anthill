package com.anthill.marketdata.live

import com.anthill.contract.InstrumentId
import com.anthill.contract.ViewingEvent
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** gateway들이 알려준 "지금 보고 있는 종목". 30초 넘게 소식이 없는 gateway의 보고는 버린다. */
class ViewingTracker(private val clock: Clock, private val ttl: Duration = Duration.ofSeconds(30)) {
    private val reports = ConcurrentHashMap<String, ViewingEvent>()

    // [실시간 E-03] 게이트웨이마다 가장 최근 보고 하나만 남긴다(gatewayId로 덮어쓴다).
    //   앞 E-03 marketdata/Handlers.kt#ViewingHandler · 다음 E-04 이 파일 viewed
    fun update(e: ViewingEvent) { reports[e.gatewayId] = e }

    // [실시간 E-04] 30초 안에 소식이 있던 게이트웨이들의 종목을 합친다. 정합성 검사가 이 목록을 먼저 본다.
    //   앞 E-03 이 파일 update · 다음 E-04 marketdata/Reconciler.kt#runDue
    fun viewed(): Set<InstrumentId> {
        val cutoff = clock.instant().minus(ttl)
        return reports.values.filter { it.at.isAfter(cutoff) }.flatMap { it.instruments }.toSet()
    }
}

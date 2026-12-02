package com.anthill.gateway.config

import com.anthill.gateway.realtime.StreamWebSocketHandler
import org.springframework.context.annotation.Configuration
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry

@Configuration
@EnableWebSocket
class WebSocketConfig(private val handler: StreamWebSocketHandler, private val ws: WsProperties) : WebSocketConfigurer {
    // [실시간 A-07] (구간 ②) 여기 등록한 대로 Spring이 GET /ws를 핸드셰이크한다. Origin이 allowed-origins(기본 *)에 맞는지 보고 압축을 협상한다.
    //   앞 A-06 gateway/application.yml spring.threads.virtual.enabled · 다음 A-08 바로 아래
    // [실시간 A-08] Tomcat이 101에 permessage-deflate를 담아 답한다. 이때 세션마다 압축기·해제기가 생긴다.
    //   앞 A-07 · 다음 A-09 nginx/nginx.conf location = /ws, A-10 gateway/StreamWebSocketHandler.kt#afterConnectionEstablished
    override fun registerWebSocketHandlers(registry: WebSocketHandlerRegistry) {
        registry.addHandler(handler, "/ws").setAllowedOriginPatterns(*ws.allowedOrigins.toTypedArray())
    }
}

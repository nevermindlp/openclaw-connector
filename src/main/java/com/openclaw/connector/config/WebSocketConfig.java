package com.openclaw.connector.config;

import com.openclaw.connector.bridge.DemoWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

  private final DemoWebSocketHandler demoWebSocketHandler;

  public WebSocketConfig(DemoWebSocketHandler demoWebSocketHandler) {
    this.demoWebSocketHandler = demoWebSocketHandler;
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry.addHandler(demoWebSocketHandler, "/ws/demo").setAllowedOrigins("*");
  }
}

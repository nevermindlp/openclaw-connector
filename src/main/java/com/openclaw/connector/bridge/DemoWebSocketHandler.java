package com.openclaw.connector.bridge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.openclaw.connector.gateway.OpenClawGatewayClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class DemoWebSocketHandler extends TextWebSocketHandler {

  private static final Logger log = LoggerFactory.getLogger(DemoWebSocketHandler.class);

  private final BrowserGatewayBridge bridge;
  private final OpenClawGatewayClient gatewayClient;
  private final ObjectMapper mapper;

  public DemoWebSocketHandler(
      BrowserGatewayBridge bridge, @Lazy OpenClawGatewayClient gatewayClient, ObjectMapper mapper) {
    this.bridge = bridge;
    this.gatewayClient = gatewayClient;
    this.mapper = mapper;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    bridge.register(session);
    log.info("Browser connected: {}", session.getId());
    try {
      ObjectNode status = mapper.createObjectNode();
      status.put("type", "bridge-status");
      status.put("gatewayHandshakeComplete", gatewayClient.isHandshakeComplete());
      status.put("message", "connected to connector; gateway frames will follow when ready");
      session.sendMessage(new TextMessage(mapper.writeValueAsString(status)));
    } catch (Exception e) {
      log.warn("Could not send welcome: {}", e.getMessage());
    }
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
    String payload = message.getPayload();
    if (!gatewayClient.isHandshakeComplete()) {
      ObjectNode err = mapper.createObjectNode();
      err.put("type", "bridge-error");
      err.put("message", "OpenClaw gateway handshake not complete yet; wait for hello-ok");
      session.sendMessage(new TextMessage(mapper.writeValueAsString(err)));
      return;
    }
    if (!gatewayClient.sendBrowserPayload(payload)) {
      ObjectNode err = mapper.createObjectNode();
      err.put("type", "bridge-error");
      err.put("message", "Gateway socket unavailable");
      session.sendMessage(new TextMessage(mapper.writeValueAsString(err)));
      return;
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    bridge.unregister(session);
    log.info("Browser disconnected: {} ({})", session.getId(), status);
  }
}

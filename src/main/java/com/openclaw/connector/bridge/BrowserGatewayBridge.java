package com.openclaw.connector.bridge;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
public class BrowserGatewayBridge {

  private static final Logger log = LoggerFactory.getLogger(BrowserGatewayBridge.class);

  private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();

  public void register(WebSocketSession session) {
    sessions.add(session);
    log.debug("Browser session registered: {} (total {})", session.getId(), sessions.size());
  }

  public void unregister(WebSocketSession session) {
    sessions.remove(session);
    log.debug("Browser session removed: {} (total {})", session.getId(), sessions.size());
  }

  public void broadcastFromGateway(String json) {
    TextMessage message = new TextMessage(json);
    for (WebSocketSession s : sessions) {
      if (s.isOpen()) {
        try {
          synchronized (s) {
            s.sendMessage(message);
          }
        } catch (IOException e) {
          log.warn("Failed to push to browser session {}: {}", s.getId(), e.getMessage());
        }
      }
    }
  }

  public int browserSessionCount() {
    return sessions.size();
  }
}

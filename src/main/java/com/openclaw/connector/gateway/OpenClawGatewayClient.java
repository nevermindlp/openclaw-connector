package com.openclaw.connector.gateway;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.openclaw.connector.bridge.BrowserGatewayBridge;
import com.openclaw.connector.config.OpenClawProperties;
import com.openclaw.connector.device.DeviceIdentityService;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SignatureException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

@Service
public class OpenClawGatewayClient {

  private static final Logger log = LoggerFactory.getLogger(OpenClawGatewayClient.class);
  private static final Pattern TOKEN_PATTERN =
      Pattern.compile("(\"token\"\\s*:\\s*\")([^\"]{4})[^\"]*(\")");

  private final OpenClawProperties props;
  private final DeviceIdentityService identity;
  private final BrowserGatewayBridge bridge;
  private final ObjectMapper mapper;
  private final HttpClient httpClient =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

  private final AtomicReference<WebSocket> webSocketRef = new AtomicReference<>();
  private final AtomicBoolean handshakeComplete = new AtomicBoolean(false);
  private final AtomicBoolean connectSent = new AtomicBoolean(false);
  private final AtomicReference<String> connectRequestId = new AtomicReference<>();
  private final AtomicBoolean stopping = new AtomicBoolean(false);

  private final ScheduledExecutor scheduler =
      new ScheduledExecutor(Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "openclaw-gateway-scheduler");
        t.setDaemon(true);
        return t;
      }));

  public OpenClawGatewayClient(
      OpenClawProperties props,
      DeviceIdentityService identity,
      BrowserGatewayBridge bridge,
      ObjectMapper mapper) {
    this.props = props;
    this.identity = identity;
    this.bridge = bridge;
    this.mapper = mapper;
  }

  @EventListener(ContextRefreshedEvent.class)
  @Order(100)
  public void onContextReady() {
    if (props.isAutoConnect()) {
      scheduler.execute(this::scheduleConnect);
    }
  }

  @PreDestroy
  public void shutdown() {
    stopping.set(true);
    WebSocket ws = webSocketRef.getAndSet(null);
    if (ws != null) {
      ws.sendClose(WebSocket.NORMAL_CLOSURE, "shutdown").join();
    }
    scheduler.shutdown();
  }

  private void scheduleConnect() {
    if (stopping.get()) {
      return;
    }
    handshakeComplete.set(false);
    connectSent.set(false);
    connectRequestId.set(null);

    String url = props.getGatewayUrl();
    if (url == null || url.isBlank()) {
      log.warn("openclaw.gateway-url is empty; skip connect");
      return;
    }
    try {
      URI uri = URI.create(url);
      log.info("Connecting to OpenClaw gateway: {}", uri.getScheme() + "://" + uri.getAuthority() + uri.getPath());
      WebSocket.Builder wsBuilder = httpClient.newWebSocketBuilder();
      String origin = props.effectiveGatewayWsOrigin();
      if (origin != null && !origin.isBlank()) {
        wsBuilder.header("Origin", origin);
        log.debug("WebSocket handshake Origin: {}", origin);
      }
      CompletableFuture<WebSocket> future = wsBuilder.buildAsync(uri, new GatewayListener());
      future.whenComplete(
          (ws, err) -> {
            if (err != null) {
              log.warn("WebSocket connect failed: {}", err.getMessage());
              scheduler.scheduleReconnect();
            }
          });
    } catch (Exception e) {
      log.warn("Invalid gateway URL or connect error: {}", e.getMessage());
      scheduler.scheduleReconnect();
    }
  }

  public boolean isHandshakeComplete() {
    return handshakeComplete.get();
  }

  /**
   * Forward a browser-originated Gateway frame (JSON text) to the gateway WebSocket.
   *
   * @return true if queued/sent
   */
  public boolean sendBrowserPayload(String json) {
    WebSocket ws = webSocketRef.get();
    if (ws == null || !handshakeComplete.get()) {
      return false;
    }
    ws.sendText(json, true);
    return true;
  }

  private class GatewayListener implements WebSocket.Listener {

    private final StringBuilder textBuffer = new StringBuilder();

    @Override
    public void onOpen(WebSocket webSocket) {
      webSocketRef.set(webSocket);
      log.info("Gateway WebSocket open; waiting for connect.challenge");
      WebSocket.Listener.super.onOpen(webSocket);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      textBuffer.append(data);
      if (!last) {
        return WebSocket.Listener.super.onText(webSocket, data, last);
      }
      String full = textBuffer.toString();
      textBuffer.setLength(0);
      try {
        handleGatewayText(webSocket, full);
      } catch (Exception e) {
        log.warn("Failed to handle gateway message: {}", e.getMessage());
      }
      return WebSocket.Listener.super.onText(webSocket, data, last);
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      log.info("Gateway WebSocket closed: {} {}", statusCode, reason);
      webSocketRef.compareAndSet(webSocket, null);
      handshakeComplete.set(false);
      connectSent.set(false);
      if (!stopping.get()) {
        scheduler.scheduleReconnect();
      }
      return WebSocket.Listener.super.onClose(webSocket, statusCode, reason);
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      log.warn("Gateway WebSocket error: {}", error.getMessage());
      webSocketRef.compareAndSet(webSocket, null);
      handshakeComplete.set(false);
      connectSent.set(false);
      if (!stopping.get()) {
        scheduler.scheduleReconnect();
      }
      WebSocket.Listener.super.onError(webSocket, error);
    }
  }

  private void handleGatewayText(WebSocket webSocket, String text) throws Exception {
    JsonNode root = mapper.readTree(text);
    String type = root.path("type").asText("");

    if ("event".equals(type) && "connect.challenge".equals(root.path("event").asText())) {
      String nonce = root.path("payload").path("nonce").asText("");
      if (!nonce.isEmpty() && connectSent.compareAndSet(false, true)) {
        sendConnect(webSocket, nonce);
      }
      bridge.broadcastFromGateway(text);
      return;
    }

    if ("res".equals(type)) {
      String id = root.path("id").asText("");
      if (id.equals(connectRequestId.get())
          && root.path("ok").asBoolean(false)) {
        String payloadType = root.path("payload").path("type").asText("");
        if ("hello-ok".equals(payloadType)) {
          handshakeComplete.set(true);
          scheduler.resetAttempts();
          log.info("Gateway handshake complete (hello-ok)");
          try {
            ObjectNode st = mapper.createObjectNode();
            st.put("type", "bridge-status");
            st.put("gatewayHandshakeComplete", true);
            st.put("message", "OpenClaw gateway hello-ok");
            JsonNode snapshot = root.path("payload").path("snapshot");
            if (!snapshot.isMissingNode() && !snapshot.isNull()) {
              st.set("snapshot", snapshot);
            }
            bridge.broadcastFromGateway(mapper.writeValueAsString(st));
          } catch (Exception ex) {
            log.debug("Could not broadcast handshake status: {}", ex.getMessage());
          }
        }
      }
      bridge.broadcastFromGateway(text);
      return;
    }

    bridge.broadcastFromGateway(text);
  }

  private void sendConnect(WebSocket webSocket, String nonce)
      throws NoSuchAlgorithmException,
          InvalidKeyException,
          SignatureException,
          JsonProcessingException {
    String reqId = java.util.UUID.randomUUID().toString();
    connectRequestId.set(reqId);
    long signedAt = System.currentTimeMillis();
    String token = props.getToken() == null ? "" : props.getToken();
    String platform = effectivePlatform();
    String deviceFamily = effectiveDeviceFamily();
    String payload = identity.buildAuthPayloadV3(nonce, signedAt, token, platform, deviceFamily);
    String signature = identity.signUtf8Payload(payload);

    ObjectNode root = mapper.createObjectNode();
    root.put("type", "req");
    root.put("id", reqId);
    root.put("method", "connect");

    ObjectNode params = mapper.createObjectNode();
    params.put("minProtocol", props.getMinProtocol());
    params.put("maxProtocol", props.getMaxProtocol());
    params.set("client", buildClientNode());
    params.put("role", props.getRole());
    ArrayNode scopes = mapper.createArrayNode();
    props.getScopes().forEach(scopes::add);
    params.set("scopes", scopes);
    params.set("caps", mapper.createArrayNode());
    params.set("commands", mapper.createArrayNode());
    params.set("permissions", mapper.createObjectNode());
    ObjectNode auth = mapper.createObjectNode();
    auth.put("token", token);
    params.set("auth", auth);
    params.put("locale", "en-US");
    params.put("userAgent", "openclaw-connector-java/" + props.getClientVersion());

    ObjectNode device = mapper.createObjectNode();
    device.put("id", identity.deviceId());
    device.put("publicKey", identity.publicKeyBase64Url());
    device.put("signature", signature);
    device.put("signedAt", signedAt);
    device.put("nonce", nonce);
    params.set("device", device);
    root.set("params", params);

    String json = mapper.writeValueAsString(root);
    log.debug("Sending connect request {}", redactSecrets(json));
    webSocket.sendText(json, true);
  }

  private ObjectNode buildClientNode() {
    ObjectNode client = mapper.createObjectNode();
    client.put("id", props.getClientId());
    client.put("version", props.getClientVersion());
    client.put("platform", effectivePlatform());
    client.put("mode", props.getClientMode());
    String df = effectiveDeviceFamily();
    if (df != null && !df.isEmpty()) {
      client.put("deviceFamily", df);
    }
    return client;
  }

  /** Same string used in {@code device} auth payload v3 and {@code connect.params.client.platform}. */
  private String effectivePlatform() {
    String p = props.getPlatform();
    if (p != null && !p.isBlank()) {
      return DeviceIdentityService.normalizeDeviceMetadata(p);
    }
    return DeviceIdentityService.normalizeDeviceMetadata(System.getProperty("os.name", ""));
  }

  private String effectiveDeviceFamily() {
    String d = props.getDeviceFamily();
    if (d == null || d.isBlank()) {
      return "";
    }
    return DeviceIdentityService.normalizeDeviceMetadata(d);
  }

  private static String redactSecrets(String json) {
    return TOKEN_PATTERN
        .matcher(json)
        .replaceAll("$1$2…$3");
  }

  /** Serializes reconnect delays on a single thread. */
  private final class ScheduledExecutor {
    private final ScheduledExecutorService exec;
    private final AtomicInteger attempt = new AtomicInteger();

    ScheduledExecutor(ScheduledExecutorService exec) {
      this.exec = exec;
    }

    void execute(Runnable r) {
      exec.execute(r);
    }

    void scheduleReconnect() {
      if (stopping.get()) {
        return;
      }
      int a = attempt.incrementAndGet();
      long delaySec = Math.min(60, (1L << Math.min(a, 5)));
      log.info("Scheduling gateway reconnect in {}s (attempt {})", delaySec, a);
      exec.schedule(
          () -> {
            attempt.set(0);
            OpenClawGatewayClient.this.scheduleConnect();
          },
          delaySec,
          TimeUnit.SECONDS);
    }

    void resetAttempts() {
      attempt.set(0);
    }

    void shutdown() {
      exec.shutdownNow();
    }
  }
}

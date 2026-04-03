package com.openclaw.connector.config;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "openclaw")
public class OpenClawProperties {

  /** WebSocket URL of the OpenClaw gateway (e.g. ws://localhost:18789/). */
  private String gatewayUrl = "ws://localhost:18789/";

  /** Must match gateway OPENCLAW_GATEWAY_TOKEN when auth is enabled. */
  private String token = "";

  private int minProtocol = 3;
  private int maxProtocol = 3;

  /**
   * Must be a literal allowed by the gateway schema (see {@code GATEWAY_CLIENT_IDS} in OpenClaw
   * {@code client-info.ts}), e.g. webchat-ui, openclaw-control-ui, webchat, cli.
   */
  private String clientId = "webchat-ui";

  private String clientVersion = "0.1.0";
  /**
   * Gateway {@code client.mode}: webchat, cli, ui, backend, node, probe, test — not the WS {@code
   * role} (operator/node).
   */
  private String clientMode = "webchat";
  /** operator | node */
  private String role = "operator";

  private List<String> scopes = List.of("operator.read", "operator.write", "operator.admin");

  /** Path to JSON file for persisted Ed25519 identity. */
  private String deviceStatePath = "./data/device-identity.json";

  /** Optional metadata; normalized to lowercase ASCII for v3 payload (empty ok). */
  private String platform = "";

  private String deviceFamily = "";

  private boolean autoConnect = true;

  /**
   * {@code Origin} header on the WebSocket upgrade. OpenClaw validates this against {@code
   * gateway.controlUi.allowedOrigins} for webchat-style clients. If empty, {@link
   * #effectiveGatewayWsOrigin()} derives {@code http(s)://host:port} from {@link #gatewayUrl}.
   */
  private String gatewayWsOrigin = "";

  public String getGatewayUrl() {
    return gatewayUrl;
  }

  public void setGatewayUrl(String gatewayUrl) {
    this.gatewayUrl = gatewayUrl;
  }

  public String getToken() {
    return token;
  }

  public void setToken(String token) {
    this.token = token;
  }

  public int getMinProtocol() {
    return minProtocol;
  }

  public void setMinProtocol(int minProtocol) {
    this.minProtocol = minProtocol;
  }

  public int getMaxProtocol() {
    return maxProtocol;
  }

  public void setMaxProtocol(int maxProtocol) {
    this.maxProtocol = maxProtocol;
  }

  public String getClientId() {
    return clientId;
  }

  public void setClientId(String clientId) {
    this.clientId = clientId;
  }

  public String getClientVersion() {
    return clientVersion;
  }

  public void setClientVersion(String clientVersion) {
    this.clientVersion = clientVersion;
  }

  public String getClientMode() {
    return clientMode;
  }

  public void setClientMode(String clientMode) {
    this.clientMode = clientMode;
  }

  public String getRole() {
    return role;
  }

  public void setRole(String role) {
    this.role = role;
  }

  public List<String> getScopes() {
    return scopes;
  }

  public void setScopes(List<String> scopes) {
    this.scopes = scopes;
  }

  public String getDeviceStatePath() {
    return deviceStatePath;
  }

  public void setDeviceStatePath(String deviceStatePath) {
    this.deviceStatePath = deviceStatePath;
  }

  public String getPlatform() {
    return platform;
  }

  public void setPlatform(String platform) {
    this.platform = platform;
  }

  public String getDeviceFamily() {
    return deviceFamily;
  }

  public void setDeviceFamily(String deviceFamily) {
    this.deviceFamily = deviceFamily;
  }

  public boolean isAutoConnect() {
    return autoConnect;
  }

  public void setAutoConnect(boolean autoConnect) {
    this.autoConnect = autoConnect;
  }

  public String getGatewayWsOrigin() {
    return gatewayWsOrigin;
  }

  public void setGatewayWsOrigin(String gatewayWsOrigin) {
    this.gatewayWsOrigin = gatewayWsOrigin;
  }

  /** Value to send as {@code Origin} on outbound Gateway WebSocket handshake (never {@code null}). */
  public String effectiveGatewayWsOrigin() {
    if (gatewayWsOrigin != null && !gatewayWsOrigin.isBlank()) {
      return gatewayWsOrigin.trim();
    }
    return deriveHttpOriginFromWsUrl(gatewayUrl);
  }

  static String deriveHttpOriginFromWsUrl(String wsUrl) {
    if (wsUrl == null || wsUrl.isBlank()) {
      return "";
    }
    try {
      URI u = URI.create(wsUrl.trim());
      String host = u.getHost();
      if (host == null || host.isEmpty()) {
        return "";
      }
      boolean tls = "wss".equalsIgnoreCase(u.getScheme());
      String httpScheme = tls ? "https" : "http";
      int port = u.getPort();
      boolean defaultPort = port < 0 || (tls && port == 443) || (!tls && port == 80);
      if (defaultPort) {
        return httpScheme + "://" + host;
      }
      return httpScheme + "://" + host + ":" + port;
    } catch (Exception e) {
      return "";
    }
  }
}

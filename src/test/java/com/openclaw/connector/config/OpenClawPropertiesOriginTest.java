package com.openclaw.connector.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class OpenClawPropertiesOriginTest {

  @Test
  void deriveOrigin_fromWsLoopbackWithPort() {
    assertEquals(
        "http://127.0.0.1:18789", OpenClawProperties.deriveHttpOriginFromWsUrl("ws://127.0.0.1:18789/"));
  }

  @Test
  void deriveOrigin_wssUsesHttps() {
    assertEquals(
        "https://gw.example.org:8443",
        OpenClawProperties.deriveHttpOriginFromWsUrl("wss://gw.example.org:8443/path"));
  }
}

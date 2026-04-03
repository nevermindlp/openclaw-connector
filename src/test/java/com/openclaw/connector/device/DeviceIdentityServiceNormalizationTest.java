package com.openclaw.connector.device;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DeviceIdentityServiceNormalizationTest {

  @Test
  void normalizeMetadata_lowercasesAsciiOnly() {
    assertEquals("", DeviceIdentityService.normalizeDeviceMetadata(null));
    assertEquals("", DeviceIdentityService.normalizeDeviceMetadata("   "));
    assertEquals("mac os x", DeviceIdentityService.normalizeDeviceMetadata("Mac OS X"));
  }
}

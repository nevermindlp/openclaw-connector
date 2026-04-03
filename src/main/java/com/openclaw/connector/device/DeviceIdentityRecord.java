package com.openclaw.connector.device;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class DeviceIdentityRecord {

  @JsonProperty("version")
  private int version = 1;

  private String deviceId;
  /** X.509 subjectPublicKeyInfo encoding (Base64). */
  private String publicKeyPkcs;

  /** PKCS#8 private key encoding (Base64). */
  private String privateKeyPkcs;

  private long createdAtMs;

  public int getVersion() {
    return version;
  }

  public void setVersion(int version) {
    this.version = version;
  }

  public String getDeviceId() {
    return deviceId;
  }

  public void setDeviceId(String deviceId) {
    this.deviceId = deviceId;
  }

  public String getPublicKeyPkcs() {
    return publicKeyPkcs;
  }

  public void setPublicKeyPkcs(String publicKeyPkcs) {
    this.publicKeyPkcs = publicKeyPkcs;
  }

  public String getPrivateKeyPkcs() {
    return privateKeyPkcs;
  }

  public void setPrivateKeyPkcs(String privateKeyPkcs) {
    this.privateKeyPkcs = privateKeyPkcs;
  }

  public long getCreatedAtMs() {
    return createdAtMs;
  }

  public void setCreatedAtMs(long createdAtMs) {
    this.createdAtMs = createdAtMs;
  }
}

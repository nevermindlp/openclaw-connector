package com.openclaw.connector.device;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openclaw.connector.config.OpenClawProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Ed25519 identity compatible with OpenClaw gateway device auth (v3 payload in
 * <a href="https://github.com/openclaw/openclaw/blob/main/src/gateway/device-auth.ts">device-auth.ts</a>).
 */
@Service
public class DeviceIdentityService {

  private final OpenClawProperties props;
  private final ObjectMapper objectMapper;
  private volatile KeyPair cachedPair;
  private volatile String cachedDeviceId;
  private volatile byte[] cachedRawPublicKey;

  public DeviceIdentityService(OpenClawProperties props, ObjectMapper objectMapper) {
    this.props = props;
    this.objectMapper = objectMapper;
  }

  public KeyPair keyPair() {
    if (cachedPair == null) {
      synchronized (this) {
        if (cachedPair == null) {
          loadOrCreate();
        }
      }
    }
    return cachedPair;
  }

  public String deviceId() {
    keyPair();
    return cachedDeviceId;
  }

  public byte[] rawPublicKey() {
    keyPair();
    return Arrays.copyOf(cachedRawPublicKey, cachedRawPublicKey.length);
  }

  /** Base64URL (no padding) of raw 32-byte Ed25519 public key, as used in connect.params.device.publicKey. */
  public String publicKeyBase64Url() {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(rawPublicKey());
  }

  /**
   * @param connectPlatform value sent as {@code connect.params.client.platform} (empty string ok);
   *     must match exactly after {@link #normalizeDeviceMetadata}.
   * @param connectDeviceFamily same for {@code client.deviceFamily} when present
   */
  public String buildAuthPayloadV3(
      String nonce,
      long signedAtMs,
      String token,
      String connectPlatform,
      String connectDeviceFamily) {
    List<String> scopes = props.getScopes();
    String scopesJoined = String.join(",", scopes);
    String tok = token == null ? "" : token;
    String platform = normalizeDeviceMetadata(connectPlatform);
    String deviceFamily = normalizeDeviceMetadata(connectDeviceFamily);
    return String.join(
        "|",
        "v3",
        deviceId(),
        props.getClientId(),
        props.getClientMode(),
        props.getRole(),
        scopesJoined,
        String.valueOf(signedAtMs),
        tok,
        nonce,
        platform,
        deviceFamily);
  }

  public String signUtf8Payload(String payload)
      throws NoSuchAlgorithmException, InvalidKeyException, SignatureException {
    Signature sig = Signature.getInstance("Ed25519");
    sig.initSign(keyPair().getPrivate());
    sig.update(payload.getBytes(StandardCharsets.UTF_8));
    byte[] signatureBytes = sig.sign();
    return Base64.getUrlEncoder().withoutPadding().encodeToString(signatureBytes);
  }

  public static String normalizeDeviceMetadata(String value) {
    if (value == null) {
      return "";
    }
    String t = value.trim();
    if (t.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder(t.length());
    for (int i = 0; i < t.length(); i++) {
      char c = t.charAt(i);
      if (c >= 'A' && c <= 'Z') {
        sb.append((char) (c + 32));
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  static byte[] rawPublicKeyBytes(PublicKey publicKey) {
    byte[] enc = publicKey.getEncoded();
    return Arrays.copyOfRange(enc, enc.length - 32, enc.length);
  }

  static String fingerprintDeviceId(byte[] rawPublicKey32)
      throws NoSuchAlgorithmException {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    byte[] digest = md.digest(rawPublicKey32);
    return HexFormat.of().formatHex(digest);
  }

  private void loadOrCreate() {
    Path path = Path.of(props.getDeviceStatePath());
    try {
      if (Files.isRegularFile(path)) {
        DeviceIdentityRecord rec =
            objectMapper.readValue(Files.readString(path), DeviceIdentityRecord.class);
        if (rec.getVersion() == 1 && rec.getPrivateKeyPkcs() != null && rec.getPublicKeyPkcs() != null) {
          byte[] privBytes = Base64.getDecoder().decode(rec.getPrivateKeyPkcs());
          byte[] pubBytes = Base64.getDecoder().decode(rec.getPublicKeyPkcs());
          KeyFactory kf = KeyFactory.getInstance("Ed25519");
          PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
          PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(pubBytes));
          byte[] raw = rawPublicKeyBytes(pub);
          String derivedId = fingerprintDeviceId(raw);
          if (rec.getDeviceId() != null && !rec.getDeviceId().equals(derivedId)) {
            rec.setDeviceId(derivedId);
            Files.createDirectories(path.getParent());
            objectMapper.writeValue(path.toFile(), rec);
          }
          applyKeys(new KeyPair(pub, priv), raw, derivedId);
          return;
        }
      }
    } catch (IOException | InvalidKeySpecException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("Failed to load device identity from " + path, e);
    }

    try {
      KeyPairGenerator gen = KeyPairGenerator.getInstance("Ed25519");
      KeyPair pair = gen.generateKeyPair();
      PublicKey pub = pair.getPublic();
      PrivateKey priv = pair.getPrivate();
      byte[] raw = rawPublicKeyBytes(pub);
      String deviceId = fingerprintDeviceId(raw);
      DeviceIdentityRecord rec = new DeviceIdentityRecord();
      rec.setVersion(1);
      rec.setDeviceId(deviceId);
      rec.setPublicKeyPkcs(Base64.getEncoder().encodeToString(pub.getEncoded()));
      rec.setPrivateKeyPkcs(Base64.getEncoder().encodeToString(priv.getEncoded()));
      rec.setCreatedAtMs(System.currentTimeMillis());
      Files.createDirectories(path.getParent());
      objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), rec);
      applyKeys(pair, raw, deviceId);
    } catch (IOException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("Failed to create device identity at " + path, e);
    }
  }

  private void applyKeys(KeyPair pair, byte[] rawPublic, String deviceId) {
    this.cachedPair = pair;
    this.cachedRawPublicKey = rawPublic;
    this.cachedDeviceId = deviceId;
  }
}

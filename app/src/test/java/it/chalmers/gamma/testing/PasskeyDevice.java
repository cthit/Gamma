package it.chalmers.gamma.testing;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A phone or security key: makes one passkey and signs with it, like a real authenticator. */
public final class PasskeyDevice {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
  private static final int PRESENT_AND_VERIFIED = 0x05;
  private static final int WITH_CREDENTIAL = 0x40;

  private final byte[] id =
      ByteBuffer.allocate(16)
          .putLong(UUID.randomUUID().getMostSignificantBits())
          .putLong(1)
          .array();
  private final KeyPair keys;
  private byte[] userHandle;
  private int uses;
  private boolean counts = true;

  public PasskeyDevice() {
    try {
      var generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      this.keys = generator.generateKeyPair();
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  public String credentialId() {
    return BASE64.encodeToString(this.id);
  }

  /** From now on it always says zero uses, like a passkey that several phones share. */
  public void stopCounting() {
    this.counts = false;
  }

  /** Goes through the whole registration, as the page does. */
  public Page register(Browser browser, String label) {
    var options = browser.postJson("/webauthn/register/options", "");
    if (options.status() != 200) return options;
    return browser.postJson("/webauthn/register", registration(options.body(), label));
  }

  /** Signs in, or confirms the sign-in, with the passkey. */
  public Page signIn(Browser browser) {
    var options = browser.postJson("/webauthn/authenticate/options", "");
    if (options.status() != 200) return options;
    return browser.postJson("/login/webauthn", assertion(options.body()));
  }

  /** The body of the request that saves this passkey, for the options that Gamma gave. */
  public String registration(String options, String label) {
    JsonNode publicKey = JSON.readTree(options);
    this.userHandle = Base64.getUrlDecoder().decode(publicKey.get("user").get("id").asString());
    var response = JSON.createObjectNode();
    response.put("attestationObject", BASE64.encodeToString(attestationObject(Browser.HOST)));
    response.put(
        "clientDataJSON",
        BASE64.encodeToString(
            clientData("webauthn.create", publicKey.get("challenge").asString())));
    response.putArray("transports").add("internal");
    var credential = JSON.createObjectNode();
    credential.put("id", credentialId());
    credential.put("rawId", credentialId());
    credential.set("response", response);
    credential.put("type", "public-key");
    credential.putObject("clientExtensionResults");
    credential.put("authenticatorAttachment", "platform");
    var body = JSON.createObjectNode();
    var key = body.putObject("publicKey");
    key.set("credential", credential);
    key.put("label", label);
    return JSON.writeValueAsString(body);
  }

  /** The body of the request that signs in, for the options that Gamma gave. */
  public String assertion(String options) {
    byte[] clientData =
        clientData("webauthn.get", JSON.readTree(options).get("challenge").asString());
    if (this.counts) this.uses++;
    byte[] authenticatorData = authenticatorData(Browser.HOST, PRESENT_AND_VERIFIED, this.uses);
    var response = JSON.createObjectNode();
    response.put("authenticatorData", BASE64.encodeToString(authenticatorData));
    response.put("clientDataJSON", BASE64.encodeToString(clientData));
    response.put("signature", BASE64.encodeToString(sign(authenticatorData, sha256(clientData))));
    response.put("userHandle", BASE64.encodeToString(this.userHandle));
    var body = JSON.createObjectNode();
    body.put("id", credentialId());
    body.put("rawId", credentialId());
    body.set("response", response);
    body.put("credType", "public-key");
    body.putObject("clientExtensionResults");
    body.put("authenticatorAttachment", "platform");
    return JSON.writeValueAsString(body);
  }

  void belongsTo(byte[] handle) {
    this.userHandle = handle;
  }

  byte[] registeredClientData() {
    return clientData("webauthn.create", BASE64.encodeToString(new byte[32]));
  }

  byte[] attestationObject(String host) {
    var credential = new ByteArrayOutputStream();
    credential.writeBytes(
        authenticatorData(host, PRESENT_AND_VERIFIED | WITH_CREDENTIAL, this.uses));
    credential.writeBytes(new byte[16]);
    credential.writeBytes(ByteBuffer.allocate(2).putShort((short) this.id.length).array());
    credential.writeBytes(this.id);
    credential.writeBytes(publicKey());
    var object = new ByteArrayOutputStream();
    object.write(0xa3);
    object.writeBytes(text("fmt"));
    object.writeBytes(text("none"));
    object.writeBytes(text("attStmt"));
    object.write(0xa0);
    object.writeBytes(text("authData"));
    object.writeBytes(bytes(credential.toByteArray()));
    return object.toByteArray();
  }

  /** The COSE form of the ES256 public key. */
  byte[] publicKey() {
    var point = ((ECPublicKey) this.keys.getPublic()).getW();
    var key = new ByteArrayOutputStream();
    key.writeBytes(new byte[] {(byte) 0xa5, 0x01, 0x02, 0x03, 0x26, 0x20, 0x01, 0x21});
    key.writeBytes(bytes(coordinate(point.getAffineX())));
    key.write(0x22);
    key.writeBytes(bytes(coordinate(point.getAffineY())));
    return key.toByteArray();
  }

  private static byte[] coordinate(BigInteger value) {
    byte[] signed = value.toByteArray();
    byte[] fixed = new byte[32];
    int length = Math.min(signed.length, 32);
    System.arraycopy(signed, signed.length - length, fixed, 32 - length, length);
    return fixed;
  }

  private static byte[] authenticatorData(String host, int flags, int uses) {
    return ByteBuffer.allocate(37)
        .put(sha256(host.getBytes(StandardCharsets.UTF_8)))
        .put((byte) flags)
        .putInt(uses)
        .array();
  }

  private static byte[] clientData(String type, String challenge) {
    return "{\"type\":\"%s\",\"challenge\":\"%s\",\"origin\":\"%s\",\"crossOrigin\":false}"
        .formatted(type, challenge, Browser.ORIGIN)
        .getBytes(StandardCharsets.UTF_8);
  }

  private byte[] sign(byte[]... parts) {
    try {
      var signature = Signature.getInstance("SHA256withECDSA");
      signature.initSign(this.keys.getPrivate());
      for (byte[] part : parts) signature.update(part);
      return signature.sign();
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  private static byte[] sha256(byte[] value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value);
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  private static byte[] text(String value) {
    byte[] encoded = new byte[value.length() + 1];
    encoded[0] = (byte) (0x60 + value.length());
    System.arraycopy(value.getBytes(StandardCharsets.UTF_8), 0, encoded, 1, value.length());
    return encoded;
  }

  private static byte[] bytes(byte[] value) {
    var header =
        value.length < 256
            ? new byte[] {0x58, (byte) value.length}
            : new byte[] {0x59, (byte) (value.length >> 8), (byte) value.length};
    byte[] encoded = Arrays.copyOf(header, header.length + value.length);
    System.arraycopy(value, 0, encoded, header.length, value.length);
    return encoded;
  }
}

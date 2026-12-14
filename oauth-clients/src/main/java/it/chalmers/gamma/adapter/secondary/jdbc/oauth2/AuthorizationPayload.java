package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import java.io.*;
import java.util.Base64;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;

final class AuthorizationPayload {
  private static final int MAX_BYTES = 1 << 20;
  private static final ObjectInputFilter TYPES =
      ObjectInputFilter.Config.createFilter(
          "maxdepth=64;maxrefs=10000;maxbytes=1048576;maxarray=1048576;java.base/*;org.springframework.security.**;org.springframework.util.**;!*");

  private AuthorizationPayload() {}

  static byte[] encode(OAuth2Authorization value) {
    var bytes = new ByteArrayOutputStream();
    try (var objects = new ObjectOutputStream(bytes)) {
      objects.writeObject(value);
    } catch (IOException failure) {
      throw new IllegalStateException("Could not encode OAuth authorization", failure);
    }
    if (bytes.size() > MAX_BYTES) throw new IllegalStateException("OAuth authorization too large");
    return bytes.toByteArray();
  }

  static OAuth2Authorization decodeLegacy(String encoded) {
    if (encoded.length() > 4 * ((MAX_BYTES + 2) / 3))
      throw new IllegalStateException("OAuth authorization too large");
    return decode(Base64.getDecoder().decode(encoded));
  }

  static OAuth2Authorization decode(byte[] bytes) {
    if (bytes.length > MAX_BYTES) throw new IllegalStateException("OAuth authorization too large");
    try (var objects = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
      objects.setObjectInputFilter(TYPES);
      if (objects.readObject() instanceof OAuth2Authorization authorization) return authorization;
      throw new IllegalStateException("Invalid stored OAuth authorization");
    } catch (IOException | ClassNotFoundException failure) {
      throw new IllegalStateException("Could not decode OAuth authorization", failure);
    }
  }
}

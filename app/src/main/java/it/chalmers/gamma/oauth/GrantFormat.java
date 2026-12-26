package it.chalmers.gamma.oauth;

import static java.util.stream.Collectors.toUnmodifiableSet;

import it.chalmers.gamma.platform.EncryptedBytes;
import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.platform.Tokens;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.security.Principal;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Component;

/**
 * How a grant looks in the database, where a thief must not find anything to use.
 *
 * <p>Its content is Spring's class as Java writes it, encrypted. What it is looked up by is only
 * there as hashes. Grants are read again after an upgrade of Gamma, so neither may change.
 */
@Component
class GrantFormat {

  private static final int MAX_BYTES = 1 << 20;

  /** Never add a class of Gamma here. Then it could not be moved or renamed any more. */
  private static final ObjectInputFilter CLASSES =
      ObjectInputFilter.Config.createFilter(
          "maxdepth=64;maxrefs=10000;maxbytes=1048576;maxarray=1048576;"
              + "java.base/*;org.springframework.security.**;org.springframework.util.**;!*");

  private final EncryptedBytes cipher;

  GrantFormat(MasterSecret secret) {
    this.cipher = new EncryptedBytes(secret, "Gamma OAuth authorization v1");
  }

  /** The content can only be read again with the same revision. */
  byte[] write(UUID revision, OAuth2Authorization grant) {
    var bytes = new ByteArrayOutputStream();
    try (var objects = new ObjectOutputStream(bytes)) {
      objects.writeObject(withPlainPrincipal(grant));
    } catch (IOException e) {
      throw new IllegalStateException("Could not write an OAuth authorization", e);
    }
    if (bytes.size() > MAX_BYTES) throw tooLarge();
    return this.cipher.encrypt(revision, bytes.toByteArray());
  }

  /**
   * Who signed in and how, without a password and without classes of Gamma, which {@link #CLASSES}
   * would refuse to read.
   */
  private static OAuth2Authorization withPlainPrincipal(OAuth2Authorization grant) {
    var signIn = signIn(grant);
    if (signIn == null) return grant;
    var plain =
        UsernamePasswordAuthenticationToken.authenticated(
            new User(signIn.getName(), "", signIn.getAuthorities()), null, signIn.getAuthorities());
    return OAuth2Authorization.from(grant).attribute(Principal.class.getName(), plain).build();
  }

  /** How the person was signed in when the client asked. */
  static @Nullable Authentication signIn(OAuth2Authorization grant) {
    return grant.getAttribute(Principal.class.getName());
  }

  /** Throws an IllegalStateException if it is damaged or belongs to another revision. */
  OAuth2Authorization read(UUID revision, byte[] content) {
    return deserialize(this.cipher.decrypt(revision, content));
  }

  static OAuth2Authorization deserialize(byte[] bytes) {
    if (bytes.length > MAX_BYTES) throw tooLarge();
    try (var objects = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
      objects.setObjectInputFilter(CLASSES);
      if (objects.readObject() instanceof OAuth2Authorization grant) return grant;
      throw new IllegalStateException("Not an OAuth authorization");
    } catch (IOException | ClassNotFoundException e) {
      throw new IllegalStateException("Could not read an OAuth authorization", e);
    }
  }

  private static IllegalStateException tooLarge() {
    return new IllegalStateException("The OAuth authorization is too large");
  }

  /** What a grant is looked up by. The stored names are part of the hashes. */
  private enum Key {
    /** Of the question on the consent page. */
    STATE("state", "state"),
    CODE("code", "code"),
    ACCESS_TOKEN("access_token", "access_token"),
    ID_TOKEN("oidc", "id_token");

    private final String storedName;
    private final String springName;

    Key(String storedName, String springName) {
      this.storedName = storedName;
      this.springName = springName;
    }

    private @Nullable String of(OAuth2Authorization grant) {
      return switch (this) {
        case STATE -> grant.getAttribute("state");
        case CODE -> value(grant.getToken(OAuth2AuthorizationCode.class));
        case ACCESS_TOKEN -> value(grant.getToken(OAuth2AccessToken.class));
        case ID_TOKEN -> value(grant.getToken(OidcIdToken.class));
      };
    }

    private static @Nullable String value(OAuth2Authorization.@Nullable Token<?> token) {
      return token == null ? null : token.getToken().getTokenValue();
    }

    private boolean matches(@Nullable OAuth2TokenType type) {
      return type == null || type.getValue().equals(this.springName);
    }

    private String hash(String token) {
      return Tokens.hash(this.storedName + ":" + token);
    }
  }

  /** Everything the grant can be found by. */
  static Set<String> hashes(OAuth2Authorization grant) {
    return Arrays.stream(Key.values())
        .filter(key -> key.of(grant) != null)
        .map(key -> key.hash(key.of(grant)))
        .collect(toUnmodifiableSet());
  }

  /** What to look for to find the grant of a token. Without a type it can be any. */
  static Set<String> hashes(String token, @Nullable OAuth2TokenType type) {
    return Arrays.stream(Key.values())
        .filter(key -> key.matches(type))
        .map(key -> key.hash(token))
        .collect(toUnmodifiableSet());
  }

  static boolean has(OAuth2Authorization grant, String token, @Nullable OAuth2TokenType type) {
    return Arrays.stream(Key.values())
        .anyMatch(key -> key.matches(type) && token.equals(key.of(grant)));
  }
}

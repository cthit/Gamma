package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import it.chalmers.gamma.app.Tokens;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

enum AuthorizationTokens {
  STATE("state"),
  CODE("code"),
  ACCESS("access_token"),
  ID("oidc");
  private final String name;

  AuthorizationTokens(String name) {
    this.name = name;
  }

  String value(OAuth2Authorization authorization) {
    return switch (this) {
      case STATE -> authorization.getAttribute("state");
      case CODE -> value(authorization.getToken(OAuth2AuthorizationCode.class));
      case ACCESS -> value(authorization.getToken(OAuth2AccessToken.class));
      case ID -> value(authorization.getToken(OidcIdToken.class));
    };
  }

  private static String value(OAuth2Authorization.Token<? extends OAuth2Token> token) {
    return token == null ? null : token.getToken().getTokenValue();
  }

  String key(String token) {
    return name + ":" + token;
  }

  static String[] hashes(OAuth2Authorization authorization) {
    return Arrays.stream(values())
        .filter(type -> type.value(authorization) != null)
        .map(type -> Tokens.hash(type.key(type.value(authorization))))
        .toArray(String[]::new);
  }

  private boolean accepts(@Nullable OAuth2TokenType type) {
    return type == null
        || name.equals(type.getValue())
        || (this == ID && type.getValue().equals("id_token"));
  }

  static boolean matches(OAuth2Authorization grant, String token, @Nullable OAuth2TokenType type) {
    return Arrays.stream(values())
        .anyMatch(kind -> kind.accepts(type) && token.equals(kind.value(grant)));
  }

  static String[] hashes(String token, @Nullable OAuth2TokenType type) {
    return Arrays.stream(values())
        .filter(kind -> kind.accepts(type))
        .map(kind -> Tokens.hash(kind.key(token)))
        .toArray(String[]::new);
  }
}

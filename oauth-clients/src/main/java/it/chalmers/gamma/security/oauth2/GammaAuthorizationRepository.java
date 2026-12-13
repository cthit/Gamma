package it.chalmers.gamma.security.oauth2;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

public interface GammaAuthorizationRepository {

  boolean save(OAuth2Authorization authorization);

  boolean invalidate(OAuth2Authorization authorization);

  void remove(OAuth2Authorization authorization);

  Optional<OAuth2Authorization> findById(String id);

  Optional<OAuth2Authorization> findByToken(String token, @Nullable OAuth2TokenType type);
}

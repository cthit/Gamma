package it.chalmers.gamma.security.oauth2;

import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import java.util.Optional;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;

public interface GammaAuthorizationRepository extends AuthorizationRevocations {

  void save(OAuth2Authorization authorization);

  void remove(OAuth2Authorization authorization);

  Optional<OAuth2Authorization> findById(String id);

  Optional<OAuth2Authorization> findByToken(GammaAuthorizationToken token);
}

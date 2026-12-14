package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.Optional;

@FunctionalInterface
public interface GrantedProfiles {
  Optional<GammaUser> forGrant(ProfilePolicy.OAuthGrant grant);
}

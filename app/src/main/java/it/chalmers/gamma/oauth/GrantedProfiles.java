package it.chalmers.gamma.oauth;

import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.ProfilePolicy;
import java.util.Optional;

@FunctionalInterface
public interface GrantedProfiles {
  Optional<GammaUser> forGrant(ProfilePolicy.OAuthGrant grant);
}

package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.Objects;

/**
 * A signed in user: one who has taken every sign-in step their account needs. A session that has
 * only taken some of them is a {@link SigningInAuthentication} instead.
 */
public record UserAuthentication(GammaUser gammaUser, boolean isAdmin)
    implements GammaAuthentication {
  public UserAuthentication {
    Objects.requireNonNull(gammaUser);
  }
}

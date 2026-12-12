package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.Objects;

/**
 * A user who has started signing in but still has a step left, such as the email code, the code of
 * an authenticator app or a passkey. Such a session is not signed in: everything that checks for a
 * {@link UserAuthentication}, such as who is signed in and whether they are an admin, turns it
 * away. Only the sign-in steps themselves read who it is.
 */
public record SigningInAuthentication(GammaUser gammaUser)
    implements GammaAuthentication, Actor.SigningIn {
  public SigningInAuthentication {
    Objects.requireNonNull(gammaUser);
  }
}

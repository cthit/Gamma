package it.chalmers.gamma.app.authentication;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.SigningInAuthentication;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class UserAccessGuardTest {

  private final UserAccessGuard guard = new UserAccessGuard(null, null);
  private final UserId me = new UserId(UUID.randomUUID());
  private final UserId someoneElse = new UserId(UUID.randomUUID());

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  /**
   * The sign-in steps read the account that is signing in, such as where to mail its code, but such
   * a session sees no one else, and is no admin.
   */
  @Test
  void aSessionThatIsSigningInSeesOnlyItsOwnAccount() {
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            this.me.value().toString(), null, List.of());
    token.setDetails(
        new SigningInAuthentication(
            new GammaUser(
                this.me,
                new Cid("jhalpert"),
                new Nick("Jim"),
                new FirstName("Jim"),
                new LastName("Halpert"),
                new AcceptanceYear(2020),
                null,
                null)));
    SecurityContextHolder.getContext().setAuthentication(token);

    assertTrue(this.guard.isMe(this.me));
    assertTrue(this.guard.haveAccessToUser(this.me, false));
    assertTrue(this.guard.accessToExtended(this.me));

    assertFalse(this.guard.isMe(this.someoneElse));
    assertFalse(this.guard.haveAccessToUser(this.someoneElse, false));
    assertFalse(this.guard.accessToExtended(this.someoneElse));
    assertFalse(this.guard.isAdmin());
  }
}

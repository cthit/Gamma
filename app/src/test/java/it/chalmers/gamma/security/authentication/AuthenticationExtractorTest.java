package it.chalmers.gamma.security.authentication;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.ProfilePolicy;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AuthenticationExtractorTest {

  private final AuthenticationExtractor actors = new AuthenticationExtractor();
  private final ProfileVisibility visibility =
      new ProfilePolicy(actors, (users, client) -> Set.of());
  private final UserId me = new UserId(UUID.randomUUID());
  private final UserId someoneElse = new UserId(UUID.randomUUID());

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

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

    assertEquals(ProfileVisibility.Access.EXTENDED, visibility.access(me, false));
    assertEquals(ProfileVisibility.Access.HIDDEN, visibility.access(someoneElse, false));
    var guard = new AccessGuard(actors, null);
    guard.require(AccessGuard.isAtSignInStep());
    token.setAuthenticated(false);
    assertThrows(
        AccessGuard.AccessDeniedException.class, () -> guard.require(AccessGuard.isAtSignInStep()));
    assertEquals(ProfileVisibility.Access.HIDDEN, visibility.access(me, false));
  }
}

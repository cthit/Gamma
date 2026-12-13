package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.user.domain.SessionState;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;

class SignInFactorsTest {

  private static final Instant REVOKED = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  void revocationRejectsFactorsAtOrBeforeTheCutoff() {
    for (Instant issued : List.of(REVOKED.minusSeconds(1), REVOKED)) {
      assertTrue(SignInFactors.isRevoked(authentication(issued), new SessionState(0, REVOKED)));
    }
    assertFalse(
        SignInFactors.isRevoked(
            authentication(REVOKED.plusMillis(1)), new SessionState(0, REVOKED)));
  }

  @Test
  void aFreshFactorCannotHideAnOlderRevokedFactor() {
    assertTrue(
        SignInFactors.isRevoked(
            authentication(REVOKED.plusSeconds(1), REVOKED.minusSeconds(1)),
            new SessionState(0, REVOKED)));
    assertFalse(
        SignInFactors.isRevoked(
            authentication(REVOKED.plusSeconds(1), REVOKED.plusSeconds(2)),
            new SessionState(0, REVOKED)));
  }

  @Test
  void sessionsWithoutFactorTimestampsCannotSurviveRevocation() {
    Authentication noFactors =
        UsernamePasswordAuthenticationToken.authenticated("user", null, List.of());
    assertTrue(SignInFactors.isRevoked(noFactors, new SessionState(0, REVOKED)));
    assertFalse(SignInFactors.isRevoked(noFactors, new SessionState(0, null)));
  }

  @Test
  void everyFactorMustBelongToTheCurrentSessionGeneration() {
    var state = new SessionState(2, REVOKED);
    var old = authentication(REVOKED.plusSeconds(50));
    assertTrue(SignInFactors.isRevoked(old, state));
    var later = old.toBuilder().authorities(roles -> roles.add(SignInFactors.session(1))).build();
    assertTrue(SignInFactors.isRevoked(later, state));
    var mixed = later.toBuilder().authorities(roles -> roles.add(SignInFactors.session(2))).build();
    assertTrue(SignInFactors.isRevoked(mixed, state));
    var current =
        authentication(REVOKED.minusSeconds(10)).toBuilder()
            .authorities(roles -> roles.add(SignInFactors.session(2)))
            .build();
    assertFalse(SignInFactors.isRevoked(current, state));
  }

  @Test
  void aSessionWithoutAGenerationIsBoundToTheFirstOneAndOthersKeepTheirs() {
    var legacy = authentication(REVOKED.plusSeconds(1));
    var bound = SignInFactors.inItsGeneration(legacy);
    assertInstanceOf(UsernamePasswordAuthenticationToken.class, bound);
    assertEquals(legacy.getName(), bound.getName());
    assertTrue(bound.getAuthorities().containsAll(legacy.getAuthorities()));
    assertTrue(bound.getAuthorities().contains(SignInFactors.session(0)));
    assertFalse(SignInFactors.isRevoked(bound, new SessionState(0, REVOKED)));
    assertTrue(SignInFactors.isRevoked(bound, new SessionState(1, REVOKED)));
    assertSame(bound, SignInFactors.inItsGeneration(bound));
  }

  @Test
  void recentConfirmationNeedsTheCorrectUnexpiredFactor() {
    assertFalse(SignInFactors.isRecent(null, SignInFactors.PASSKEY));
    var expired =
        FactorGrantedAuthority.withAuthority(SignInFactors.PASSKEY)
            .issuedAt(Instant.now().minus(SignInFactors.CONFIRMATION_VALIDITY).minusSeconds(1))
            .build();
    var fresh = FactorGrantedAuthority.fromAuthority(SignInFactors.PASSWORD);
    var authentication =
        UsernamePasswordAuthenticationToken.authenticated("user", null, List.of(expired, fresh));
    assertFalse(SignInFactors.isRecent(authentication, SignInFactors.PASSKEY));
    assertTrue(SignInFactors.isRecent(authentication, SignInFactors.PASSWORD));
  }

  private static Authentication authentication(Instant... issued) {
    return UsernamePasswordAuthenticationToken.authenticated(
        "user",
        null,
        Arrays.stream(issued)
            .map(time ->
                FactorGrantedAuthority.withAuthority(SignInFactors.PASSWORD).issuedAt(time).build())
            .toList());
  }
}

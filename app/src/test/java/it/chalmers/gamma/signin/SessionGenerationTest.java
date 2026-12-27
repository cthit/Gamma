package it.chalmers.gamma.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.people.SessionState;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;

class SessionGenerationTest {

  private static final Instant REVOKED = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  void revocationRejectsFactorsAtOrBeforeTheCutoff() {
    for (Instant issued : List.of(REVOKED.minusSeconds(1), REVOKED)) {
      assertTrue(SessionGeneration.isRevoked(authentication(issued), new SessionState(0, REVOKED)));
    }
    assertFalse(
        SessionGeneration.isRevoked(
            authentication(REVOKED.plusMillis(1)), new SessionState(0, REVOKED)));
  }

  @Test
  void aFreshFactorCannotHideAnOlderRevokedFactor() {
    assertTrue(
        SessionGeneration.isRevoked(
            authentication(REVOKED.plusSeconds(1), REVOKED.minusSeconds(1)),
            new SessionState(0, REVOKED)));
    assertFalse(
        SessionGeneration.isRevoked(
            authentication(REVOKED.plusSeconds(1), REVOKED.plusSeconds(2)),
            new SessionState(0, REVOKED)));
  }

  @Test
  void sessionsWithoutFactorTimestampsCannotSurviveRevocation() {
    Authentication noFactors =
        UsernamePasswordAuthenticationToken.authenticated("user", null, List.of());
    assertTrue(SessionGeneration.isRevoked(noFactors, new SessionState(0, REVOKED)));
    assertFalse(SessionGeneration.isRevoked(noFactors, new SessionState(0, null)));
  }

  @Test
  void everyFactorMustBelongToTheCurrentSessionGeneration() {
    var state = new SessionState(2, REVOKED);
    var old = authentication(REVOKED.plusSeconds(50));
    assertTrue(SessionGeneration.isRevoked(old, state));
    var later = old.toBuilder().authorities(roles -> roles.add(SessionGeneration.of(1))).build();
    assertTrue(SessionGeneration.isRevoked(later, state));
    var mixed = later.toBuilder().authorities(roles -> roles.add(SessionGeneration.of(2))).build();
    assertTrue(SessionGeneration.isRevoked(mixed, state));
    var current =
        authentication(REVOKED.minusSeconds(10)).toBuilder()
            .authorities(roles -> roles.add(SessionGeneration.of(2)))
            .build();
    assertFalse(SessionGeneration.isRevoked(current, state));
  }

  @Test
  void aSessionWithoutAGenerationIsBoundToTheFirstOneAndOthersKeepTheirs() {
    var legacy = authentication(REVOKED.plusSeconds(1));
    assertFalse(SessionGeneration.isRevoked(legacy, new SessionState(0, REVOKED)));
    assertTrue(SessionGeneration.isRevoked(legacy, new SessionState(1, REVOKED)));
    var bound = SessionGeneration.withGeneration(legacy);
    assertInstanceOf(UsernamePasswordAuthenticationToken.class, bound);
    assertEquals(legacy.getName(), bound.getName());
    assertTrue(bound.getAuthorities().containsAll(legacy.getAuthorities()));
    assertTrue(bound.getAuthorities().contains(SessionGeneration.of(0)));
    assertFalse(SessionGeneration.isRevoked(bound, new SessionState(0, REVOKED)));
    assertTrue(SessionGeneration.isRevoked(bound, new SessionState(1, REVOKED)));
    assertSame(bound, SessionGeneration.withGeneration(bound));
  }

  @Test
  void recentConfirmationNeedsTheCorrectUnexpiredFactor() {
    assertFalse(Factor.PASSKEY.isRecentIn(null));
    var expired =
        FactorGrantedAuthority.withAuthority(Factor.PASSKEY.authority())
            .issuedAt(Instant.now().minus(Factor.RECENT).minusSeconds(1))
            .build();
    var fresh = FactorGrantedAuthority.fromAuthority(Factor.PASSWORD.authority());
    var authentication =
        UsernamePasswordAuthenticationToken.authenticated("user", null, List.of(expired, fresh));
    assertFalse(Factor.PASSKEY.isRecentIn(authentication));
    assertTrue(Factor.PASSWORD.isRecentIn(authentication));
  }

  private static Authentication authentication(Instant... issued) {
    return UsernamePasswordAuthenticationToken.authenticated(
        "user",
        null,
        Arrays.stream(issued)
            .map(time ->
                FactorGrantedAuthority.withAuthority(Factor.PASSWORD.authority())
                    .issuedAt(time)
                    .build())
            .toList());
  }
}

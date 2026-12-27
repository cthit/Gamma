package it.chalmers.gamma.signin;

import it.chalmers.gamma.people.SessionState;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

final class SessionGeneration {

  private static final String PREFIX = "SESSION_GENERATION_";

  private SessionGeneration() {}

  static GrantedAuthority of(long generation) {
    return new SimpleGrantedAuthority(PREFIX + generation);
  }

  static boolean isRevoked(Authentication session, SessionState account) {
    var generations = generations(session);
    return generations.isEmpty()
        ? isLegacyRevoked(session, account)
        : !generations.equals(List.of(of(account.generation())));
  }

  static Authentication withGeneration(Authentication session) {
    if (!generations(session).isEmpty()) return session;
    return session.toBuilder().authorities(authorities -> authorities.add(of(0))).build();
  }

  private static List<? extends GrantedAuthority> generations(Authentication session) {
    return session.getAuthorities().stream()
        .filter(authority -> authority instanceof SimpleGrantedAuthority)
        .filter(authority -> authority.getAuthority().startsWith(PREFIX))
        .toList();
  }

  private static boolean isLegacyRevoked(Authentication session, SessionState account) {
    if (account.generation() != 0) return true;
    if (account.revokedAt() == null) return false;
    var shown =
        session.getAuthorities().stream()
            .filter(FactorGrantedAuthority.class::isInstance)
            .map(FactorGrantedAuthority.class::cast)
            .toList();
    return shown.isEmpty()
        || !shown.stream().allMatch(factor -> account.acceptsLegacy(factor.getIssuedAt()));
  }
}

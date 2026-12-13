package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.domain.SessionState;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public final class SignInFactors {

  public static final String PASSWORD = FactorGrantedAuthority.PASSWORD_AUTHORITY;

  public static final String PASSKEY = FactorGrantedAuthority.WEBAUTHN_AUTHORITY;

  public static final String TOTP = "FACTOR_TOTP";

  public static final String EMAIL = "FACTOR_EMAIL";

  public static final Duration CONFIRMATION_VALIDITY = Duration.ofMinutes(10);

  private static final String SESSION = "SESSION_GENERATION_";

  private SignInFactors() {}

  public static SimpleGrantedAuthority session(long generation) {
    return new SimpleGrantedAuthority(SESSION + generation);
  }

  public static Authentication inItsGeneration(Authentication authentication) {
    if (!generations(authentication).isEmpty()) return authentication;
    return authentication.toBuilder().authorities(grants -> grants.add(session(0))).build();
  }

  private static List<SimpleGrantedAuthority> generations(Authentication authentication) {
    return authentication.getAuthorities().stream()
        .filter(SimpleGrantedAuthority.class::isInstance)
        .map(SimpleGrantedAuthority.class::cast)
        .filter(authority -> authority.getAuthority().startsWith(SESSION))
        .toList();
  }

  public static boolean isRevoked(Authentication authentication, SessionState sessions) {
    var grants = generations(authentication);
    if (!grants.isEmpty()) return !grants.equals(List.of(session(sessions.generation())));
    if (sessions.generation() != 0) return true;
    if (sessions.revokedAt() == null) return false;
    var factors =
        authentication.getAuthorities().stream()
            .filter(FactorGrantedAuthority.class::isInstance)
            .map(FactorGrantedAuthority.class::cast)
            .toList();
    return factors.isEmpty()
        || factors.stream().anyMatch(factor -> !sessions.acceptsLegacy(factor.getIssuedAt()));
  }

  public static String authority(SignInState.Factor factor) {
    return switch (factor) {
      case PASSWORD -> PASSWORD;
      case TOTP -> TOTP;
      case EMAIL -> EMAIL;
      case PASSKEY -> PASSKEY;
    };
  }

  public static Set<SignInState.Factor> shown(Authentication authentication) {
    var shown = EnumSet.noneOf(SignInState.Factor.class);
    for (var factor : SignInState.Factor.values()) {
      if (has(authentication, authority(factor))) shown.add(factor);
    }
    return shown;
  }

  public static boolean has(Authentication authentication, String factor) {
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(authority -> factor.equals(authority.getAuthority()));
  }

  public static boolean isRecent(Authentication authentication, String factor) {
    if (authentication == null) {
      return false;
    }

    Instant cutoff = Instant.now().minus(CONFIRMATION_VALIDITY);
    return authentication.getAuthorities().stream()
        .filter(authority -> factor.equals(authority.getAuthority()))
        .findFirst()
        .filter(FactorGrantedAuthority.class::isInstance)
        .map(FactorGrantedAuthority.class::cast)
        .map(authority -> authority.getIssuedAt().isAfter(cutoff))
        .orElse(false);
  }
}

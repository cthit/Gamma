package it.chalmers.gamma.signin;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;

public enum Factor {
  PASSWORD(FactorGrantedAuthority.PASSWORD_AUTHORITY),
  TOTP("FACTOR_TOTP"),
  EMAIL("FACTOR_EMAIL"),
  PASSKEY(FactorGrantedAuthority.WEBAUTHN_AUTHORITY);

  static final Duration RECENT = Duration.ofMinutes(10);

  private final String authority;

  Factor(String authority) {
    this.authority = authority;
  }

  public String authority() {
    return this.authority;
  }

  Authentication addTo(Authentication session, Instant shownAt) {
    return session.toBuilder()
        .authorities(authorities -> {
          authorities.removeIf(authority -> this.authority.equals(authority.getAuthority()));
          authorities.add(
              FactorGrantedAuthority.withAuthority(this.authority).issuedAt(shownAt).build());
        })
        .build();
  }

  static Set<Factor> shownIn(Authentication session) {
    var shown = EnumSet.noneOf(Factor.class);
    for (var factor : values()) if (factor.isShownIn(session)) shown.add(factor);
    return shown;
  }

  boolean isShownIn(@Nullable Authentication session) {
    return session != null
        && session.getAuthorities().stream()
            .anyMatch(authority -> this.authority.equals(authority.getAuthority()));
  }

  boolean isRecentIn(@Nullable Authentication session) {
    return session != null
        && session.getAuthorities().stream()
            .filter(authority -> this.authority.equals(authority.getAuthority()))
            .filter(FactorGrantedAuthority.class::isInstance)
            .map(FactorGrantedAuthority.class::cast)
            .anyMatch(factor -> factor.getIssuedAt().isAfter(Instant.now().minus(RECENT)));
  }
}

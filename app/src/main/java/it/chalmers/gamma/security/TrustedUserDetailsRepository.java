package it.chalmers.gamma.security;

import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.security.signin.SignInFactors;
import java.time.Instant;
import java.util.Collections;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

public class TrustedUserDetailsRepository implements UserDetailsService {

  private final AccountQueries accounts;

  public TrustedUserDetailsRepository(AccountQueries accounts) {
    this.accounts = accounts;
  }

  public GammaUser getGammaUser(UUID userId, Authentication authentication) {
    var account =
        this.accounts
            .findById(userId)
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));

    if (account.locked() || isRevoked(authentication, account.revokedAt())) {
      // Ends the sessions of a user that was locked after signing in
      throw new UsernameNotFoundException("Session is no longer valid");
    }

    return account.profile(true);
  }

  /**
   * Whether the session has a factor, such as a password or passkey, that was checked at or before
   * {@code revokedAt}. A session without one is from before that was recorded, so it is treated as
   * revoked as well.
   */
  private static boolean isRevoked(Authentication authentication, @Nullable Instant revokedAt) {
    return SignInFactors.isRevoked(authentication, revokedAt);
  }

  @Override
  public UserDetails loadUserByUsername(String userIdentifier) throws UsernameNotFoundException {
    var account =
        accounts
            .credentials(userIdentifier)
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));

    if (account.password() == null) {
      // Same error to masquerade the account being locked
      throw new UsernameNotFoundException("User credentials needs to be created");
    }

    return new User(
        account.id().toString(),
        account.password(),
        true,
        true,
        true,
        !account.locked(),
        Collections.emptyList());
  }
}

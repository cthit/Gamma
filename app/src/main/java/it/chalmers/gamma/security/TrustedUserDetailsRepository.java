package it.chalmers.gamma.security;

import it.chalmers.gamma.app.signin.SessionAccounts;
import it.chalmers.gamma.security.signin.SignInFactors;
import java.util.List;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

public class TrustedUserDetailsRepository implements UserDetailsService {

  private final SessionAccounts accounts;

  public TrustedUserDetailsRepository(SessionAccounts accounts) {
    this.accounts = accounts;
  }

  @Override
  public UserDetails loadUserByUsername(String userIdentifier) throws UsernameNotFoundException {
    var account =
        accounts
            .credentials(userIdentifier)
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));

    if (account.password() == null) {
      throw new UsernameNotFoundException("User credentials needs to be created");
    }

    return new User(
        account.user().value().toString(),
        account.password(),
        true,
        true,
        true,
        !account.locked(),
        List.of(SignInFactors.session(account.generation())));
  }
}

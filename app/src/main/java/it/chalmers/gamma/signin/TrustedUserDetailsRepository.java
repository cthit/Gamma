package it.chalmers.gamma.signin;

import java.util.List;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

public class TrustedUserDetailsRepository implements UserDetailsService {

  private final Credentials credentials;

  public TrustedUserDetailsRepository(Credentials credentials) {
    this.credentials = credentials;
  }

  @Override
  public UserDetails loadUserByUsername(String userIdentifier) throws UsernameNotFoundException {
    var account =
        this.credentials
            .login(userIdentifier)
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

package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AccountLookup;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.SuccessfulValidation;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

public class RecoveryKeyAuthenticationProvider implements AuthenticationProvider {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(RecoveryKeyAuthenticationProvider.class);

  private final AccountLookup accountLookup;
  private final RecoveryKeyUse recoveryKeyUse;

  public RecoveryKeyAuthenticationProvider(
      AccountLookup accountLookup, RecoveryKeyUse recoveryKeyUse) {
    this.accountLookup = accountLookup;
    this.recoveryKeyUse = recoveryKeyUse;
  }

  @Override
  public Authentication authenticate(Authentication authentication) throws AuthenticationException {
    RecoveryKeyAuthenticationRequestToken request =
        (RecoveryKeyAuthenticationRequestToken) authentication;

    UserId userId =
        find(request.getPrincipal())
            .orElseThrow(() -> new BadCredentialsException("Wrong cid, email or recovery key"));

    var start =
        this.recoveryKeyUse
            .use(userId, RecoveryKey.parse(request.getCredentials()))
            .orElseThrow(() -> new BadCredentialsException("Wrong cid, email or recovery key"));

    LOGGER.info("User {} signed in with their recovery key", userId.value());

    return new SignInSetupAuthenticationToken(
        new SignInSetupAuthentication(start, SignInSetupAuthentication.Reason.RECOVERY_KEY));
  }

  private Optional<UserId> find(String username) {
    if (username == null) {
      return Optional.empty();
    }

    String identifier = username.trim().toLowerCase(Locale.ROOT);
    if (new Email.EmailValidator().validate(identifier) instanceof SuccessfulValidation) {
      return this.accountLookup.findId(new Email(identifier));
    }
    if (new Cid.CidValidator().validate(identifier) instanceof SuccessfulValidation) {
      return this.accountLookup.findId(new Cid(identifier));
    }
    return Optional.empty();
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return RecoveryKeyAuthenticationRequestToken.class.isAssignableFrom(authentication);
  }
}

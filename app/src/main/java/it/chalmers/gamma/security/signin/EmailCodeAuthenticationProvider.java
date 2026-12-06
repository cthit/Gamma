package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.signin.WrongCodeLimit;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.FactorGrantedAuthority;

public class EmailCodeAuthenticationProvider implements AuthenticationProvider {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(EmailCodeAuthenticationProvider.class);

  private final EmailSignInCodes codes;

  public EmailCodeAuthenticationProvider(EmailSignInCodes codes) {
    this.codes = codes;
  }

  @Override
  public Authentication authenticate(Authentication authentication) throws AuthenticationException {
    // Issued at the time verification starts, like the other factors, so that a revocation
    // committed while checking also revokes the factor.
    Instant checkedAt = Instant.now();
    EmailCodeAuthenticationRequestToken request =
        (EmailCodeAuthenticationRequestToken) authentication;

    UserId userId;
    try {
      userId = new UserId(UUID.fromString(request.getName()));
    } catch (IllegalArgumentException e) {
      throw new BadCredentialsException("Not a user");
    }

    SentCode sent = request.sent();
    if (sent == null || sent.isExpired(checkedAt)) {
      throw new EmailCodeExpiredException();
    }

    WrongCodeLimit.Attempt attempt =
        this.codes
            .start(userId)
            .orElseThrow(() -> {
              LOGGER.info("Throttled the email sign-in codes of user {}", userId.value());
              return new TooManyEmailCodesException();
            });

    try (attempt) {
      if (!sent.matches(request.getCredentials())) {
        attempt.wrong();
        throw new BadCredentialsException("Wrong code");
      }
    }

    return UsernamePasswordAuthenticationToken.authenticated(
        request.getName(),
        null,
        List.of(
            FactorGrantedAuthority.withAuthority(SignInFactors.EMAIL).issuedAt(checkedAt).build()));
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return EmailCodeAuthenticationRequestToken.class.isAssignableFrom(authentication);
  }
}

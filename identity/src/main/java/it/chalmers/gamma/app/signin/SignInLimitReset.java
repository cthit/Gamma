package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class SignInLimitReset {
  public record Requested(UserId user) {}

  private final TotpCodeLimit totpCodes;
  private final EmailSignInCodes emailCodes;

  public SignInLimitReset(TotpCodeLimit totpCodes, EmailSignInCodes emailCodes) {
    this.totpCodes = totpCodes;
    this.emailCodes = emailCodes;
  }

  @TransactionalEventListener
  public void reset(Requested request) {
    totpCodes.reset(request.user());
    emailCodes.reset(request.user());
  }
}

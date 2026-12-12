package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.UserId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Limits the wrong authenticator app codes entered for an account per day. */
@Service
public class TotpCodeLimit extends WrongCodeLimit {

  private static final Logger LOGGER = LoggerFactory.getLogger(TotpCodeLimit.class);

  // A guess matches one of the three codes accepted at a time with odds of 3 in a million.
  public static final int MAX_WRONG_CODES_PER_DAY = 10;

  private final ApplicationEventPublisher events;

  public TotpCodeLimit(ThrottlingService throttling, ApplicationEventPublisher events) {
    super(throttling, "totp", MAX_WRONG_CODES_PER_DAY);
    this.events = events;
  }

  @Override
  protected void limitReached(UserId userId) {
    LOGGER.warn("User {} reached the limit of wrong authenticator codes", userId.value());
    this.events.publishEvent(new TotpCodesGuessed(userId));
  }
}

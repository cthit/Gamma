package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.ThrottlingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class TotpCodeLimit extends WrongCodeLimit {

  private static final Logger LOGGER = LoggerFactory.getLogger(TotpCodeLimit.class);

  public static final int MAX_WRONG_CODES_PER_DAY = 10;

  private final SignInNotices notices;

  public TotpCodeLimit(ThrottlingService throttling, SignInNotices notices) {
    super(throttling, "totp", MAX_WRONG_CODES_PER_DAY);
    this.notices = notices;
  }

  @Override
  protected void limitReached(UserId userId) {
    LOGGER.warn("User {} reached the limit of wrong authenticator codes", userId.value());
    this.notices.totpCodesGuessed(userId);
  }
}

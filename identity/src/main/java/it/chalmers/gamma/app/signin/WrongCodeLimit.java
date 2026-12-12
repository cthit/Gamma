package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class WrongCodeLimit {

  private static final Logger LOGGER = LoggerFactory.getLogger(WrongCodeLimit.class);

  private final ThrottlingService throttling;
  private final String prefix;
  private final int maxWrongCodesPerDay;

  protected WrongCodeLimit(ThrottlingService throttling, String prefix, int maxWrongCodesPerDay) {
    this.throttling = throttling;
    this.prefix = prefix;
    this.maxWrongCodesPerDay = maxWrongCodesPerDay;
  }

  public Optional<Attempt> start(UserId userId) {
    long number = this.throttling.count(key(userId));
    if (number > this.maxWrongCodesPerDay) {
      this.throttling.uncount(key(userId));
      return Optional.empty();
    }
    return Optional.of(new Attempt(userId, number));
  }

  public void reset(UserId userId) {
    try {
      this.throttling.reset(key(userId));
    } catch (RuntimeException e) {
      LOGGER.error("Could not reset the {} code limit of user {}", this.prefix, userId.value());
    }
  }

  protected void limitReached(UserId userId) {}

  private String key(UserId userId) {
    return this.prefix + ":" + userId.value();
  }

  public final class Attempt implements AutoCloseable {

    private final UserId userId;
    private final long number;
    private boolean wrong;

    private Attempt(UserId userId, long number) {
      this.userId = userId;
      this.number = number;
    }

    public void wrong() {
      this.wrong = true;
    }

    @Override
    public void close() {
      if (!this.wrong) {
        WrongCodeLimit.this.throttling.uncount(key(this.userId));
      } else if (this.number == WrongCodeLimit.this.maxWrongCodesPerDay) {
        WrongCodeLimit.this.limitReached(this.userId);
      }
    }
  }
}

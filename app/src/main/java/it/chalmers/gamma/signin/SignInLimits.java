package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.DailyCounters;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class SignInLimits {

  enum Answer {
    RIGHT,
    WRONG,
    TOO_MANY
  }

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInLimits.class);
  private static final int PER_DAY = 10;

  private final DailyCounters counters;
  private final SignInNotices notices;

  SignInLimits(DailyCounters counters, SignInNotices notices) {
    this.counters = counters;
    this.notices = notices;
  }

  Answer checkAppCode(UserId user, BooleanSupplier isRight) {
    return countAttemptAndCheck(
        appCodes(user),
        isRight,
        () -> {
          LOGGER.warn("User {} reached the limit of wrong authenticator codes", user.value());
          this.notices.totpCodesGuessed(user);
        });
  }

  Answer checkMailedCode(UserId user, BooleanSupplier isRight) {
    return countAttemptAndCheck(mailedCodes(user), isRight, () -> {});
  }

  private Answer countAttemptAndCheck(
      String counter, BooleanSupplier isRight, Runnable whenLastIsWrong) {
    long number = this.counters.count(counter);
    if (number > PER_DAY) {
      this.counters.uncount(counter);
      LOGGER.info("Refused a sign-in code, since {} is at its limit", counter);
      return Answer.TOO_MANY;
    }
    boolean isWrong = false;
    try {
      isWrong = !isRight.getAsBoolean();
    } finally {
      if (!isWrong) this.counters.uncount(counter);
    }
    if (isWrong && number == PER_DAY) whenLastIsWrong.run();
    return isWrong ? Answer.WRONG : Answer.RIGHT;
  }

  boolean countMail(UserId user) {
    return this.counters.countUpTo(PER_DAY, mails(user));
  }

  void uncountMail(UserId user) {
    this.counters.uncount(mails(user));
  }

  void resetAfterCommit(UserId user) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            resetEachCounter(user, counters::reset);
          }
        });
  }

  static void resetEachCounter(UserId user, Consumer<String> resetCounter) {
    for (String counter : List.of(appCodes(user), mailedCodes(user), mails(user))) {
      try {
        resetCounter.accept(counter);
      } catch (RuntimeException failure) {
        LOGGER.error("Could not reset sign-in counter {}", counter, failure);
      }
    }
  }

  private static String appCodes(UserId user) {
    return "totp:" + user.value();
  }

  private static String mailedCodes(UserId user) {
    return "sign-in-email-code:" + user.value();
  }

  private static String mails(UserId user) {
    return "sign-in-email-mail:" + user.value();
  }
}

package it.chalmers.gamma.registration;

import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_BAD_LINK;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_CONFIRMED;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_STOPPED;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_WRONG_CODE;
import static it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION;
import static it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse.Result.RESULT_RESENT;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse;
import it.chalmers.gamma.rpc.v1.CreateAccountResponse;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.testing.Browser;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Two things that happen to one registration at the same time. */
class RegistrationRacesTest extends RegistrationSteps {

  private static final String WAITING_MAIL = "SELECT 1 FROM g_notification_outbox FOR UPDATE";

  @Test
  void aLinkAskedForWhileTheAccountIsCreatedIsNeverMailed() throws Exception {
    String token = invite("newbie");
    var browser = confirmed(token, EMAIL);

    try (var lock = hold(WAITING_MAIL)) {
      var account = inBackground(() -> create(browser, details(token)));
      lock.awaitWaiter();
      var link = activate("newbie");
      lock.awaitWaiters(2);
      assertThat(count("g_user")).isZero();
      lock.commit();

      assertThat(account.answer().getLocation()).isEqualTo("/login?account-created");
      link.answer();
    }
    assertThat(count("g_user WHERE cid='newbie'")).isEqualTo(1);
    assertThat(count("g_user_activation")).isZero();
    assertThat(count("g_allow_list")).isZero();
    assertThat(undelivered()).isZero();
  }

  @Test
  void anAccountCreatedWhileItsLinkIsReplacedIsRefusedAndTheNewLinkWorks() throws Exception {
    String token = invite("newbie");
    var browser = confirmed(token, EMAIL);

    try (var lock = hold(WAITING_MAIL)) {
      activate("newbie");
      lock.awaitWaiter();
      var account = inBackground(() -> create(browser, details(token)));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(account.answer().hasBadLink()).isTrue();
    }
    assertThat(count("g_user")).isZero();
    assertThat(mailTo(EMAIL)).isEmpty();
    assertThat(open(browser(), mailedToken("newbie@chalmers.se", 1)).hasEmail()).isTrue();
  }

  @Test
  void aFormSentTwiceCreatesOneAccount() throws Exception {
    String token = invite("newbie");
    var browser = confirmed(token, EMAIL);

    try (var lock = hold("SELECT 1 FROM g_allow_list WHERE cid='newbie' FOR UPDATE")) {
      var first = inBackground(() -> create(browser, details(token)));
      var second = inBackground(() -> create(browser, details(token)));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(List.of(first.answer(), second.answer()))
          .extracting(CreateAccountResponse::getResultCase)
          .containsExactlyInAnyOrder(
              CreateAccountResponse.ResultCase.LOCATION, CreateAccountResponse.ResultCase.BAD_LINK);
    }
    assertThat(count("g_user")).isEqualTo(1);
  }

  @Test
  void twoWhoRegisterOneAddressAtOnceGetOneAccount() throws Exception {
    String token = invite("newbie");
    String otherToken = invite("other");
    var newbie = confirmed(token, "First.Last@Example.org");

    CreateAccountResponse first;
    CreateAccountResponse second;
    try (var lock = hold(WAITING_MAIL)) {
      var other = confirmed(otherToken, "first.last@example.ORG");
      var winner = inBackground(() -> create(newbie, details(token)));
      lock.awaitWaiter();
      var loser = inBackground(() -> create(other, details(otherToken)));
      lock.awaitWaiters(2);
      lock.commit();
      first = winner.answer();
      second = loser.answer();
    }

    assertThat(first.getLocation()).isEqualTo("/login?account-created");
    assertThat(second.hasEmailTaken()).isTrue();
    for (String spelling :
        List.of("First.Last@Example.org", "first.last@example.ORG", "FIRST.LAST@example.org")) {
      assertThat(passwordWorks(spelling, PASSWORD)).isTrue();
    }
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("newbie");
    assertThat(db.queryForList("SELECT cid FROM g_allow_list", String.class))
        .containsExactly("other");
    assertThat(undelivered()).isEqualTo(1);
    assertThat(open(browser(), otherToken).hasEmail()).isTrue();
  }

  @Test
  void aCodeIsNotMailedBeforeItsRegistrationIsStored() throws Exception {
    String token = invite("newbie");
    var browser = browser();
    browser.csrf();

    try (var lock = hold("SELECT 1 FROM g_user_activation WHERE cid='newbie' FOR UPDATE")) {
      var start = inBackground(() -> giveEmail(browser, token, EMAIL));
      lock.awaitWaiter();
      assertThat(pending().get("email")).isEqualTo(EMAIL);
      assertThat(undelivered()).isZero();
      lock.commit();
      start.answer();
    }
    assertThat(lastMailTo(EMAIL).code()).isEqualTo(currentCode());
  }

  @Test
  void twoClicksOnResendMailOneCodeThatWorks() throws Exception {
    String token = invite("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));
    assertThat(mailTo(EMAIL)).hasSize(1);

    try (var lock = holdTable("g_user_activation")) {
      var first = inBackground(() -> resend(browser));
      var second = inBackground(() -> resend(browser));
      lock.awaitWaiters(2);
      lock.commit();
      assertThat(List.of(first.answer(), second.answer()))
          .containsExactly(RESULT_RESENT, RESULT_RESENT);
    }

    assertThat(mailTo(EMAIL)).hasSize(2);
    assertThat(redis.opsForValue().get(redis.keys("throttle:*").iterator().next())).isEqualTo("2");
    assertThat(confirm(browser, lastMailTo(EMAIL).code()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void aResendForARegistrationThatIsCancelledMeanwhileMailsNothing() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));
    mailTo(EMAIL);

    ResendRegistrationCodeResponse.Result answer;
    try (var lock = holdTable("g_user_activation")) {
      var again = inBackground(() -> resend(browser));
      lock.awaitWaiter();
      redis.delete(pending().getKey());
      lock.commit();
      answer = again.answer();
    }

    assertThat(answer).isEqualTo(RESULT_NO_REGISTRATION);
    assertThat(pendingRegistrations()).isZero();
    assertThat(mailTo(EMAIL)).hasSize(1);
  }

  @Test
  void anAddressConfirmedWhileAnotherCodeIsAskedForStaysConfirmed() throws Exception {
    String token = invite("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));

    try (var lock = holdTable("g_user_activation")) {
      var again = inBackground(() -> resend(browser));
      lock.awaitWaiter();
      pending().put("emailConfirmed", "true");
      lock.commit();
      assertThat(again.answer()).isEqualTo(RESULT_RESENT);
    }

    assertThat(mailTo(EMAIL)).hasSize(1);
    assertThat(open(browser, token).hasDetails()).isTrue();
  }

  @Test
  void aCodeReplacedWhileItIsConfirmedIsWrong() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);
    String code = currentCode();

    var answer = confirmWhile(browser, code, () -> pending().put("code", not(code)));

    assertThat(answer).isEqualTo(RESULT_WRONG_CODE);
    assertThat(pending().get("emailConfirmed")).isEqualTo("false");
    assertThat(confirm(browser, not(code)).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  /** The old mail stays old when the new code happens to have the same digits. */
  @Test
  void aCodeReplacedByTheSameDigitsWhileItIsConfirmedIsWrongToo() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);
    String later = Long.toString(Instant.now().plusSeconds(1).toEpochMilli());

    var answer = confirmWhile(browser, currentCode(), () -> pending().put("sentAt", later));

    assertThat(answer).isEqualTo(RESULT_WRONG_CODE);
    assertThat(pending().get("emailConfirmed")).isEqualTo("false");
  }

  @Test
  void aRegistrationCancelledWhileItIsConfirmedStaysGone() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);

    var answer = confirmWhile(browser, currentCode(), () -> redis.delete(pending().getKey()));

    assertThat(answer).isEqualTo(RESULT_BAD_LINK);
    assertThat(pendingRegistrations()).isZero();
  }

  @Test
  void theRightCodeSentTwiceIsConfirmedTwice() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);

    var answer =
        confirmWhile(browser, currentCode(), () -> pending().put("emailConfirmed", "true"));

    assertThat(answer).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void guessesSentAtOnceAreCountedOneByOne() {
    String token = invite("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    String wrong = not(currentCode());

    var guesses =
        Stream.generate(() -> inBackground(() -> confirm(browser, wrong).getResult()))
            .limit(30)
            .toList();
    var answers = guesses.stream().map(Background::answer).toList();

    assertThat(Collections.frequency(answers, RESULT_WRONG_CODE)).isEqualTo(10);
    assertThat(answers).contains(RESULT_STOPPED);
    assertThat(pendingRegistrations()).isZero();
    assertThat(open(browser(), token).hasBadLink()).isTrue();
  }

  /**
   * Confirms the address, and changes the registration when Gamma has read it but not yet stored
   * that the address is confirmed. Gamma looks at the link two times, the second time after it read
   * the registration for the last time.
   */
  private ConfirmRegistrationEmailResponse.Result confirmWhile(
      Browser browser, String code, Runnable change) throws Exception {
    try (var firstLook = holdTable("g_user_activation");
        var secondLook = hold("SELECT 1")) {
      var answer = inBackground(() -> confirm(browser, code).getResult());
      firstLook.awaitWaiter();
      var locked =
          inBackground(() -> {
            secondLook.db().execute("LOCK TABLE g_user_activation IN ACCESS EXCLUSIVE MODE");
            return true;
          });
      firstLook.awaitWaiters(2);
      firstLook.commit();
      locked.answer();
      secondLook.awaitWaiter();
      change.run();
      secondLook.commit();
      return answer.answer();
    }
  }
}

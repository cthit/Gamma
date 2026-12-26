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
import it.chalmers.gamma.testing.Background;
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
  void aLinkAskedForWhileTheAccountIsCreatedIsNeverMailed() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    try (var lock = hold(WAITING_MAIL)) {
      var account = lock.next(() -> create(browser, details(token)));
      var link = lock.next(() -> activate("newbie"));
      assertThat(count("g_user")).isZero();
      lock.commit();

      assertThat(account.answer().getLocation()).isEqualTo("/login?account-created");
      link.answer();
    }
    assertThat(count("g_user WHERE cid='newbie'")).isEqualTo(1);
    assertThat(count("g_user_activation")).isZero();
    assertThat(count("g_allow_list")).isZero();
    assertThat(waitingMail()).isZero();
  }

  @Test
  void anAccountCreatedWhileItsLinkIsReplacedIsRefusedAndTheNewLinkWorks() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    try (var lock = hold(WAITING_MAIL)) {
      var link = lock.next(() -> activate("newbie"));
      var account = lock.next(() -> create(browser, details(token)));
      lock.commit();

      assertThat(account.answer().hasBadLink()).isTrue();
      link.answer();
    }
    assertThat(count("g_user")).isZero();
    assertThat(mailTo(EMAIL)).isEmpty();
    assertThat(open(browser(), mailedToken("newbie@chalmers.se")).hasEmail()).isTrue();
  }

  @Test
  void aLinkThatExpiresWhileTheAccountIsCreatedCreatesNone() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    var answer =
        hold("SELECT 1 FROM g_allow_list WHERE cid='newbie' FOR UPDATE")
            .during(
                () -> create(browser, details(token)),
                other ->
                    other.update(
                        "UPDATE g_user_activation SET created_at=now()-interval '15 minutes 1 second'"));

    assertThat(answer.hasBadLink()).isTrue();
    assertThat(count("g_user")).isZero();
    assertThat(count("g_allow_list")).isEqualTo(1);
  }

  @Test
  void aFormSentTwiceCreatesOneAccount() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    var calls =
        hold("SELECT 1 FROM g_allow_list WHERE cid='newbie' FOR UPDATE")
            .inOrder(() -> create(browser, details(token)), () -> create(browser, details(token)));

    assertThat(calls)
        .extracting(call -> call.answer().getResultCase())
        .containsExactlyInAnyOrder(
            CreateAccountResponse.ResultCase.LOCATION, CreateAccountResponse.ResultCase.BAD_LINK);
    assertThat(count("g_user")).isEqualTo(1);
  }

  @Test
  void twoWhoRegisterOneAddressAtOnceGetOneAccount() {
    String token = given.activationLink("newbie");
    String otherToken = given.activationLink("other");
    var newbie = confirmed(token, "First.Last@Example.org");
    var other = confirmed(otherToken, "first.last@example.ORG");

    var answers =
        hold(WAITING_MAIL)
            .inOrder(
                () -> create(newbie, details(token)), () -> create(other, details(otherToken)));

    assertThat(answers.getFirst().answer().getLocation()).isEqualTo("/login?account-created");
    assertThat(answers.getLast().answer().hasEmailTaken()).isTrue();
    for (String spelling :
        List.of("First.Last@Example.org", "first.last@example.ORG", "FIRST.LAST@example.org")) {
      assertThat(passwordWorks(spelling, PASSWORD)).isTrue();
    }
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("newbie");
    assertThat(db.queryForList("SELECT cid FROM g_allow_list", String.class))
        .containsExactly("other");
    assertThat(waitingMail()).isEqualTo(1);
    assertThat(open(browser(), otherToken).hasEmail()).isTrue();
  }

  @Test
  void aCodeIsNotMailedBeforeItsRegistrationIsStored() {
    String token = given.activationLink("newbie");
    var browser = browser();
    browser.csrf();

    hold("SELECT 1 FROM g_user_activation WHERE cid='newbie' FOR UPDATE")
        .during(
            () -> giveEmail(browser, token, EMAIL),
            other -> {
              assertThat(pending().get("email")).isEqualTo(EMAIL);
              assertThat(waitingMail()).isZero();
            });
    assertThat(lastMailTo(EMAIL).code()).isEqualTo(currentCode());
  }

  @Test
  void twoClicksOnResendMailOneCodeThatWorks() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));
    assertThat(mailTo(EMAIL)).hasSize(1);

    var calls =
        holdTable("g_user_activation").inOrder(() -> resend(browser), () -> resend(browser));

    assertThat(calls).extracting(Background::answer).containsExactly(RESULT_RESENT, RESULT_RESENT);

    assertThat(mailTo(EMAIL)).hasSize(2);
    assertThat(redis.opsForValue().get(redis.keys("throttle:*").iterator().next())).isEqualTo("2");
    assertThat(confirm(browser, lastMailTo(EMAIL).code()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void aResendForARegistrationThatIsCancelledMeanwhileMailsNothing() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));
    mailTo(EMAIL);

    var answer =
        holdTable("g_user_activation")
            .during(() -> resend(browser), other -> redis.delete(pending().getKey()));

    assertThat(answer).isEqualTo(RESULT_NO_REGISTRATION);
    assertThat(pendingRegistrations()).isZero();
    assertThat(mailTo(EMAIL)).hasSize(1);
  }

  @Test
  void anAddressConfirmedWhileAnotherCodeIsAskedForStaysConfirmed() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));
    assertThat(mailTo(EMAIL)).hasSize(1);

    var again =
        holdTable("g_user_activation")
            .during(() -> resend(browser), other -> pending().put("emailConfirmed", "true"));

    assertThat(again).isEqualTo(RESULT_RESENT);

    assertThat(mailTo(EMAIL)).hasSize(1);
    assertThat(open(browser, token).hasDetails()).isTrue();
  }

  @Test
  void aCodeReplacedWhileItIsConfirmedIsWrong() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    String code = currentCode();

    var answer =
        confirmWhilePendingCodeChanges(browser, code, () -> pending().put("code", not(code)));

    assertThat(answer).isEqualTo(RESULT_WRONG_CODE);
    assertThat(pending().get("emailConfirmed")).isEqualTo("false");
    assertThat(confirm(browser, not(code)).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  /** The old mail stays old when the new code happens to have the same digits. */
  @Test
  void aCodeReplacedByTheSameDigitsWhileItIsConfirmedIsWrongToo() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    String later = Long.toString(Instant.now().plusSeconds(1).toEpochMilli());

    var answer =
        confirmWhilePendingCodeChanges(
            browser, currentCode(), () -> pending().put("sentAt", later));

    assertThat(answer).isEqualTo(RESULT_WRONG_CODE);
    assertThat(pending().get("emailConfirmed")).isEqualTo("false");
  }

  @Test
  void aRegistrationCancelledWhileItIsConfirmedStaysGone() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);

    var answer =
        confirmWhilePendingCodeChanges(
            browser, currentCode(), () -> redis.delete(pending().getKey()));

    assertThat(answer).isEqualTo(RESULT_BAD_LINK);
    assertThat(pendingRegistrations()).isZero();
  }

  @Test
  void theRightCodeSentTwiceIsConfirmedTwice() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);

    var answer =
        confirmWhilePendingCodeChanges(
            browser, currentCode(), () -> pending().put("emailConfirmed", "true"));

    assertThat(answer).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void guessesSentAtOnceAreCountedOneByOne() {
    String token = given.activationLink("newbie");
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
  private ConfirmRegistrationEmailResponse.Result confirmWhilePendingCodeChanges(
      Browser browser, String code, Runnable change) {
    try (var initialLinkCheck = holdTable("g_user_activation");
        var linkCheckAfterReadingCode = hold("SELECT 1")) {
      var answer = initialLinkCheck.next(() -> confirm(browser, code).getResult());
      var locked =
          initialLinkCheck.next(() ->
              linkCheckAfterReadingCode
                  .db()
                  .execute("LOCK TABLE g_user_activation IN ACCESS EXCLUSIVE MODE"));
      initialLinkCheck.commit();
      locked.answer();
      linkCheckAfterReadingCode.awaitWaiter();
      change.run();
      linkCheckAfterReadingCode.commit();
      return answer.answer();
    }
  }
}

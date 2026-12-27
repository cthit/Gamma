package it.chalmers.gamma.registration;

import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_CONFIRMED;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_NO_REGISTRATION;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_WRONG_CODE;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.CancelRegistrationRequest;
import it.chalmers.gamma.rpc.v1.GetRegistrationRequest;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.testing.Browser;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RegistrationEmailTest extends RegistrationSteps {

  @Test
  void aCodeIsMailedToTheTypedAddress() {
    var browser = browser();

    var answer = giveEmail(browser, given.activationLink("newbie"), "New.Person@Example.org");

    assertThat(answer.getBadLink()).isFalse();
    var mail = lastMailTo("New.Person@Example.org");
    assertThat(mail.subject()).isEqualTo("Confirm your email for the IT division of Chalmers");
    assertThat(mail.code()).matches("\\d{6}");
    assertThat(mail.body())
        .isEqualTo(
            """
            Use this code to confirm your email and finish creating your account:

            %s

            The code is valid for 10 minutes. Never share it with anyone.

            If you didn't create an account, someone typed your email by mistake and you can ignore this email.
            """
                .formatted(mail.code()));
    assertThat(count("g_user")).isZero();
  }

  @Test
  void onlyTheBrowserThatGaveTheAddressSeesIt() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    var other = browser();

    assertThat(confirmationStep(browser).getEmail()).isEqualTo(EMAIL);
    assertThat(confirmationStep(browser).getToken()).isEqualTo(token);
    assertThat(open(browser, token).getLocation()).isEqualTo("/register/confirm-email");
    assertThat(openToChangeEmail(browser, token)).isEqualTo(EMAIL);

    assertThat(confirmationStep(other).getLocation()).isEqualTo("/activate-cid");
    assertThat(confirmationStep(other).getEmail()).isEmpty();
    assertThat(open(other, token).getEmail().getEmail()).isEmpty();
    assertThat(openToChangeEmail(other, token)).isEmpty();
  }

  @Test
  void confirmingOneLinkLeavesAnotherForTheSameAddressWaitingForItsCode() {
    String firstLink = given.activationLink("first");
    String secondLink = given.activationLink("second");
    var firstBrowser = browser();
    giveEmail(firstBrowser, firstLink, EMAIL);
    String firstCode = currentCode();

    var secondBrowser = confirmed(secondLink, EMAIL);

    assertThat(open(secondBrowser, secondLink).hasDetails()).isTrue();
    assertThat(open(firstBrowser, firstLink).getLocation()).isEqualTo("/register/confirm-email");
    assertThat(confirm(firstBrowser, firstCode).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void anotherLinkInTheSameBrowserStartsWithItsOwnAddress() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    String other = given.activationLink("other");

    var step = open(browser, other);

    assertThat(step.hasEmail()).isTrue();
    assertThat(step.getEmail().getEmail()).isEmpty();
    assertThat(open(browser, token).hasDetails()).isTrue();
  }

  @Test
  void anUnknownLinkIsBad() {
    assertThat(open(browser(), "unknown").hasBadLink()).isTrue();
    assertThat(open(browser(), "").hasBadLink()).isTrue();
    assertThat(giveEmail(browser(), "unknown", EMAIL).getBadLink()).isTrue();
    assertThat(giveEmail(browser(), "", EMAIL).getBadLink()).isTrue();
    assertThat(waitingMail()).isZero();
  }

  @Test
  void anInvalidAddressIsAnErrorOfItsField() {
    String token = given.activationLink("newbie");

    var refused = refused(() -> giveEmail(browser(), token, "nope"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnlyKeys("email")
        .containsEntry("email", "Does not look like a valid email");
    assertThat(pendingRegistrations()).isZero();
    assertThat(waitingMail()).isZero();
  }

  @Test
  void anAddressWithAnAccountIsRefusedWithoutSayingWhyAndWithoutMail() {
    given.lockedMember("alice");
    String token = given.activationLink("newbie");

    var refused = refused(() -> giveEmail(browser(), token, "ALICE@Example.org"));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "Please double check what you have entered. Contact IT support if the problem persists.");
    assertThat(pendingRegistrations()).isZero();
    assertThat(waitingMail()).isZero();
  }

  @Test
  void theAddressIsKeptAndItsCodeIsMailedNoLongerThanTheLinkWorks() {
    String token = given.activationLink("newbie");
    db.update("UPDATE g_user_activation SET created_at=now()-interval '12 minutes 5 seconds'");

    giveEmail(browser(), token, EMAIL);

    var left = Duration.ofMinutes(2).plusSeconds(55);
    assertThat(redis.getExpire(pending().getKey())).isBetween(150L, left.toSeconds());
    assertThat(Instant.ofEpochMilli(Long.parseLong(pending().get("expiresAt"))))
        .isBetween(Instant.now().plus(Duration.ofSeconds(150)), Instant.now().plus(left));
    assertThat(mailStopsAfterSeconds()).isBetween(150.0, 175.0);
    assertThat(lastMailTo(EMAIL).body()).contains("The code is valid for 3 minutes. Never");
  }

  @Test
  void theLastMinuteIsOneMinute() {
    String token = given.activationLink("newbie");
    db.update("UPDATE g_user_activation SET created_at=now()-interval '14 minutes 20 seconds'");

    giveEmail(browser(), token, EMAIL);

    assertThat(lastMailTo(EMAIL).body()).contains("The code is valid for 1 minute. Never");
  }

  @Test
  void anotherAddressReplacesTheFirstOne() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, "typo@example.org");
    pending().put("code", "abcdef");

    giveEmail(browser, token, EMAIL);

    assertThat(pending().get("email")).isEqualTo(EMAIL);
    assertThat(confirmationStep(browser).getEmail()).isEqualTo(EMAIL);
    assertThat(confirm(browser, "abcdef").getResult()).isEqualTo(RESULT_WRONG_CODE);
    assertThat(mailTo("typo@example.org")).isEmpty();
    assertThat(confirm(browser, lastMailTo(EMAIL).code()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void anotherAddressHasToBeConfirmedToo() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, "typo@example.org");
    assertThat(openToChangeEmail(browser, token)).isEqualTo("typo@example.org");

    giveEmail(browser, token, EMAIL);

    assertThat(open(browser, token).getLocation()).isEqualTo("/register/confirm-email");
    assertThat(create(browser, details(token)).getLocation()).isEqualTo("/register/confirm-email");
    assertThat(count("g_user")).isZero();
  }

  @Test
  void anAddressThatIsRefusedLeavesTheFirstOne() {
    given.member("alice");
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    refused(() -> giveEmail(browser, token, "alice@example.org"));

    assertThat(open(browser, token).getDetails().getEmail()).isEqualTo(EMAIL);
  }

  @Test
  void aBrowserWithoutARegistrationIsSentToTheStart() {
    var browser = browser();

    var answer = confirm(browser, "123456");

    assertThat(answer.getResult()).isEqualTo(RESULT_NO_REGISTRATION);
    assertThat(answer.getLocation()).isEqualTo("/activate-cid");
    assertThat(resend(browser))
        .isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION);
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
  }

  @Test
  void cancellingForgetsTheAddressEndsTheLinkAndWithdrawsUndeliveredMail() {
    String token = inviteWithUndeliveredMail("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    assertThat(waitingMail()).isEqualTo(2);

    cancel(browser);

    assertThat(pendingRegistrations()).isZero();
    assertThat(waitingMail()).isZero();
    assertThat(open(browser(), token).hasBadLink()).isTrue();
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    assertThat(count("g_allow_list WHERE cid='newbie'")).isEqualTo(1);
  }

  @Test
  void someoneWhoCancelledIsMailedACodeForTheirNextLink() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, "typo@example.org");
    cancel(browser);

    activate("newbie");
    giveEmail(browser, mailedToken("newbie@chalmers.se"), EMAIL);

    assertThat(mailTo("typo@example.org")).isEmpty();
    assertThat(mailTo(EMAIL)).hasSize(1);
  }

  @Test
  void cancellingInABrowserThatDidNotRegisterLeavesTheLink() {
    String token = given.activationLink("newbie");
    giveEmail(browser(), token, EMAIL);

    cancel(browser());

    assertThat(pendingRegistrations()).isEqualTo(1);
    assertThat(open(browser(), token).hasEmail()).isTrue();
  }

  @Test
  void cancellingAfterTheLinkExpiredStillForgetsTheAddress() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    linkExpires();

    cancel(browser);

    assertThat(pendingRegistrations()).isZero();
  }

  @Test
  void lookingAtARegistrationWhoseLinkExpiredChangesNothingButTheNextStepForgetsIt() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    linkExpires();

    assertThat(open(browser, token).hasBadLink()).isTrue();
    assertThat(pendingRegistrations()).isEqualTo(1);
    assertThat(waitingMail()).isEqualTo(1);

    assertThat(resend(browser))
        .isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION);
    assertThat(pendingRegistrations()).isZero();
  }

  @Test
  void anExpiredRegistrationIsGoneEvenIfRedisStillHasIt() {
    var browser = confirmed(given.activationLink("newbie"), EMAIL);
    pending().put("expiresAt", Long.toString(Instant.now().toEpochMilli()));

    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    assertThat(pendingRegistrations()).isZero();
  }

  @Test
  void aRegistrationThatCannotBeReadIsForgotten() {
    var browser = confirmed(given.activationLink("newbie"), EMAIL);
    pending().delete("sentAt");

    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    assertThat(pendingRegistrations()).isZero();
  }

  private void linkExpires() {
    db.update("UPDATE g_user_activation SET created_at=now()-interval '16 minutes'");
  }

  private double mailStopsAfterSeconds() {
    return db.queryForObject(
        "SELECT extract(epoch FROM expires_at-now()) FROM g_notification_outbox", Double.class);
  }

  private static String openToChangeEmail(Browser browser, String token) {
    return registration(browser)
        .getRegistration(
            GetRegistrationRequest.newBuilder().setToken(token).setChangeEmail(true).build())
        .getEmail()
        .getEmail();
  }

  private static void cancel(Browser browser) {
    registration(browser).cancelRegistration(CancelRegistrationRequest.getDefaultInstance());
  }
}

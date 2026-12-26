package it.chalmers.gamma.registration;

import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_CONFIRMED;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_EXPIRED;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_NO_REGISTRATION;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_STOPPED;
import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_WRONG_CODE;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.testing.Browser;
import java.time.Duration;
import java.time.Year;
import org.junit.jupiter.api.Test;

/** The codes that are mailed to confirm the address of a new account. */
class RegistrationCodeTest extends RegistrationSteps {

  @Test
  void theRightCodeOpensTheLastForm() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    String code = lastMailTo(EMAIL).code();

    var confirmed = confirm(browser, code.substring(0, 3) + " " + code.substring(3) + " ");

    assertThat(confirmed.getResult()).isEqualTo(RESULT_CONFIRMED);
    assertThat(confirmed.getLocation()).isEqualTo("/register?token=" + token);
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/register?token=" + token);
    var form = open(browser, token).getDetails();
    assertThat(form.getEmail()).isEqualTo(EMAIL);
    assertThat(form.getCurrentYear()).isEqualTo(Year.now().getValue());
    assertThat(form.getTrustedDays()).isEqualTo(30);
    assertThat(open(browser(), token).hasEmail()).isTrue();
  }

  @Test
  void anAddressThatIsConfirmedStaysConfirmedAndGetsNoMoreCodes() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    assertThat(resend(browser)).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_RESENT);
    codeWasSentAgo(Duration.ofMinutes(20));
    assertThat(confirm(browser, "anything").getResult()).isEqualTo(RESULT_CONFIRMED);
    assertThat(resend(browser)).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_RESENT);

    assertThat(mailTo(EMAIL)).hasSize(1);
    assertThat(open(browser, token).hasDetails()).isTrue();
  }

  @Test
  void aWrongCodeConfirmsNothing() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);

    var answer = confirm(browser, not(currentCode()));

    assertThat(answer.getResult()).isEqualTo(RESULT_WRONG_CODE);
    assertThat(answer.getLocation()).isEmpty();
    assertThat(confirm(browser, "").getResult()).isEqualTo(RESULT_WRONG_CODE);
    assertThat(open(browser, token).getLocation()).isEqualTo("/register/confirm-email");
  }

  @Test
  void aCodeWorksForTenMinutesAndAnOldOneIsNotCountedAsAGuess() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    codeWasSentAgo(Duration.ofMinutes(10));
    String code = currentCode();

    for (int i = 0; i < 12; i++) {
      assertThat(confirm(browser, code).getResult()).isEqualTo(RESULT_EXPIRED);
    }

    assertThat(resend(browser)).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_RESENT);
    assertThat(confirm(browser, currentCode()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void anotherCodeCanBeAskedForAfterThirtySeconds() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    codeWasSentAgo(Duration.ofSeconds(25));
    assertThat(resend(browser)).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_WAIT);
    assertThat(mailTo(EMAIL)).hasSize(1);

    codeWasSentAgo(Duration.ofSeconds(30));
    assertThat(resend(browser)).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_RESENT);

    assertThat(mailTo(EMAIL)).hasSize(2);
  }

  @Test
  void aNewCodeReplacesTheOldOneAndItsUndeliveredMail() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    pending().put("code", "abcdef");
    codeWasSentAgo(Duration.ofMinutes(1));

    resend(browser);

    var mail = mailTo(EMAIL);
    assertThat(mail).hasSize(1);
    assertThat(confirm(browser, "abcdef").getResult()).isEqualTo(RESULT_WRONG_CODE);
    assertThat(confirm(browser, mail.getFirst().code()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void aLinkMailsFiveCodesHoweverManyAddressesAreTyped() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, "typo@example.org");
    giveEmail(browser, token, EMAIL);
    for (int i = 0; i < 3; i++) {
      codeWasSentAgo(Duration.ofMinutes(1));
      assertThat(resend(browser)).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_RESENT);
    }
    codeWasSentAgo(Duration.ofMinutes(1));

    assertThat(resend(browser))
        .isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_TOO_MANY_SENT);
    refused(() -> giveEmail(browser, token, "other@example.org"));
    var refused = refused(() -> giveEmail(browser(), token, "other@example.org"));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "No more codes can be mailed for this registration link. Request a new registration link to try again, or contact IT support for help.");
    assertThat(mailTo("other@example.org")).isEmpty();
    assertThat(confirm(browser, lastMailTo(EMAIL).code()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void tenWrongCodesEndTheLinkEvenForTheRightCode() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    for (int i = 0; i < 5; i++) guessWrong(browser);
    giveEmail(browser, token, "other@example.org");
    for (int i = 0; i < 5; i++) guessWrong(browser);

    var answer = confirm(browser, currentCode());

    assertThat(answer.getResult()).isEqualTo(RESULT_STOPPED);
    assertThat(pendingRegistrations()).isZero();
    assertThat(waitingMail()).isZero();
    assertThat(open(browser(), token).hasBadLink()).isTrue();
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
  }

  @Test
  void theLinkMayHaveRightCodesAfterNineWrongOnes() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, "typo@example.org");
    for (int i = 0; i < 9; i++) guessWrong(browser);

    assertThat(confirm(browser, currentCode()).getResult()).isEqualTo(RESULT_CONFIRMED);
    giveEmail(browser, token, EMAIL);
    assertThat(confirm(browser, currentCode()).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  @Test
  void theCodeOfAnExpiredLinkConfirmsNothing() {
    var browser = browser();
    giveEmail(browser, given.activationLink("newbie"), EMAIL);
    String code = currentCode();
    db.update("UPDATE g_user_activation SET created_at=now()-interval '16 minutes'");

    var answer = confirm(browser, code);

    assertThat(answer.getResult()).isEqualTo(RESULT_NO_REGISTRATION);
    assertThat(answer.getLocation()).isEqualTo("/activate-cid");
  }

  private void guessWrong(Browser browser) {
    assertThat(confirm(browser, not(currentCode())).getResult()).isEqualTo(RESULT_WRONG_CODE);
  }
}

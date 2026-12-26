package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ActivateCidTest extends RegistrationSteps {

  @Test
  void anAllowedCidGetsALinkAtItsStudentAddress() {
    given.allowed("newbie");

    activate("newbie");
    String token = mailedToken("newbie@chalmers.se");

    var mail = lastMailTo("newbie@chalmers.se");
    assertThat(token).matches("[A-Za-z0-9]{72}");
    assertThat(mail.from()).isEqualTo("no-reply@chalmers.it");
    assertThat(mail.subject()).isEqualTo("Gamma activation url");
    assertThat(mail.body())
        .isEqualTo(
            """
            Follow the link to finish up creating your account.
            The link is valid for 15 minutes.
            %s/register?token=%s
            """
                .formatted(Browser.ORIGIN, token));
    assertThat(open(browser(), token).getEmail().getEmail()).isEmpty();
    assertThat(db.queryForObject("SELECT token FROM g_user_activation", String.class))
        .doesNotContain(token);
  }

  /** So nobody learns who is on the list or has an account. */
  @Test
  void aCidThatMayNotRegisterGetsTheSameSlowAnswerAndNoMail() {
    given.allowed("newbie");
    given.member("alice");

    var answers =
        Stream.of("newbie", "alice", "stranger").map(cid -> timeOf(() -> activate(cid))).toList();

    assertThat(answers)
        .allSatisfy(time -> assertThat(time).isGreaterThanOrEqualTo(SHORTEST_SECRET_ANSWER));
    assertThat(mailTo("newbie@chalmers.se")).hasSize(1);
    assertThat(mailTo("alice@chalmers.se")).isEmpty();
    assertThat(mailTo("alice@example.org")).isEmpty();
    assertThat(mailTo("stranger@chalmers.se")).isEmpty();
    assertThat(redis.opsForValue().get(redis.keys("throttle:email:*").iterator().next()))
        .as("Mails that this address has caused today")
        .isEqualTo("1");
    assertThat(redis.hasKey("throttle:stranger-activation")).isTrue();
  }

  @Test
  void anInvalidCidIsAnErrorOfItsField() {
    var refused = refused(() -> activate("x1"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnlyKeys("cid")
        .containsEntry(
            "cid", "Cid length must be between 4 and 12, and only have letters between a - z");
    assertThat(redis.keys("throttle:*")).isEmpty();
  }

  @Test
  void aNewLinkReplacesTheOldOne() {
    given.allowed("newbie");
    activate("newbie");
    String old = mailedToken("newbie@chalmers.se");

    activate("newbie");
    String next = mailedToken("newbie@chalmers.se");

    assertThat(open(browser(), old).hasBadLink()).isTrue();
    assertThat(giveEmail(browser(), old, EMAIL).getBadLink()).isTrue();
    assertThat(open(browser(), next).hasEmail()).isTrue();
  }

  @Test
  void onlyTheNewestLinkIsMailedWhenTheMailServerWasDown() {
    given.allowed("newbie");
    activate("newbie");
    activate("newbie");

    var mail = mailTo("newbie@chalmers.se");

    assertThat(mail).hasSize(1);
    assertThat(open(browser(), mail.getFirst().find("token=(\\w+)")).hasEmail()).isTrue();
  }

  @Test
  void aNewLinkEndsARegistrationWithTheOldOneAndWithdrawsItsUndeliveredCode() {
    String old = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, old, EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));

    activate("newbie");

    assertThat(mailTo(EMAIL)).isEmpty();
    assertThat(mailTo("newbie@chalmers.se")).hasSize(1);
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    assertThat(resend(browser))
        .isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION);
    assertThat(waitingMail()).isZero();
  }

  @Test
  void aCidGetsThreeLinksADayAndTheLastOneKeepsWorking() {
    given.allowed("newbie");
    activate("newbie");
    mailedToken("newbie@chalmers.se");
    activate("newbie");
    mailedToken("newbie@chalmers.se");
    activate("newbie");
    String last = mailedToken("newbie@chalmers.se");

    activate("newbie");

    assertThat(mailTo("newbie@chalmers.se")).hasSize(3);
    assertThat(open(browser(), last).hasEmail()).isTrue();
  }

  @Test
  void oneAddressCausesFiveMailsWithLinksADayOfAnyKind() {
    var alice = given.member("alice");
    var cids = List.of("newbie", "second", "third");
    cids.forEach(given::allowed);
    cids.forEach(this::activate);
    forgotPassword("alice");
    assertThat(waitingMail()).isEqualTo(4);
    changeEmail(signIn(alice), "alice.new@example.org");
    assertThat(waitingMail()).isEqualTo(5);
    given.allowed("sixth");

    activate("sixth");
    forgotPassword(given.member("bruno").email());
    var refused = refused(() -> changeEmail(signIn(given.member("cecil")), "cecil@example.net"));

    assertThat(refused.fields())
        .containsEntry("newEmail", "Too many email change requests, please try again tomorrow");
    assertThat(waitingMail()).isEqualTo(5);
    assertThat(count("g_user_activation WHERE cid='sixth'")).isZero();
    assertThat(count("g_password_reset")).isEqualTo(1);
    assertThat(count("g_email_change")).isEqualTo(1);
  }

  @Test
  void aLinkWorksForFifteenMinutes() {
    String expired = given.activationLink("newbie");
    String live = given.activationLink("second");
    db.update("UPDATE g_user_activation SET created_at=now()-interval '14 minutes 30 seconds'");
    linkIsTooOld("newbie");

    assertThat(open(browser(), live).hasEmail()).isTrue();
    assertThat(open(browser(), expired).hasBadLink()).isTrue();
    assertThat(giveEmail(browser(), expired, EMAIL).getBadLink()).isTrue();
    activate("newbie");
    assertThat(open(browser(), mailedToken("newbie@chalmers.se")).hasEmail()).isTrue();
    linkIsTooOld("newbie");

    jobs.removeExpiredLinks();
    jobs.removeExpiredLinks();
    assertThat(db.queryForList("SELECT cid FROM g_user_activation", String.class))
        .containsExactly("second");
    assertThat(open(browser(), live).hasEmail()).isTrue();
  }

  @Test
  void aLinkThatCouldNotBeMailedForTenMinutesIsNotMailed() {
    mailServer.breakDown();
    inviteWithUndeliveredMail("newbie");
    var expiry =
        db.queryForObject(
            "SELECT extract(epoch FROM expires_at-now()) FROM g_notification_outbox", Double.class);
    assertThat(expiry).isBetween(570.0, 600.0);
    jobs.deliverMail();
    db.update(
        "UPDATE g_notification_outbox SET retry_after=now(), expires_at=expires_at-interval '10 minutes'");
    mailServer.repair();

    assertThat(mailTo("newbie@chalmers.se")).isEmpty();
    jobs.forgetExpiredMail();
    assertThat(count("g_notification_outbox")).isZero();
  }

  private void linkIsTooOld(String cid) {
    db.update(
        "UPDATE g_user_activation SET created_at=now()-interval '15 minutes 1 second' WHERE cid=?",
        cid);
  }

  private static void changeEmail(Browser browser, String email) {
    browser
        .rpc(MeServiceRpc.class)
        .requestEmailChange(
            RequestEmailChangeRequest.newBuilder()
                .setNewEmail(email)
                .setCurrentPassword(Given.PASSWORD)
                .build());
  }
}

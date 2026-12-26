package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ActivationCode;
import it.chalmers.gamma.rpc.v1.ActivationCodeServiceRpc;
import it.chalmers.gamma.rpc.v1.ListActivationCodesRequest;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.testing.Browser;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ActivationCodesTest extends RegistrationSteps {

  @Test
  void adminsSeeWhoHasACodeAndSinceWhen() {
    invite("newbie");
    db.update("UPDATE g_user_activation SET created_at='2026-01-02 03:04:05.678'");

    assertThat(codes(adminBrowser()))
        .containsExactly(
            ActivationCode.newBuilder()
                .setCid("newbie")
                .setCreatedAt("2026-01-02T03:04:05.678Z")
                .build());
  }

  @Test
  void deletingACodeEndsItsLinkAndWithdrawsItsUndeliveredMail() {
    String token = inviteWithUndeliveredMail("newbie");
    String other = inviteWithUndeliveredMail("other");
    var newbie = browser();
    giveEmail(newbie, token, EMAIL);
    assertThat(undelivered()).isEqualTo(3);
    var admin = adminBrowser();

    deleteActivation(admin, "newbie");

    assertThat(codes(admin)).extracting(ActivationCode::getCid).containsExactly("other");
    assertThat(open(browser(), token).hasBadLink()).isTrue();
    assertThat(confirmationStep(newbie).getLocation()).isEqualTo("/activate-cid");
    assertThat(open(browser(), other).hasEmail()).isTrue();
    assertThat(mailTo(EMAIL)).isEmpty();
    assertThat(mailTo("newbie@chalmers.se")).isEmpty();
    assertThat(mailTo("other@chalmers.se")).hasSize(1);
    assertThat(count("g_allow_list WHERE cid='newbie'")).isEqualTo(1);
  }

  @Test
  void deletingACodeThatDoesNotExistIsNoErrorUnlessTheCidIsInvalid() {
    var admin = adminBrowser();
    invite("newbie");

    deleteActivation(admin, "stranger");
    var refused = refused(() -> deleteActivation(admin, "Not a cid!"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("There is no activation code for this cid.");
    assertThat(codes(admin)).hasSize(1);
  }

  @Test
  void aCodeDeletedWhileARegistrationIsStartedEndsItWithoutMail() throws Exception {
    String token = invite("newbie");
    var browser = browser();
    browser.csrf();

    try (var lock = hold("SELECT 1 FROM g_user_activation WHERE cid='newbie' FOR UPDATE")) {
      var start = inBackground(() -> giveEmail(browser, token, EMAIL));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user_activation WHERE cid='newbie'");
      lock.commit();

      assertThat(start.answer().getBadLink()).isTrue();
    }
    assertThat(pendingRegistrations()).isZero();
    assertThat(undelivered()).isZero();
  }

  @Test
  void aCodeDeletedWhileAnotherCodeIsMailedEndsTheRegistrationWithoutMail() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);
    assertThat(mailTo(EMAIL)).hasSize(1);
    codeWasSentAgo(Duration.ofMinutes(1));

    try (var lock = hold("SELECT 1 FROM g_user_activation WHERE cid='newbie' FOR UPDATE")) {
      var again = inBackground(() -> resend(browser));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user_activation WHERE cid='newbie'");
      lock.commit();

      assertThat(again.answer())
          .isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION);
    }
    assertThat(pendingRegistrations()).isZero();
    assertThat(mailTo(EMAIL)).hasSize(1);
  }

  @Test
  void deletingACodeWaitsForTheMailThatIsBeingQueuedAndWithdrawsItToo() throws Exception {
    var browser = browser();
    giveEmail(browser, invite("newbie"), EMAIL);
    codeWasSentAgo(Duration.ofMinutes(1));
    var admin = adminBrowser();
    admin.csrf();
    var queued = db.queryForMap("SELECT challenge_id,expires_at FROM g_notification_outbox");
    db.update("DELETE FROM g_notification_outbox");

    try (var lock = hold("SELECT 1")) {
      lock.db()
          .update(
              """
              INSERT INTO g_notification_outbox(delivery_id,challenge_id,expires_at)
              VALUES(gen_random_uuid(),?,?)
              """,
              queued.get("challenge_id"),
              queued.get("expires_at"));
      var again = inBackground(() -> resend(browser));
      lock.awaitWaiter();
      var deletion =
          inBackground(() -> {
            deleteActivation(admin, "newbie");
            return true;
          });
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(again.answer()).isEqualTo(ResendRegistrationCodeResponse.Result.RESULT_RESENT);
      deletion.answer();
    }
    assertThat(codes(admin)).isEmpty();
    assertThat(undelivered()).isZero();
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
  }

  private static List<ActivationCode> codes(Browser admin) {
    return admin
        .rpc(ActivationCodeServiceRpc.class)
        .listActivationCodes(ListActivationCodesRequest.getDefaultInstance())
        .getActivationCodesList();
  }
}

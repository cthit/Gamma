package it.chalmers.gamma.mail;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.ChangePasswordRequest;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Of the codes and links that somebody asks for, only the one that still works is sent. */
class LatestMailTest extends GammaTest {

  private static final String OLD = "old@example.org";
  private static final String NEW = "new@example.org";

  private Queue queue;

  @BeforeEach
  void queue() {
    queue = new Queue(db, jobs);
  }

  @Test
  void aNewLinkReplacesOneThatWasNotSentYet() {
    var alice = signIn(given.member("alice"));

    changeEmail(alice, OLD);
    changeEmail(alice, NEW);

    assertThat(mailTo(NEW)).hasSize(1);
    assertThat(mailTo(OLD)).isEmpty();
  }

  @Test
  void aNewLinkIsSentAtOnceEvenIfTheOldOneFailedManyTimes() {
    var alice = signIn(given.member("alice"));
    changeEmail(alice, OLD);
    db.update(
        "UPDATE g_notification_outbox SET attempts=9,retry_after=now()+INTERVAL '15 minutes'");

    changeEmail(alice, NEW);

    assertThat(queue.attempts()).isZero();
    assertThat(mailTo(NEW)).hasSize(1);
  }

  @Test
  void aNewLinkIsSentAlthoughTheOldOneWasOnItsWay() {
    var alice = signIn(given.member("alice"));
    changeEmail(alice, OLD);

    try (var postman = new Postman()) {
      postman.answers(request -> {
        if (request.to().equals(OLD)) changeEmail(alice, NEW);
        return Postman.DELIVER;
      });
      jobs.deliverMail();

      assertThat(postman.receivers()).containsExactly(OLD, NEW);
    }
    assertThat(queue.waiting()).isZero();
  }

  @Test
  void theOldLinkIsNotTriedAgainWhenANewOneTookItsPlace() {
    var alice = signIn(given.member("alice"));
    changeEmail(alice, OLD);

    try (var postman = new Postman()) {
      postman.answers(request -> {
        if (!request.to().equals(OLD)) return Postman.DELIVER;
        changeEmail(alice, NEW);
        return 503;
      });
      jobs.deliverMail();
      queue.waitForNextAttempt();
      jobs.deliverMail();

      assertThat(postman.receivers()).containsExactly(OLD, NEW);
    }
  }

  @Test
  void theOldLinkIsStillSentWhenTheRequestForANewOneFails() {
    var alice = signIn(given.member("alice"));
    changeEmail(alice, OLD);
    db.execute(
        """
        CREATE FUNCTION refuse() RETURNS trigger LANGUAGE plpgsql AS
        $$ BEGIN RAISE EXCEPTION 'refused at commit'; END $$
        """);
    db.execute(
        """
        CREATE CONSTRAINT TRIGGER refuse AFTER INSERT OR UPDATE ON g_notification_outbox
        DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION refuse()
        """);
    try {
      assertThat(refused(() -> changeEmail(alice, NEW)).code()).isEqualTo("internal");
    } finally {
      db.execute("DROP FUNCTION refuse CASCADE");
    }

    assertThat(mailTo(OLD)).hasSize(1);
    assertThat(mailTo(NEW)).isEmpty();
  }

  @Test
  void aMailThatIsWithdrawnJustBeforeItIsSentIsNotSent() {
    changeEmail(signIn(given.member("alice")), OLD);
    db.execute(
        """
        CREATE FUNCTION withdraw() RETURNS trigger LANGUAGE plpgsql AS
        $$ BEGIN DELETE FROM g_notification_outbox WHERE delivery_id=NEW.delivery_id; RETURN NULL; END $$
        """);
    db.execute(
        "CREATE TRIGGER withdraw AFTER UPDATE ON g_notification_outbox FOR EACH ROW EXECUTE FUNCTION withdraw()");
    try {
      assertThat(mailTo(OLD)).isEmpty();
    } finally {
      db.execute("DROP FUNCTION withdraw CASCADE");
    }

    assertThat(queue.rows()).isEmpty();
  }

  @Test
  void theLinksOfDifferentPeopleAreAllSent() {
    changeEmail(signIn(given.member("alice")), "alice.new@example.org");
    changeEmail(signIn(given.member("bruno")), "bruno.new@example.org");

    assertThat(mailTo("alice.new@example.org")).hasSize(1);
    assertThat(mailTo("bruno.new@example.org")).hasSize(1);
  }

  @Test
  void aCodeAndALinkForTheSamePersonAreBothSent() {
    var alice = given.member("alice");
    changeEmail(signIn(alice), alice.email().replace("@", ".new@"));

    askForCode(alice);

    assertThat(mailTo(alice.email())).hasSize(1);
    assertThat(mailTo(alice.email().replace("@", ".new@"))).hasSize(1);
  }

  @Test
  void everyBrowserThatSignsInGetsItsOwnCode() {
    var alice = given.member("alice");
    mailServer.breakDown();
    askForCode(alice);
    askForCode(alice);
    mailServer.repair();
    queue.waitForNextAttempt();

    var mail = mailTo(alice.email());

    assertThat(mail).hasSize(2);
    assertThat(mail.getFirst().code()).isNotEqualTo(mail.getLast().code());
  }

  @Test
  void theSignInCodeIsSentWithoutWaitingForTheJob() {
    var alice = given.member("alice");

    try (var postman = new Postman()) {
      askForCode(alice);

      assertThat(postman.receivers()).containsExactly(alice.email());
    }
    assertThat(queue.waiting()).isZero();
  }

  @Test
  void theSignInPageOpensWhenTheMailServerIsDownAndTheCodeComesLater() {
    var alice = given.member("alice");
    mailServer.breakDown();

    assertThat(askForCode(alice).get("/login/email").status()).isEqualTo(200);

    assertThat(mailTo(alice.email())).isEmpty();
    mailServer.repair();
    queue.waitForNextAttempt();
    assertThat(mailTo(alice.email())).hasSize(1);
  }

  @Test
  void aPageOpenedTwiceSendsOneCode() {
    var alice = given.member("alice");

    askForCode(alice).get("/login/email");

    assertThat(mailTo(alice.email())).hasSize(1);
  }

  /** Repeated, because the requests do not always meet. */
  @Test
  void thePageOpenedSeveralTimesAtOnceSendsOneCode() {
    for (int round = 0; round < 15; round++) {
      var person = given.member("user" + (char) ('a' + round));
      var browser = signIn(person, Duration.ZERO, Factor.PASSWORD);

      var pages =
          IntStream.range(0, 3)
              .mapToObj(n -> inBackground(() -> sameSession(browser).get("/login/email")))
              .toList();

      assertThat(pages).extracting(page -> page.answer().status()).containsOnly(200);
      assertThat(mailTo(person.email())).hasSize(1);
    }
  }

  @Test
  void aSecondCodeForTheSameSignInReplacesTheFirst() {
    var alice = given.member("alice");
    mailServer.breakDown();
    var browser = askForCode(alice);
    db.update("UPDATE g_user SET email=? WHERE user_id=?", NEW, alice.uuid());

    browser.post("/login/email/resend");

    mailServer.repair();
    queue.waitForNextAttempt();
    assertThat(mailTo(alice.email())).isEmpty();
    assertThat(mailTo(NEW)).hasSize(1);
  }

  @Test
  void theLinksOfADeletedAccountAreNotSent() {
    var alice = signIn(given.member("alice"));
    changeEmail(alice, NEW);

    alice
        .rpc(AccountDeletionServiceRpc.class)
        .deleteAccount(DeleteAccountRequest.newBuilder().setPassword(Given.PASSWORD).build());

    assertThat(mailTo(NEW)).isEmpty();
  }

  @Test
  void aLinkIsWorthSendingForTenMinutesAlthoughItWorksForAnHour() {
    changeEmail(signIn(given.member("alice")), NEW);

    assertThat(queue.lifetime()).isBetween(Duration.ofSeconds(590), Duration.ofMinutes(10));
  }

  @Test
  void aWarningAboutTheAccountIsTriedForADayAndNotReplacedByTheNext() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    changePassword(browser, Given.PASSWORD, "a much better password");
    assertThat(queue.lifetime()).isBetween(Duration.ofSeconds(86390), Duration.ofDays(1));

    changePassword(signIn(alice), "a much better password", "an even better password");

    assertThat(mailTo(alice.email()))
        .hasSize(2)
        .allMatch(mail -> mail.subject().contains("sign-in security"));
  }

  private Browser askForCode(Person person) {
    var browser = signIn(person, Duration.ZERO, Factor.PASSWORD);
    browser.get("/login/email");
    return browser;
  }

  private Browser sameSession(Browser browser) {
    var same = browser();
    same.setCookie("gamma", browser.cookie("gamma"));
    return same;
  }

  private static void changeEmail(Browser browser, String address) {
    browser
        .rpc(MeServiceRpc.class)
        .requestEmailChange(
            RequestEmailChangeRequest.newBuilder()
                .setNewEmail(address)
                .setCurrentPassword(Given.PASSWORD)
                .build());
  }

  private static void changePassword(Browser browser, String current, String next) {
    browser
        .rpc(MeServiceRpc.class)
        .changePassword(
            ChangePasswordRequest.newBuilder()
                .setCurrentPassword(current)
                .setNewPassword(next)
                .setConfirmNewPassword(next)
                .build());
  }
}

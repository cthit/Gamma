package it.chalmers.gamma.mail;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ActivateCidRequest;
import it.chalmers.gamma.rpc.v1.ActivationCodeServiceRpc;
import it.chalmers.gamma.rpc.v1.CancelRegistrationRequest;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeRequest;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.rpc.v1.StartRegistrationRequest;
import it.chalmers.gamma.testing.GammaTest;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The link to register and the code for the address, which are only good for one account. */
class RegistrationMailTest extends GammaTest {

  private static final String OLD = "old@example.org";
  private static final String NEW = "new@example.org";

  private Queue queue;

  @BeforeEach
  void queue() {
    queue = new Queue(db, jobs);
  }

  @Test
  void anotherAddressWhenRegisteringWithdrawsTheCodeForTheFirst() {
    var visitor = browser().rpc(RegistrationServiceRpc.class);
    String token = activation("alice", Duration.ZERO);

    visitor.startRegistration(registration(token, OLD));
    visitor.startRegistration(registration(token, NEW));

    assertThat(mailTo(OLD)).isEmpty();
    assertThat(mailTo(NEW)).hasSize(1);
  }

  @Test
  void theCodeOfACancelledRegistrationIsNotSent() {
    var visitor = browser().rpc(RegistrationServiceRpc.class);
    visitor.startRegistration(registration(activation("alice", Duration.ZERO), NEW));

    visitor.cancelRegistration(CancelRegistrationRequest.getDefaultInstance());

    assertThat(queue.rows()).isEmpty();
  }

  @Test
  void anActivationThatAnAdminDeletedSendsNeitherItsLinkNorItsCode() {
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES('alice',now())");
    var visitor = browser().rpc(RegistrationServiceRpc.class);
    visitor.activateCid(ActivateCidRequest.newBuilder().setCid("alice").build());
    visitor.startRegistration(registration(activation("alice", Duration.ZERO), NEW));
    browser()
        .rpc(RegistrationServiceRpc.class)
        .startRegistration(registration(activation("bruno", Duration.ZERO), OLD));
    assertThat(queue.waiting()).isEqualTo(3);

    signIn(given.admin("root"))
        .rpc(ActivationCodeServiceRpc.class)
        .deleteActivationCode(DeleteActivationCodeRequest.newBuilder().setCid("alice").build());

    assertThat(mailTo("alice@chalmers.se")).isEmpty();
    assertThat(mailTo(NEW)).isEmpty();
    assertThat(mailTo(OLD)).hasSize(1);
  }

  @Test
  void aNewActivationLinkWithdrawsTheCodeThatTheOldLinkGave() {
    String token = activation("alice", Duration.ZERO);
    var visitor = browser().rpc(RegistrationServiceRpc.class);
    visitor.startRegistration(registration(token, NEW));

    visitor.activateCid(ActivateCidRequest.newBuilder().setCid("alice").build());

    assertThat(mailTo(NEW)).isEmpty();
    assertThat(mailTo("alice@chalmers.se")).hasSize(1);
  }

  @Test
  void aCodeIsSentAgainAfterAnEarlierOneWasWithdrawn() {
    var visitor = browser().rpc(RegistrationServiceRpc.class);
    visitor.startRegistration(registration(activation("alice", Duration.ZERO), OLD));
    visitor.cancelRegistration(CancelRegistrationRequest.getDefaultInstance());

    visitor.startRegistration(registration(activation("alice", Duration.ZERO), NEW));

    assertThat(mailTo(NEW)).hasSize(1);
  }

  @Test
  void aCodeIsNotSentAfterTheRegistrationEnds() {
    String token = activation("alice", Duration.ofMinutes(12));

    browser().rpc(RegistrationServiceRpc.class).startRegistration(registration(token, NEW));

    assertThat(queue.lifetime()).isBetween(Duration.ofSeconds(170), Duration.ofMinutes(3));
  }

  /** A link to register that was mailed some time ago. Returns the token in it. */
  private String activation(String cid, Duration ago) {
    String token = "activation" + "x".repeat(40) + cid;
    db.update(
        "INSERT INTO g_allow_list(cid,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING", cid);
    db.update("DELETE FROM g_user_activation WHERE cid=?", cid);
    db.update(
        """
        INSERT INTO g_user_activation(cid,token,created_at)
        VALUES(?,encode(sha256(?::bytea),'hex'),now()-? * INTERVAL '1 second')
        """,
        cid,
        token,
        ago.toSeconds());
    return token;
  }

  private static StartRegistrationRequest registration(String token, String email) {
    return StartRegistrationRequest.newBuilder().setToken(token).setEmail(email).build();
  }
}

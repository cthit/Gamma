package it.chalmers.gamma.clients;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.oauth.ClientGrantIssuing;
import it.chalmers.gamma.oauth.ClientGrantPolicy;
import it.chalmers.gamma.oauth.ClientGrantPolicy.Issuance;
import it.chalmers.gamma.oauth.ClientGrantPolicy.Stage;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ClientGrantIssuingTest {
  private final UserId user = UserId.generate();
  private final ClientUid client = new ClientUid(UUID.randomUUID());
  private final List<String> steps = new ArrayList<>();
  private Issuance decision = Issuance.GRANTED;

  private final ClientGrantIssuing issuing =
      new ClientGrantIssuing(
          locked -> steps.add("lock " + locked.equals(user)),
          new ClientGrantPolicy(null, null, null) {
            @Override
            public Issuance issuance(UserId asked, ClientUid id, Stage stage) {
              steps.add("decide " + stage);
              return decision;
            }
          });

  private final class Grant implements ClientGrantIssuing.Grant {
    private boolean withdrawsAccess;
    private boolean signedIn = true;
    private boolean givesAccess;
    private boolean stored = true;

    @Override
    public boolean withdrawsAccess() {
      return withdrawsAccess;
    }

    @Override
    public boolean isSignedIn() {
      return signedIn;
    }

    @Override
    public boolean givesAccess() {
      return givesAccess;
    }

    @Override
    public Stage stage() {
      return givesAccess ? Stage.AUTHORIZED : Stage.CONSENT_REQUEST;
    }

    @Override
    public void withdraw() {
      steps.add("withdraw");
    }

    @Override
    public boolean store() {
      steps.add("store");
      return stored;
    }
  }

  @Test
  void aGrantIsStoredUnderTheAccountLockOnceTheClientMayHaveIt() {
    issuing.record(user, client, new Grant());
    assertEquals(List.of("lock true", "decide CONSENT_REQUEST", "store"), steps);
  }

  @Test
  void aWithdrawalIsRecordedEvenForSomeoneNoLongerSignedInOrAllowed() {
    var grant = new Grant();
    grant.withdrawsAccess = true;
    grant.signedIn = false;
    decision = Issuance.REFUSED;
    issuing.record(user, client, grant);
    assertEquals(List.of("lock true", "withdraw"), steps);
  }

  @Test
  void nothingIsDecidedOrStoredForSomeoneWhoIsNotSignedIn() {
    var grant = new Grant();
    grant.signedIn = false;
    assertThrows(
        ClientGrantIssuing.RefusedException.class, () -> issuing.record(user, client, grant));
    assertEquals(List.of("lock true"), steps);
  }

  @Test
  void aMissingMembershipIsReportedAtConsentAndRefusesAnythingThatGivesAccess() {
    decision = Issuance.MEMBERSHIP_REQUIRED;
    assertThrows(
        ClientGrantIssuing.MembershipRequiredException.class,
        () -> issuing.record(user, client, new Grant()));
    var access = new Grant();
    access.givesAccess = true;
    assertThrows(
        ClientGrantIssuing.RefusedException.class, () -> issuing.record(user, client, access));
    assertFalse(steps.contains("store"));
  }

  @Test
  void aRefusalOrAGrantSomeoneElseChangedMeanwhileIsRefused() {
    decision = Issuance.REFUSED;
    assertThrows(
        ClientGrantIssuing.RefusedException.class, () -> issuing.record(user, client, new Grant()));
    assertFalse(steps.contains("store"));
    decision = Issuance.GRANTED;
    var lost = new Grant();
    lost.stored = false;
    assertThrows(
        ClientGrantIssuing.RefusedException.class, () -> issuing.record(user, client, lost));
  }
}

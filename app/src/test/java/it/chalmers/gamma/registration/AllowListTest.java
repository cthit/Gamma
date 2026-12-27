package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.AllowCidRequest;
import it.chalmers.gamma.rpc.v1.AllowListServiceRpc;
import it.chalmers.gamma.rpc.v1.AllowedCid;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidRequest;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AllowListTest extends RegistrationSteps {

  private AllowListServiceRpc allowList;

  @BeforeEach
  void openThePage() {
    this.allowList = adminBrowser().rpc(AllowListServiceRpc.class);
  }

  @Test
  void theListIsSortedAndTellsWhoHasAnActivationCode() {
    allow("zebra");
    given.activationLink("middle");
    allow("aardvark");

    var listed = allowList.listAllowedCids(ListAllowedCidsRequest.getDefaultInstance());

    assertThat(listed.getAllowedCidsList())
        .extracting(AllowedCid::getCid, AllowedCid::getHasActivationCode)
        .containsExactly(tuple("aardvark", false), tuple("middle", true), tuple("zebra", false));
  }

  @Test
  void aLongListIsReadWithTheSameQueriesAsAShortOne() {
    for (int i = 0; i < 20; i++) given.activationLink("newbie" + (char) ('a' + i));

    var listed =
        withinQueries(
            8, () -> allowList.listAllowedCids(ListAllowedCidsRequest.getDefaultInstance()));

    assertThat(listed.getAllowedCidsCount()).isEqualTo(20);
  }

  @Test
  void spacesAroundACidAreIgnored() {
    allow("  newbie ");

    assertThat(cids()).containsExactly("newbie");
  }

  @Test
  void anInvalidCidIsNotAllowed() {
    var refused = refused(() -> allow("Newbie"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnlyKeys("cid")
        .containsEntry(
            "cid", "Cid length must be between 4 and 12, and only have letters between a - z");
    assertThat(cids()).isEmpty();
  }

  @Test
  void aCidIsAllowedOnce() {
    allow("newbie");

    var refused = refused(() -> allow("newbie"));

    assertThat(refused.fields()).containsEntry("cid", "The cid is already allowed");
    assertThat(cids()).containsExactly("newbie");
  }

  @Test
  void twoAdminsWhoAllowTheSameCidAtOnceAllowItOnce() {
    var refused =
        refused(() ->
            hold("INSERT INTO g_allow_list(cid,created_at) VALUES('newbie',now())")
                .during(() -> allow("newbie")));

    assertThat(refused.fields()).containsEntry("cid", "The cid is already allowed");
    assertThat(cids()).containsExactly("newbie");
  }

  @Test
  void aCidWithAnAccountIsNotAllowed() {
    given.lockedMember("alice");

    var refused = refused(() -> allow("alice"));

    assertThat(refused.fields()).containsEntry("cid", "The cid already has an account");
    assertThat(cids()).isEmpty();
  }

  @Test
  void aRemovedCidIsNoLongerAllowed() {
    allow("newbie");
    allow("other");

    remove("newbie");

    assertThat(cids()).containsExactly("other");
  }

  @Test
  void removingACidThatIsNotOnTheListIsNoError() {
    allow("newbie");

    remove("stranger");
    remove("Not a cid!");

    assertThat(cids()).containsExactly("newbie");
  }

  @Test
  void aCidWithAnActivationCodeIsNotRemoved() {
    String token = given.activationLink("newbie");

    var refused = refused(() -> remove("newbie"));

    assertThatItSaysToDeleteTheCodeFirst(refused);
    assertThat(cids()).containsExactly("newbie");
    assertThat(open(browser(), token).hasEmail()).isTrue();
  }

  @Test
  void anExpiredActivationCodeStillKeepsItsCidUntilItIsCleanedUp() {
    given.activationLink("newbie");
    db.update("UPDATE g_user_activation SET created_at=now()-interval '16 minutes'");
    assertThatItSaysToDeleteTheCodeFirst(refused(() -> remove("newbie")));

    jobs.removeExpiredLinks();
    remove("newbie");

    assertThat(cids()).isEmpty();
  }

  @Test
  void aCidThatIsActivatedWhileItIsRemovedIsKept() {
    allow("newbie");

    var refused =
        refused(() ->
            hold("INSERT INTO g_user_activation(cid,token,created_at) VALUES('newbie','x',now())")
                .during(() -> remove("newbie")));

    assertThatItSaysToDeleteTheCodeFirst(refused);
    assertThat(cids()).containsExactly("newbie");
  }

  private static void assertThatItSaysToDeleteTheCodeFirst(Refused refused) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "This cid has an activation code. Delete the code on the activation codes page first.");
  }

  private Object allow(String cid) {
    return allowList.allowCid(AllowCidRequest.newBuilder().setCid(cid).build());
  }

  private Object remove(String cid) {
    return allowList.removeAllowedCid(RemoveAllowedCidRequest.newBuilder().setCid(cid).build());
  }

  private List<String> cids() {
    return allowList
        .listAllowedCids(ListAllowedCidsRequest.getDefaultInstance())
        .getAllowedCidsList()
        .stream()
        .map(AllowedCid::getCid)
        .toList();
  }
}

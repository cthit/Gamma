package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AllowCidRequest;
import it.chalmers.gamma.rpc.v1.AllowListServiceRpc;
import it.chalmers.gamma.rpc.v1.AllowedCid;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidRequest;
import it.chalmers.gamma.testing.GammaTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The list of who may create an account. */
class AllowedCidsTest extends GammaTest {

  private AllowListServiceRpc allowList;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.allowList = signIn(given.admin("alice")).rpc(AllowListServiceRpc.class);
  }

  @Test
  void allowedCidsAreListedInOrderUntilTheyAreRemoved() {
    allow("zelda");
    allow(" carol ");

    assertThat(cids()).containsExactly("carol", "zelda");

    remove("zelda");
    remove("zelda");
    remove("not a cid");
    assertThat(cids()).containsExactly("carol");
  }

  @Test
  void whatIsNotACidIsRefused() {
    var refused = refused(() -> allow("Carol"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "cid", "Cid length must be between 4 and 12, and only have letters between a - z"));
    assertThat(cids()).isEmpty();
  }

  @Test
  void aCidIsAllowedOnceAndOnlyWithoutAnAccount() {
    given.lockedMember("bobby");
    allow("carol");

    var again = refused(() -> allow("carol"));
    var withAccount = refused(() -> allow("bobby"));

    assertThat(again.fields()).isEqualTo(Map.of("cid", "The cid is already allowed"));
    assertThat(withAccount.fields()).isEqualTo(Map.of("cid", "The cid already has an account"));
    assertThat(cids()).containsExactly("carol");
  }

  @Test
  void aCidWithAnActivationCodeIsNotRemoved() {
    allow("carol");
    db.update("INSERT INTO g_user_activation(cid,token,created_at) VALUES('carol','x',now())");

    var refused = refused(() -> remove("carol"));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "This cid has an activation code. Delete the code on the activation codes page first.");
    assertThat(list())
        .singleElement()
        .satisfies(allowed -> {
          assertThat(allowed.getCid()).isEqualTo("carol");
          assertThat(allowed.getHasActivationCode()).isTrue();
        });
  }

  private void allow(String cid) {
    allowList.allowCid(AllowCidRequest.newBuilder().setCid(cid).build());
  }

  private void remove(String cid) {
    allowList.removeAllowedCid(RemoveAllowedCidRequest.newBuilder().setCid(cid).build());
  }

  private List<AllowedCid> list() {
    return allowList
        .listAllowedCids(ListAllowedCidsRequest.getDefaultInstance())
        .getAllowedCidsList();
  }

  private List<String> cids() {
    return list().stream().map(AllowedCid::getCid).toList();
  }
}

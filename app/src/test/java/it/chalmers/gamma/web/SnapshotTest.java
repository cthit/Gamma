package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AllowListServiceRpc;
import it.chalmers.gamma.rpc.v1.AllowedCid;
import it.chalmers.gamma.rpc.v1.DataDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import org.junit.jupiter.api.Test;

/** An answer that is read with several queries shows one moment, not a mix of two. */
class SnapshotTest extends GammaTest {

  @Test
  void aListAndWhatItIsMarkedWithAreFromTheSameMoment() {
    given.activationLink("early");
    var allowList = signIn(given.admin("root")).rpc(AllowListServiceRpc.class);

    var answer =
        holdTable("g_allow_list")
            .during(
                () -> allowList.listAllowedCids(ListAllowedCidsRequest.getDefaultInstance()),
                other -> {
                  other.update("DELETE FROM g_user_activation");
                  other.update("DELETE FROM g_allow_list");
                  new Given(other).allowed("later");
                });

    assertThat(answer.getAllowedCidsList())
        .containsExactly(
            AllowedCid.newBuilder().setCid("early").setHasActivationCode(true).build());
    assertThat(allowList.listAllowedCids(ListAllowedCidsRequest.getDefaultInstance()))
        .satisfies(now -> assertThat(now.getAllowedCids(0).getCid()).isEqualTo("later"));
  }

  @Test
  void theDataDeletionPageIsFromOneMoment() {
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'alice','App','ACCOUNT_DELETED',now())
        """);
    var admin = signIn(given.admin("root"));
    admin.csrf();
    var deletion = admin.rpc(DataDeletionServiceRpc.class);

    var page =
        holdTable("g_data_deletion_recipient")
            .during(
                () -> deletion.getDataDeletion(GetDataDeletionRequest.getDefaultInstance()),
                other ->
                    other.update(
                        "INSERT INTO g_data_deletion_recipient VALUES('late@example.org',now())"));

    assertThat(page.getOpenRequestsCount()).isOne();
    assertThat(page.getRecipientsList()).isEmpty();
  }
}

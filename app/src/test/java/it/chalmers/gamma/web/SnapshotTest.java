package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AllowListServiceRpc;
import it.chalmers.gamma.rpc.v1.AllowedCid;
import it.chalmers.gamma.rpc.v1.DataDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.testing.GammaTest;
import org.junit.jupiter.api.Test;

/** An answer that is read with several queries shows one moment, not a mix of two. */
class SnapshotTest extends GammaTest {

  @Test
  void aListAndWhatItIsMarkedWithAreFromTheSameMoment() throws Exception {
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES('early',now())");
    db.update("INSERT INTO g_user_activation(cid,token,created_at) VALUES('early','hash',now())");
    var allowList = signIn(given.admin("root")).rpc(AllowListServiceRpc.class);

    try (var lock = hold("SELECT 1")) {
      lock.db().execute("LOCK TABLE g_allow_list IN ACCESS EXCLUSIVE MODE");
      var call =
          inBackground(
              () -> allowList.listAllowedCids(ListAllowedCidsRequest.getDefaultInstance()));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user_activation");
      lock.db().update("DELETE FROM g_allow_list");
      lock.db().update("INSERT INTO g_allow_list(cid,created_at) VALUES('later',now())");
      lock.commit();

      assertThat(call.answer().getAllowedCidsList())
          .containsExactly(
              AllowedCid.newBuilder().setCid("early").setHasActivationCode(true).build());
    }
    assertThat(allowList.listAllowedCids(ListAllowedCidsRequest.getDefaultInstance()))
        .satisfies(now -> assertThat(now.getAllowedCids(0).getCid()).isEqualTo("later"));
  }

  @Test
  void theDataDeletionPageIsFromOneMoment() throws Exception {
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'alice','App','ACCOUNT_DELETED',now())
        """);
    var admin = signIn(given.admin("root"));
    admin.csrf();
    var deletion = admin.rpc(DataDeletionServiceRpc.class);

    try (var lock = hold("SELECT 1")) {
      lock.db().execute("LOCK TABLE g_data_deletion_recipient IN ACCESS EXCLUSIVE MODE");
      var call =
          inBackground(() -> deletion.getDataDeletion(GetDataDeletionRequest.getDefaultInstance()));
      lock.awaitWaiter();
      lock.db().update("INSERT INTO g_data_deletion_recipient VALUES('late@example.org',now())");
      lock.commit();

      assertThat(call.answer().getOpenRequestsCount()).isOne();
      assertThat(call.answer().getRecipientsList()).isEmpty();
    }
  }
}

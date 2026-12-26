package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminServiceRpc;
import it.chalmers.gamma.rpc.v1.LoadedProfile;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.rpc.v1.UpdateMeRequest;
import it.chalmers.gamma.testing.GammaTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The failures that any RPC can end in. */
class RpcErrorsTest extends GammaTest {

  @Test
  void anUnexpectedFailureTellsNothingAboutItself() {
    var admin = signIn(given.admin("root"));
    admin.csrf();
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'?','Corrupt','ACCOUNT_DELETED',now())
        """);

    var answer =
        admin.send(
            admin
                .rpcRequest(
                    "gamma.web.v1.DataDeletionService/GetDataDeletion",
                    new byte[0],
                    "application/proto")
                .build());

    assertThat(answer.status()).isEqualTo(500);
    assertThat(answer.header("Content-Type")).startsWith("application/json");
    assertThat(answer.body())
        .isEqualTo("{\"code\":\"internal\",\"message\":\"Something went wrong. Try again.\"}");
  }

  @Test
  void aStaleEditIsAborted() {
    var alice = given.member("alice");
    var me = signIn(alice).rpc(MeServiceRpc.class);
    var seen =
        LoadedProfile.newBuilder()
            .setNick("alice")
            .setFirstName("Test")
            .setLastName("Person")
            .setLanguage("EN");
    db.update("UPDATE g_user SET nick='changed' WHERE user_id=?", alice.uuid());

    var refused =
        refused(() ->
            me.updateMe(
                UpdateMeRequest.newBuilder()
                    .setNick("mine")
                    .setFirstName("Test")
                    .setLastName("Person")
                    .setLanguage("EN")
                    .setLoaded(seen)
                    .build()));

    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text())
        .isEqualTo(
            "This item was modified by someone else while you were editing it. Reload the page to"
                + " get the latest version, then apply your changes again.");
    assertThat(db.queryForObject("SELECT nick FROM g_user", String.class)).isEqualTo("changed");
  }

  @Test
  void aUserWhoIsGoneIsNotFound() {
    var people = signIn(given.admin("root")).rpc(PeopleServiceRpc.class);

    var refused =
        refused(() ->
            people.setUserLocked(
                SetUserLockedRequest.newBuilder()
                    .setId(UUID.randomUUID().toString())
                    .setLocked(true)
                    .build()));

    assertThat(refused.status()).isEqualTo(404);
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
  }

  @Test
  void aChangeThatLeavesNoUsableAdminIsNotSaved() {
    var root = given.admin("root");
    var withoutPasskey = given.member("alice");
    var admins = signIn(root).rpc(AdminServiceRpc.class);

    var refused =
        refused(() ->
            admins.setAdmins(
                SetAdminsRequest.newBuilder()
                    .addLoadedUserIds(root.id())
                    .addUserIds(withoutPasskey.id())
                    .build()));

    assertThat(refused.status()).isEqualTo(400);
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "No admin would be able to sign in after this change, so it was not saved. At least one"
                + " admin who is not locked must have a passkey.");
    assertThat(db.queryForList("SELECT user_id FROM g_admin_user", UUID.class))
        .containsExactly(root.uuid());
  }

  @Test
  void detailsAreProtobufInBase64WithoutPadding() {
    var recovering = given.member("alice");
    String link = given.adminRecoveryLink(recovering);
    var browser = browser();
    browser.post("/admin-recovery", "token", link);

    var answer =
        browser.send(
            browser
                .rpcRequest("gamma.web.v1.MeService/GetMe", new byte[0], "application/proto")
                .build());

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.body())
        .isEqualTo(
            "{\"code\":\"unauthenticated\",\"message\":\"Continue on another page\","
                + "\"details\":[{\"type\":\"gamma.web.v1.Redirect\","
                + "\"value\":\"Cg4vc2lnbi1pbi1zZXR1cA\"}]}");
  }
}

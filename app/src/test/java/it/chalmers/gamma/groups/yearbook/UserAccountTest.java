package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.AccountSignInMethods;
import it.chalmers.gamma.rpc.v1.CreateUserRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountResponse;
import it.chalmers.gamma.rpc.v1.GetUserForEditRequest;
import it.chalmers.gamma.rpc.v1.GetUserForEditResponse;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What an admin sees on the page of a person besides what everyone sees. */
class UserAccountTest extends YearbookSetup {

  @Test
  void anAdminSeesTheWholeAccountOfSomeoneLocked() {
    var bruno = given.lockedMember("bruno");
    db.update("UPDATE g_user SET nick='Bru',language='SV',acceptance_year=2021 WHERE cid='bruno'");
    gdprTrained(bruno);
    given.passkey(bruno);
    given.passkey(bruno);
    var people = signIn(given.admin("alice")).rpc(PeopleServiceRpc.class);

    var account =
        people.getUserAccount(GetUserAccountRequest.newBuilder().setId(bruno.id()).build());
    var form = people.getUserForEdit(GetUserForEditRequest.newBuilder().setId(bruno.id()).build());

    assertThat(account)
        .isEqualTo(
            GetUserAccountResponse.newBuilder()
                .setId(bruno.id())
                .setName("Test 'Bru' Person")
                .setCid("bruno")
                .setAcceptanceYear(2021)
                .setEmail("bruno@example.org")
                .setGdprTrained(true)
                .setLocked(true)
                .setSignInMethods(
                    AccountSignInMethods.newBuilder()
                        .setHasPassword(true)
                        .setPasskeys(2)
                        .setEmailRecovery(true))
                .build());
    assertThat(form)
        .isEqualTo(
            GetUserForEditResponse.newBuilder()
                .setNick("Bru")
                .setFirstName("Test")
                .setLastName("Person")
                .setEmail("bruno@example.org")
                .setAcceptanceYear(2021)
                .setLanguage("SV")
                .build());
  }

  @Test
  void anAdminRecognizesTheirOwnAccount() {
    var alice = given.admin("alice");

    var account =
        signIn(alice)
            .rpc(PeopleServiceRpc.class)
            .getUserAccount(GetUserAccountRequest.newBuilder().setId(alice.id()).build());

    assertThat(account.getSelf()).isTrue();
    assertThat(account.getSignInMethods().getAdmin()).isTrue();
    assertThat(account.getLocked()).isFalse();
    assertThat(account.getGdprTrained()).isFalse();
  }

  @Test
  void unknownAndMalformedIdsAreNotFound() {
    var people = signIn(given.admin("alice")).rpc(PeopleServiceRpc.class);

    for (String id : List.of(UUID.randomUUID().toString(), "../admins")) {
      var refusals =
          List.of(
              refused(() ->
                  people.getUserAccount(GetUserAccountRequest.newBuilder().setId(id).build())),
              refused(() ->
                  people.getUserForEdit(GetUserForEditRequest.newBuilder().setId(id).build())),
              refused(() ->
                  people.setUserLocked(
                      SetUserLockedRequest.newBuilder().setId(id).setLocked(true).build())),
              refused(() -> people.resetSignIn(ResetSignInRequest.newBuilder().setId(id).build())));
      assertThat(refusals).extracting(Refused::code).containsOnly("not_found");
    }
  }

  @Test
  void deletingSomeoneWhoIsAlreadyGoneIsNotAnError() {
    var people = signIn(given.admin("alice")).rpc(PeopleServiceRpc.class);

    people.deleteUser(DeleteUserRequest.newBuilder().setId(UUID.randomUUID().toString()).build());

    var malformed =
        refused(() -> people.deleteUser(DeleteUserRequest.newBuilder().setId("../admins").build()));
    assertThat(malformed.code()).isEqualTo("not_found");
    assertThat(malformed.text()).isEqualTo("The user was not found.");
  }

  @Test
  void aNewUserWithInvalidFieldsIsNotCreatedAndEveryFieldIsReported() {
    var people = signIn(given.admin("alice")).rpc(PeopleServiceRpc.class);

    var refused =
        refused(() ->
            people.createUser(
                CreateUserRequest.newBuilder()
                    .setLastName("Berg")
                    .setNick("Bell")
                    .setCid("bella")
                    .setEmail("bella")
                    .setPassword("password1337")
                    .setAcceptanceYear(2020)
                    .setLanguage("DE")
                    .build()));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(
            entry("firstName", "Cannot be empty"),
            entry("email", "Does not look like a valid email"),
            entry("language", "Choose Swedish or English"));
    assertThat(db.queryForObject("SELECT count(*) FROM g_user WHERE cid='bella'", Integer.class))
        .isZero();
  }

  @Test
  void aRecoveryLinkIsNeitherCachedNorSentAsReferrer() {
    var bella = given.member("bella");
    var admin = signIn(given.admin("alice"));

    var answer =
        admin.send(
            admin
                .rpcRequest(
                    "gamma.web.v1.PeopleService/ResetSignIn",
                    ResetSignInRequest.newBuilder().setId(bella.id()).build().toByteArray(),
                    "application/proto")
                .build());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).contains("/admin-recovery");
    assertThat(answer.header("Cache-Control")).isEqualTo("no-store");
    assertThat(answer.header("Referrer-Policy")).isEqualTo("no-referrer");
  }
}

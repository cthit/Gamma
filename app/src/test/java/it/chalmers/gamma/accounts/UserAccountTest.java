package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AccountSignInMethods;
import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountResponse;
import it.chalmers.gamma.rpc.v1.GetUserForEditRequest;
import it.chalmers.gamma.rpc.v1.GetUserForEditResponse;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import org.junit.jupiter.api.Test;

/** What an admin sees on the page of a person besides what everyone sees. */
class UserAccountTest extends GammaTest {

  @Test
  void anAdminSeesTheWholeAccountOfSomeoneLocked() {
    var bruno = given.lockedMember("bruno");
    db.update("UPDATE g_user SET nick='Bru',language='SV',acceptance_year=2021 WHERE cid='bruno'");
    given.gdprTraining(bruno);
    given.passkey(bruno);
    given.passkey(bruno);
    given.authenticatorApp(bruno);
    given.recoveryKey(bruno);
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
                        .setAuthenticatorApp(true)
                        .setRecoveryKey(true)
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
  void anAdminSeesThatSomeoneHasNoWayToSignIn() {
    var bruno = given.member("bruno");
    given.noPassword(bruno);

    var account = Users.of(signIn(given.admin("alice"))).account(bruno);

    assertThat(account.getSignInMethods())
        .isEqualTo(AccountSignInMethods.newBuilder().setEmailRecovery(true).build());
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
}

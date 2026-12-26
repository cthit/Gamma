package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminServiceRpc;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The session says who is an admin, but the database decides at the moment of the change. */
class AdminRightsAreCheckedAgainTest extends GammaTest {

  private static final String ADMIN_CHANGES = "SELECT pg_advisory_xact_lock(7102463)";

  enum Work {
    CREATE((admin, target) -> Users.of(admin).create(Users.form("ninan"))),
    UPDATE((admin, target) -> {
      var users = Users.of(admin);
      users.save(users.open(target).setNick("Changed").setEmail("changed@example.org"));
    }),
    LOCK((admin, target) -> Users.of(admin).lock(target)),
    DELETE((admin, target) -> Users.of(admin).delete(target)),
    RESET_SIGN_IN((admin, target) -> Users.of(admin).resetSignIn(target)),
    MAKE_ADMIN((admin, target) ->
        admin
            .rpc(AdminServiceRpc.class)
            .setAdmins(
                SetAdminsRequest.newBuilder()
                    .addUserIds(target.id())
                    .addUserIds(admin.session().getUser().getId())
                    .addLoadedUserIds(admin.session().getUser().getId())
                    .build()));

    private interface Call {
      void as(Browser admin, Person target);
    }

    private final Call call;

    Work(Call call) {
      this.call = call;
    }
  }

  private Person alice;
  private Person bob;

  @BeforeEach
  void anAdminAndSomeoneElse() {
    this.alice = given.admin("alice");
    this.bob = given.member("bobby");
    given.admin("carol");
  }

  @ParameterizedTest
  @EnumSource
  void someoneWhoIsNoLongerAnAdminChangesNothing(Work work) throws Exception {
    refusedWhenMeanwhile(work, "DELETE FROM g_admin_user WHERE user_id=?");
  }

  @ParameterizedTest
  @EnumSource
  void anAdminWhoWasLockedChangesNothing(Work work) throws Exception {
    refusedWhenMeanwhile(work, "UPDATE g_user SET locked=true WHERE user_id=?");
  }

  @ParameterizedTest
  @EnumSource
  void anAdminWhoWasSignedOutEverywhereChangesNothing(Work work) throws Exception {
    refusedWhenMeanwhile(work, "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?");
  }

  private void refusedWhenMeanwhile(Work work, String change) throws Exception {
    var admin = signIn(alice);
    try (var lock = hold(ADMIN_CHANGES)) {
      var call =
          inBackground(() -> {
            work.call.as(admin, bob);
            return null;
          });
      lock.awaitWaiter().db().update(change, alice.uuid());
      lock.commit();
      var refused = refused(call::answer);

      assertThat(refused.code()).isEqualTo("permission_denied");
      assertThat(refused.text()).isEqualTo("You are not authorized to view this page.");
    }
    assertThat(db.queryForMap("SELECT cid,nick,email,locked,version FROM g_user WHERE cid='bobby'"))
        .containsEntry("nick", "bobby")
        .containsEntry("email", "bobby@example.org")
        .containsEntry("locked", false)
        .containsEntry("version", 1);
    assertThat(db.queryForObject("SELECT count(*) FROM g_user", Integer.class)).isEqualTo(3);
    assertThat(Stored.tablesWith(db, bob.id())).containsOnly("g_user");
    assertThat(db.queryForList("SELECT 1 FROM g_notification_outbox")).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(names = "MAKE_ADMIN", mode = EnumSource.Mode.EXCLUDE)
  void aSessionFromWhenSomeoneWasAnAdminIsNotEnough(Work work) {
    var admin = signIn(alice);
    db.update("DELETE FROM g_admin_user WHERE user_id=?", alice.uuid());

    var refused = refused(() -> work.call.as(admin, bob));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(Stored.tablesWith(db, bob.id())).containsOnly("g_user");
  }
}

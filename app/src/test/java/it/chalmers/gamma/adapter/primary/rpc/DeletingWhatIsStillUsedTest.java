package it.chalmers.gamma.adapter.primary.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.admin.AllowListRpc;
import it.chalmers.gamma.adapter.primary.rpc.groups.SuperGroupTypesRpc;
import it.chalmers.gamma.adapter.primary.rpc.groups.SuperGroupsRpc;
import it.chalmers.gamma.adapter.primary.rpc.people.PostsRpc;
import it.chalmers.gamma.adapter.secondary.jdbc.allowlist.AllowListRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.group.PostRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupTypeRepositoryAdapter;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.user.allowlist.AllowListFacade;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Deleting something that is still used is refused with a message that says what uses it, both when
 * the delete checks first and when something starts using it meanwhile and the database refuses the
 * delete. Nothing is deleted then.
 */
class DeletingWhatIsStillUsedTest {

  private static final UUID ID = UUID.randomUUID();

  /** The methods of the repositories that were called, in order. */
  private final List<String> calls = new ArrayList<>();

  @BeforeEach
  void signInAsAdmin() {
    GammaUser user =
        new GammaUser(
            new UserId(UUID.randomUUID()),
            new Cid("tester"),
            new Nick("Tester"),
            new FirstName("Test"),
            new LastName("User"),
            new AcceptanceYear(2026),
            Language.EN,
            new UserExtended(new Email("tester@example.org"), 0, false, null));
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(user, true), null, List.of()));
  }

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void aPostThatMembersHoldIsKept() {
    PostsRpc rpc = posts(true, null);

    assertRefused(
        "Members of groups still have this post. Remove them from it first.",
        () -> rpc.deletePost(deletePost()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aPostGivenToSomeoneWhileItIsDeletedIsKept() {
    PostsRpc rpc = posts(false, foreignKeyViolation("g_membership_post_id_fkey"));

    assertRefused(
        "Members of groups still have this post. Remove them from it first.",
        () -> rpc.deletePost(deletePost()));
  }

  @Test
  void aPostThatNoOneHoldsIsDeletedAtOnce() {
    posts(false, null).deletePost(deletePost());

    assertEquals(List.of("existsById", "existsById_Post_Id", "deleteById"), this.calls);
  }

  @Test
  void anotherFailureOfDeletingAPostIsNotTakenForAHolder() {
    DataIntegrityViolationException other = foreignKeyViolation("g_some_other_fkey");
    PostsRpc rpc = posts(false, other);

    assertSame(
        other,
        assertThrows(DataIntegrityViolationException.class, () -> rpc.deletePost(deletePost())));
  }

  @Test
  void aSuperGroupWithGroupsIsKept() {
    SuperGroupsRpc rpc = superGroups(Map.of("countGroups", 2L), null);

    assertRefused(
        "The super group has groups. Delete them before deleting the super group.",
        () -> rpc.deleteSuperGroup(deleteSuperGroup()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aSuperGroupThatClientAuthoritiesAreGivenToIsKept() {
    SuperGroupsRpc rpc = superGroups(Map.of("countClientAuthorities", 1L), null);

    assertRefused(
        "Client authorities still use this super group. Remove it from them before deleting the"
            + " super group.",
        () -> rpc.deleteSuperGroup(deleteSuperGroup()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aSuperGroupThatAloneKeepsAClientFromEveryoneIsKept() {
    SuperGroupsRpc rpc = superGroups(Map.of("countClientsOnlyRestrictedTo", 1L), null);

    assertRefused(
        "Only members of this super group may sign in to some clients. Without it, everyone"
            + " could, so delete those clients first.",
        () -> rpc.deleteSuperGroup(deleteSuperGroup()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aSuperGroupIsLockedBeforeItsUsesAreCountedAndThenDeletedAtOnce() {
    superGroups(Map.of(), null).deleteSuperGroup(deleteSuperGroup());

    assertEquals(
        List.of(
            "lockDeletions",
            "lockForUpdate",
            "countGroups",
            "countClientAuthorities",
            "countClientsOnlyRestrictedTo",
            "deleteById"),
        this.calls);
  }

  @Test
  void aSuperGroupThatGetsAGroupOrAnAuthorityMeanwhileIsKept() {
    assertRefused(
        "The super group has groups. Delete them before deleting the super group.",
        () ->
            superGroups(Map.of(), foreignKeyViolation("g_group_super_group_id_fkey"))
                .deleteSuperGroup(deleteSuperGroup()));
    assertRefused(
        "Client authorities still use this super group. Remove it from them before deleting the"
            + " super group.",
        () ->
            superGroups(
                    Map.of(),
                    foreignKeyViolation("g_client_authority_super_group_super_group_id_fkey"))
                .deleteSuperGroup(deleteSuperGroup()));
  }

  @Test
  void aSuperGroupThatIsGoneIsNotFound() {
    SuperGroupsRpc rpc = superGroups(Map.of("lockForUpdate", Optional.empty()), null);

    RpcException error =
        assertThrows(RpcException.class, () -> rpc.deleteSuperGroup(deleteSuperGroup()));
    assertEquals(RpcCode.NOT_FOUND, error.code());
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aTypeThatSuperGroupsHaveIsKept() {
    SuperGroupTypesRpc rpc = types(Map.of("countSuperGroups", 3L), null);

    assertRefused(
        "Super groups still have this type. Change their type before deleting it.",
        () -> rpc.deleteSuperGroupType(deleteType()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aTypeThatApiKeysUseIsKept() {
    SuperGroupTypesRpc rpc = types(Map.of("countApiKeySettings", 1L), null);

    assertRefused(
        "API keys still use this type. Remove it from their settings before deleting it.",
        () -> rpc.deleteSuperGroupType(deleteType()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void aTypeThatGetsUsedMeanwhileIsKept() {
    assertRefused(
        "Super groups still have this type. Change their type before deleting it.",
        () ->
            types(Map.of(), foreignKeyViolation("g_super_group_super_group_type_name_fkey"))
                .deleteSuperGroupType(deleteType()));
    assertRefused(
        "API keys still use this type. Remove it from their settings before deleting it.",
        () ->
            types(
                    Map.of(),
                    foreignKeyViolation("g_api_key_to_super_group_type_super_group_type_name_fkey"))
                .deleteSuperGroupType(deleteType()));
  }

  @Test
  void anUnusedTypeIsDeletedAtOnce() {
    types(Map.of(), null).deleteSuperGroupType(deleteType());

    assertEquals(
        List.of("existsById", "countSuperGroups", "countApiKeySettings", "deleteById"), this.calls);
  }

  @Test
  void anAllowedCidWithAnActivationCodeStaysAllowed() {
    AllowListRpc rpc = allowList(true, null);

    assertRefused(
        "This cid has an activation code. Delete the code on the activation codes page first.",
        () -> rpc.removeAllowedCid(removeCid()));
    assertFalse(this.calls.contains("deleteById"));
  }

  @Test
  void anAllowedCidThatIsActivatedMeanwhileStaysAllowed() {
    AllowListRpc rpc = allowList(false, foreignKeyViolation("g_user_activation_cid_fkey"));

    assertRefused(
        "This cid has an activation code. Delete the code on the activation codes page first.",
        () -> rpc.removeAllowedCid(removeCid()));
  }

  @Test
  void anAllowedCidWithoutAnActivationCodeIsRemovedAtOnce() {
    allowList(false, null).removeAllowedCid(removeCid());

    assertEquals(List.of("existsById", "deleteById"), this.calls);
  }

  private PostsRpc posts(boolean held, DataIntegrityViolationException failure) {
    var db = new DeleteQueries(Map.of("existsById_Post_Id", held), failure);
    return new PostsRpc(
        new PostFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            new PostRepositoryAdapter(db),
            null),
        null);
  }

  private SuperGroupsRpc superGroups(
      Map<String, Object> answers, DataIntegrityViolationException failure) {
    var superGroups = new SuperGroupRepositoryAdapter(new DeleteQueries(answers, failure));
    return new SuperGroupsRpc(
        new SuperGroupFacade(
            new AccessGuard(new AuthenticationExtractor(), null), superGroups, null, null, null),
        null);
  }

  private SuperGroupTypesRpc types(
      Map<String, Long> counts, DataIntegrityViolationException failure) {
    var types = new SuperGroupTypeRepositoryAdapter(new DeleteQueries(counts, failure));
    return new SuperGroupTypesRpc(
        new SuperGroupFacade(
            new AccessGuard(new AuthenticationExtractor(), null), null, types, null, null));
  }

  private AllowListRpc allowList(
      boolean hasActivationCode, DataIntegrityViolationException failure) {
    var db = new DeleteQueries(Map.of("existsById", hasActivationCode), failure);
    return new AllowListRpc(
        new AllowListFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            new AllowListRepositoryAdapter(db),
            null),
        null);
  }

  private class DeleteQueries extends JdbcTemplate {
    private final Map<String, ?> results;
    private final DataIntegrityViolationException failure;

    DeleteQueries(Map<String, ?> results, DataIntegrityViolationException failure) {
      this.results = results;
      this.failure = failure;
    }

    @Override
    public void execute(String sql) {
      assertEquals("SELECT pg_advisory_xact_lock(7102466)", sql);
      calls.add("lockDeletions");
    }

    @Override
    public <T> List<T> queryForList(String sql, Class<T> type, Object... args) {
      assertTrue(sql.endsWith("FOR UPDATE"));
      calls.add("lockForUpdate");
      return results.containsKey("lockForUpdate") ? List.of() : List.of(type.cast(ID));
    }

    @Override
    public <T> T queryForObject(String sql, Class<T> type, Object... args) {
      String check;
      if (sql.contains("FROM g_membership ")) check = "existsById_Post_Id";
      else if (sql.contains("FROM g_group ")) check = "countGroups";
      else if (sql.contains("FROM g_client_authority_super_group "))
        check = "countClientAuthorities";
      else if (sql.contains("FROM g_client_restriction_super_group "))
        check = "countClientsOnlyRestrictedTo";
      else if (sql.contains("FROM g_super_group ")) check = "countSuperGroups";
      else if (sql.contains("FROM g_api_key_to_super_group_type ")) check = "countApiKeySettings";
      else check = "existsById";
      calls.add(check);
      var value = results.get(check);
      return type.cast(
          value instanceof Long count
              ? count > 0
              : value instanceof Boolean found ? found : check.equals("existsById"));
    }

    @Override
    public int update(String sql, Object... args) {
      assertTrue(sql.contains("DELETE FROM "));
      calls.add("deleteById");
      if (failure != null) throw failure;
      return 1;
    }
  }

  /** What the database answers when a delete would leave rows referring to what was deleted. */
  private static DataIntegrityViolationException foreignKeyViolation(String constraint) {
    PSQLException cause =
        new PSQLException(
            new ServerErrorMessage(
                "SERROR\0C23503\0Mupdate or delete violates foreign key constraint\0n"
                    + constraint
                    + "\0"));
    return new DataIntegrityViolationException(
        "could not execute statement", new RuntimeException(cause));
  }

  private static void assertRefused(String message, Runnable call) {
    RpcException error = assertThrows(RpcException.class, call::run);
    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertEquals(message, error.getMessage());
  }

  private static DeletePostRequest deletePost() {
    return DeletePostRequest.newBuilder().setId(ID.toString()).build();
  }

  private static DeleteSuperGroupRequest deleteSuperGroup() {
    return DeleteSuperGroupRequest.newBuilder().setId(ID.toString()).build();
  }

  private static DeleteSuperGroupTypeRequest deleteType() {
    return DeleteSuperGroupTypeRequest.newBuilder().setType("committee").build();
  }

  private static RemoveAllowedCidRequest removeCid() {
    return RemoveAllowedCidRequest.newBuilder().setCid("tester").build();
  }
}

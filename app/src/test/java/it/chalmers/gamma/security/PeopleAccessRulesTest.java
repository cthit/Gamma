package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.protobuf.Descriptors.MethodDescriptor;
import com.google.protobuf.Descriptors.ServiceDescriptor;
import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.rpc.v1.People;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * What only admins see or do of people and posts is turned away for everyone else by its rule,
 * before anything of the call is read, as for groups and clients.
 */
class PeopleAccessRulesTest {

  /** Methods that need an admin who signed in recently. */
  private static final Set<String> RECENT_ADMIN =
      Set.of(
          "PeopleService/GetUserForEdit", "PeopleService/UpdateUser", "PeopleService/ResetSignIn");

  /** Methods that need an admin. */
  private static final Set<String> ADMIN =
      Set.of(
          "PeopleService/GetUserAccount",
          "PeopleService/CreateUser",
          "PeopleService/SetUserLocked",
          "PeopleService/DeleteUser",
          "PostService/CreatePost",
          "PostService/UpdatePost",
          "PostService/DeletePost",
          "PostService/SetPostOrder");

  @Test
  void everyMethodThatOnlyAdminsMayUseHasAnAdminRule() {
    int methods = 0;
    for (ServiceDescriptor service : People.getDescriptor().getServices()) {
      for (MethodDescriptor method : service.getMethods()) {
        methods++;
        String name = service.getName() + "/" + method.getName();
        String path = RpcDispatcher.PATH + service.getFullName() + "/" + method.getName();
        // The first rule that matches decides.
        String rule =
            matches(RpcAccessRules.PEOPLE_RECENT_ADMIN_METHODS, path)
                ? "recent admin"
                : matches(RpcAccessRules.PEOPLE_ADMIN_METHODS, path)
                    ? "admin"
                    : matches(RpcAccessRules.PEOPLE_MEMBER_METHODS, path) ? "member" : "none";
        String expected =
            RECENT_ADMIN.contains(name)
                ? "recent admin"
                : ADMIN.contains(name) ? "admin" : "member";
        assertEquals(expected, rule, name);
      }
    }
    // ListPeople, GetPerson, ListPosts and GetPost are for everyone signed in.
    assertEquals(RECENT_ADMIN.size() + ADMIN.size() + 4, methods);
  }

  private static boolean matches(List<String> patterns, String path) {
    return patterns.stream()
        .anyMatch(pattern ->
            pattern.endsWith("/*")
                ? path.startsWith(pattern.substring(0, pattern.length() - 1))
                : path.equals(pattern));
  }
}

package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.Descriptors.MethodDescriptor;
import com.google.protobuf.Descriptors.ServiceDescriptor;
import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.rpc.v1.Groups;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GroupsAccessRulesTest {

  private static final Set<String> ADMIN_ONLY =
      Set.of(
          "GroupsService/GetGroupFormOptions",
          "GroupsService/SuggestNextGroup",
          "GroupsService/CreateGroup",
          "GroupsService/UpdateGroup",
          "GroupsService/DeleteGroup",
          "SuperGroupsService/ListAlumniLinks",
          "SuperGroupsService/ReviewAlumniSuggestion",
          "SuperGroupsService/CreateSuperGroup",
          "SuperGroupsService/UpdateSuperGroup",
          "SuperGroupsService/DeleteSuperGroup",
          "SuperGroupTypesService/ListSuperGroupTypes",
          "SuperGroupTypesService/GetSuperGroupType",
          "SuperGroupTypesService/CreateSuperGroupType",
          "SuperGroupTypesService/DeleteSuperGroupType");

  @Test
  void everyMethodHasOneRuleAndChangesAreForAdmins() {
    int methods = 0;
    for (ServiceDescriptor service : Groups.getDescriptor().getServices()) {
      for (MethodDescriptor method : service.getMethods()) {
        methods++;
        String name = service.getName() + "/" + method.getName();
        String path = RpcDispatcher.PATH + service.getFullName() + "/" + method.getName();
        boolean admin = matches(RpcAccessRules.GROUPS_ADMIN_METHODS, path);
        boolean member = matches(RpcAccessRules.GROUPS_MEMBER_METHODS, path);
        assertTrue(admin != member, name + " must have exactly one rule");
        assertEquals(ADMIN_ONLY.contains(name), admin, name);
      }
    }
    assertEquals(ADMIN_ONLY.size() + 6, methods);
  }

  private static boolean matches(List<String> patterns, String path) {
    return patterns.stream()
        .anyMatch(pattern ->
            pattern.endsWith("/*")
                ? path.startsWith(pattern.substring(0, pattern.length() - 1))
                : path.equals(pattern));
  }
}

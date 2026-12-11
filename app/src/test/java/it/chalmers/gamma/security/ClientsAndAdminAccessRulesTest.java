package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.Descriptors.MethodDescriptor;
import com.google.protobuf.Descriptors.ServiceDescriptor;
import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.rpc.v1.Admin;
import it.chalmers.gamma.rpc.v1.Clients;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * What only admins see or do of clients, api keys and the admin pages is turned away for everyone
 * else by its rule, before anything of the call is read, as for groups and people.
 */
class ClientsAndAdminAccessRulesTest {

  /** Methods of clients and api keys that only admins may use. */
  private static final Set<String> CLIENTS_ADMIN =
      Set.of(
          "ClientsService/ListOfficialClients",
          "ClientsService/ListUserClients",
          "ClientsService/CreateOfficialClient",
          "ApiKeysService/ListApiKeys",
          "ApiKeysService/ListApiKeyTypes",
          "ApiKeysService/CreateApiKey",
          "ApiKeysService/DeleteApiKey",
          "ApiKeysService/SetApiKeyInfoSettings",
          "ApiKeysService/SetApiKeyAccountScaffoldSettings");

  @Test
  void everyMethodOfClientsThatOnlyAdminsMayUseHasAnAdminRule() {
    int members = 0;
    for (String method : methods(Clients.getDescriptor())) {
      String path = path(method);
      // The first rule that matches decides.
      String rule =
          matches(RpcAccessRules.CLIENTS_ADMIN_METHODS, path)
              ? "admin"
              : matches(RpcAccessRules.CLIENTS_MEMBER_METHODS, path) ? "member" : "none";
      String expected = CLIENTS_ADMIN.contains(method) ? "admin" : "member";
      assertEquals(expected, rule, method);
      if (expected.equals("member")) {
        members++;
      }
    }
    // GetClient, GetClientFormOptions, ListMyClients, CreateMyClient, ResetClientSecret,
    // DeleteClient, the three authority methods, GetApiKey and ResetApiKeyToken are for admins and
    // the client's owner, which the facades check.
    assertEquals(11, members);
  }

  @Test
  void everyMethodOfTheAdminPagesHasAnAdminRule() {
    for (String method : methods(Admin.getDescriptor())) {
      String path = path(method);
      String rule =
          matches(RpcAccessRules.ADMIN_RECENT_METHODS, path)
              ? "recent admin"
              : matches(RpcAccessRules.ADMIN_METHODS, path) ? "admin" : "none";
      assertEquals(method.startsWith("AdminService/") ? "recent admin" : "admin", rule, method);
    }
  }

  private static List<String> methods(FileDescriptor file) {
    return file.getServices().stream()
        .flatMap((ServiceDescriptor service) ->
            service.getMethods().stream()
                .map((MethodDescriptor method) -> service.getName() + "/" + method.getName()))
        .toList();
  }

  private static String path(String method) {
    return RpcDispatcher.PATH + "gamma.web.v1." + method;
  }

  private static boolean matches(List<String> patterns, String path) {
    return patterns.stream()
        .anyMatch(pattern ->
            pattern.endsWith("/*")
                ? path.startsWith(pattern.substring(0, pattern.length() - 1))
                : path.equals(pattern));
  }
}

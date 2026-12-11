package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.rpc.v1.AdminPageUser;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The lists of everyone with a checkbox each, on the admins and GDPR pages. */
final class AdminPageUsers {

  private AdminPageUsers() {}

  /** Everyone, the checked first, then by nick. */
  static List<AdminPageUser> of(List<UserFacade.UserDTO> users, Collection<UUID> checked) {
    Set<UUID> checkedIds = Set.copyOf(checked);
    return users.stream()
        .sorted(
            Comparator.<UserFacade.UserDTO, Boolean>comparing(
                    user -> !checkedIds.contains(user.id()))
                .thenComparing(UserFacade.UserDTO::nick, String.CASE_INSENSITIVE_ORDER))
        .map(user ->
            AdminPageUser.newBuilder()
                .setId(user.id().toString())
                .setCid(user.cid())
                .setNick(user.nick())
                .setFirstName(user.firstName())
                .setLastName(user.lastName())
                .setChecked(checkedIds.contains(user.id()))
                .build())
        .toList();
  }

  /** The ids of the checked users of a request, from its field {@code field}. */
  static List<UUID> ids(String field, List<String> userIds) {
    Set<UUID> ids = new LinkedHashSet<>();
    for (String id : userIds) {
      try {
        ids.add(UUID.fromString(id));
      } catch (IllegalArgumentException e) {
        throw RpcException.invalidField(field, "Not a user");
      }
    }
    return List.copyOf(ids);
  }
}

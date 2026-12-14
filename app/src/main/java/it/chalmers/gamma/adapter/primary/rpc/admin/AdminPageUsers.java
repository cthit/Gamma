package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.rpc.v1.AdminPageUser;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class AdminPageUsers {

  private AdminPageUsers() {}

  static List<AdminPageUser> of(List<PublicProfile> users, Collection<UUID> checked) {
    Set<UUID> checkedIds = Set.copyOf(checked);
    return users.stream()
        .sorted(
            Comparator.<PublicProfile, Boolean>comparing(user -> !checkedIds.contains(user.id()))
                .thenComparing(PublicProfile::nick, String.CASE_INSENSITIVE_ORDER))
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

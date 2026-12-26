package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.rpc.v1.AdminPageUser;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The pages where an administrator ticks people in a list of everyone. */
final class AdminPageUsers {
  private AdminPageUsers() {}

  /** Those who are ticked come first. */
  static List<AdminPageUser> of(List<PublicProfile> users, Set<UserId> ticked) {
    return users.stream()
        .map(user ->
            AdminPageUser.newBuilder()
                .setId(user.id().toString())
                .setCid(user.cid())
                .setNick(user.nick())
                .setFirstName(user.firstName())
                .setLastName(user.lastName())
                .setChecked(ticked.contains(new UserId(user.id())))
                .build())
        .sorted(
            Comparator.comparing((AdminPageUser user) -> !user.getChecked())
                .thenComparing(AdminPageUser::getNick, String.CASE_INSENSITIVE_ORDER))
        .toList();
  }

  static Set<UserId> ids(String field, List<String> ids) {
    var users = new LinkedHashSet<UserId>();
    for (String id : ids) {
      users.add(new UserId(Id.parse(id, () -> Refusal.field(field, "Not a user"))));
    }
    return users;
  }
}

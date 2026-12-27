package it.chalmers.gamma.app.accountscaffold;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import java.util.List;
import java.util.UUID;

public interface AccountScaffoldQueries {
  List<SuperGroup> superGroups(ApiKeyId key);

  List<User> managedUsers(ApiKeyId key);

  List<ProvisionUser> provisionUsers(ApiKeyId key);

  record Post(UUID postId, String svText, String enText, String emailPrefix) {}

  record User(String email, String cid, String firstName, String lastName, String nick) {}

  record ProvisionUser(
      UUID id,
      String cid,
      String email,
      String firstName,
      String lastName,
      String nick,
      boolean locked) {}

  record Assignment(Post post, User user) {}

  record Group(String name, String prettyName, List<Assignment> members) {
    public Group {
      members = List.copyOf(members);
    }
  }

  record SuperGroup(
      String name, String prettyName, String type, List<Group> groups, boolean useManagedAccount) {
    public SuperGroup {
      groups = List.copyOf(groups);
    }
  }
}

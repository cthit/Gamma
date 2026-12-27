package it.chalmers.gamma.app.directory;

import static it.chalmers.gamma.app.apikey.domain.ApiKeyScope.*;
import static it.chalmers.gamma.app.authentication.AccessGuard.hasScope;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ApiDirectory {
  private final AccessGuard access;
  private final ApiDirectoryQueries queries;

  public ApiDirectory(AccessGuard access, ApiDirectoryQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public List<PublicProfile> users(Integer acceptanceYear) {
    access.requireScope(DIRECTORY_READ);
    return queries.users(acceptanceYear);
  }

  public Optional<PublicProfile> user(UUID id) {
    access.requireScope(PROFILES_READ);
    return queries.user(id);
  }

  public Optional<List<ApiDirectoryQueries.Membership>> userGroups(UUID userId, Boolean active) {
    ApiKeyId key = access.requireScope(MEMBERSHIPS_READ).keyId();
    return queries.userGroups(userId, key, active);
  }

  public Optional<List<ApiDirectoryQueries.Membership>> userGroupsForClient(
      UUID userId, Boolean active) {
    access.requireClient();
    return queries.userGroupsUnfiltered(userId, active);
  }

  public List<String> superGroupTypes() {
    ApiKeyId key = access.requireScope(SUPER_GROUPS_READ).keyId();
    return queries.superGroupTypes(key);
  }

  public List<ApiDirectoryQueries.SuperGroupView> superGroups(String type) {
    ApiKeyId key = access.requireScope(SUPER_GROUPS_READ).keyId();
    return queries.superGroups(key, type);
  }

  public Optional<ApiDirectoryQueries.SuperGroupView> superGroup(UUID id) {
    ApiKeyId key = access.requireScope(SUPER_GROUPS_READ).keyId();
    return queries.superGroup(key, id);
  }

  public List<ApiDirectoryQueries.GroupView> groups(
      UUID superGroupId, String type, Boolean active) {
    ApiKeyId key = access.requireScope(GROUPS_READ).keyId();
    return queries.groups(key, superGroupId, type, active);
  }

  public Optional<ApiDirectoryQueries.GroupView> group(UUID id) {
    ApiKeyId key = access.requireScope(GROUPS_READ).keyId();
    return queries.group(key, id);
  }

  public Optional<List<ApiDirectoryQueries.GroupView>> groupsForSuperGroup(
      UUID superGroupId, Boolean active) {
    ApiKeyId key = access.requireScope(GROUPS_READ).keyId();
    if (queries.superGroup(key, superGroupId).isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(queries.groups(key, superGroupId, null, active));
  }

  public Optional<List<RosterEntry>> groupMembers(UUID groupId) {
    ApiKeyId key = access.requireScope(MEMBERSHIPS_READ, PROFILES_READ).keyId();
    return queries.groupMembers(key, groupId);
  }

  public Optional<List<ApiDirectoryQueries.SuperGroupMemberView>> superGroupMembers(
      UUID superGroupId, Boolean active) {
    ApiKeyId key = access.requireScope(MEMBERSHIPS_READ, PROFILES_READ).keyId();
    return queries.superGroupMembers(key, superGroupId, active);
  }

  public List<ApiDirectoryQueries.SuperGroupTreeView> superGroupTree(String type, Boolean active) {
    ApiKeyId key =
        access
            .requireScope(SUPER_GROUPS_READ, GROUPS_READ, MEMBERSHIPS_READ, PROFILES_READ)
            .keyId();
    return queries.superGroupTree(key, type, active);
  }

  public List<PostSummary> posts() {
    access.requireEither(hasScope(GROUPS_READ), hasScope(MEMBERSHIPS_READ));
    return queries.posts();
  }
}

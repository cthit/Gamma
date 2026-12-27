package it.chalmers.gamma.app.client;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.AuthoritySuperGroupPost;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.directory.DirectoryReferences;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientAuthorityFacade {

  private final AccessGuard accessGuard;
  private final ClientAuthorityRepository clientAuthorityRepository;
  private final ClientGrants grants;
  private final PublicProfiles profiles;
  private final DirectoryReferences directory;

  public ClientAuthorityFacade(
      AccessGuard accessGuard,
      ClientAuthorityRepository clientAuthorityRepository,
      ClientGrants grants,
      PublicProfiles profiles,
      DirectoryReferences directory) {
    this.accessGuard = accessGuard;
    this.clientAuthorityRepository = clientAuthorityRepository;
    this.grants = grants;
    this.profiles = profiles;
    this.directory = directory;
  }

  @Transactional(rollbackFor = Exception.class)
  public void create(UUID clientUid, String name, AuthorityMembers members)
      throws ClientAuthorityRepository.ClientAuthorityAlreadyExistsException,
          MemberNotFoundException {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    AuthorityName authorityName = new AuthorityName(name);
    this.clientAuthorityRepository.create(uid, authorityName);
    var authority = members.assignTo(uid, authorityName);
    details(List.of(authority)).validate(authority);
    clientAuthorityRepository.save(authority, List.of());
  }

  public void delete(UUID clientUid, String name) throws ClientAuthorityNotFoundException {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    try {
      this.clientAuthorityRepository.delete(uid, new AuthorityName(name));
    } catch (ClientAuthorityRepository.ClientAuthorityNotFoundException e) {
      throw new ClientAuthorityNotFoundException();
    }
  }

  @Transactional(rollbackFor = Exception.class)
  public void setMembers(
      UUID clientUid, String name, AuthorityMembers loaded, AuthorityMembers members)
      throws ClientAuthorityNotFoundException, MemberNotFoundException {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    Authority authority =
        this.clientAuthorityRepository
            .lock(uid, new AuthorityName(name))
            .orElseThrow(ClientAuthorityNotFoundException::new);
    var updated = members.assignTo(uid, authority.name());
    var references = details(List.of(authority, updated));
    var visible = references.visibleUsers(authority);
    if (!AuthorityMembers.of(authority, visible).sameAs(loaded))
      throw new StaleDomainObjectException();
    references.validate(updated);
    clientAuthorityRepository.save(updated, visible);
  }

  private AuthorityDetails details(List<Authority> authorities) {
    return AuthorityDetails.load(authorities, directory, profiles);
  }

  private static <T> List<T> distinct(List<T> values) {
    return values.stream().filter(Objects::nonNull).distinct().toList();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<ClientAuthorityDTO> getAll(UUID clientUid) {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    var authorities = this.clientAuthorityRepository.getAllByClient(uid);

    var details = details(authorities);
    return authorities.stream().map(details::describe).toList();
  }

  public List<String> getClientAuthorities() {
    ClientUid client = accessGuard.requireClient();

    return this.clientAuthorityRepository.names(client).stream().map(AuthorityName::value).toList();
  }

  public List<String> getUserAuthorities(UUID userId) {
    ClientUid client = accessGuard.requireClient();

    return this.clientAuthorityRepository.getAllByUser(client, new UserId(userId)).stream()
        .map(AuthorityName::value)
        .toList();
  }

  public Optional<List<String>> getApprovedUserAuthorities(UUID userId) {
    ClientUid client = accessGuard.requireClient();
    UserId user = new UserId(userId);
    if (!this.grants.isApprovedByUser(user, client)) {
      return Optional.empty();
    }
    if (this.profiles.publicProfile(user).isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        this.clientAuthorityRepository.getAllByUser(client, user).stream()
            .map(AuthorityName::value)
            .toList());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Optional<ClientAuthorityDTO> getClientAuthority(String name) {
    ClientUid client = accessGuard.requireClient();
    AuthorityName authorityName;

    try {
      authorityName = new AuthorityName(name);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }

    return this.clientAuthorityRepository
        .get(client, authorityName)
        .map(authority -> describeForClientSelf(client, authority));
  }

  private ClientAuthorityDTO describeForClientSelf(ClientUid client, Authority authority) {
    var details = details(List.of(authority));
    var base = details.describe(authority);
    boolean alreadyFilteredByConsent =
        !(accessGuard.actor() instanceof it.chalmers.gamma.app.authentication.Actor.Api api
            && api.hasScope(it.chalmers.gamma.app.apikey.domain.ApiKeyScope.PROFILES_READ));
    if (alreadyFilteredByConsent) {
      return base;
    }
    var userIds =
        base.users().stream()
            .map(profile -> new UserId(profile.id()))
            .collect(java.util.stream.Collectors.toSet());
    var approved =
        userIds.isEmpty() ? Set.<UserId>of() : this.grants.approvedUsers(userIds, client);
    var filteredUsers =
        base.users().stream()
            .filter(profile -> approved.contains(new UserId(profile.id())))
            .toList();
    return new ClientAuthorityDTO(
        base.clientUid(),
        base.authorityName(),
        base.superGroups(),
        base.superGroupPosts(),
        filteredUsers);
  }

  public record ClientAuthorityDTO(
      UUID clientUid,
      String authorityName,
      List<SuperGroupSummary> superGroups,
      List<SuperGroupPostDTO> superGroupPosts,
      List<PublicProfile> users) {}

  public record SuperGroupPostDTO(SuperGroupSummary superGroup, PostSummary post) {}

  public record AuthorityMembers(
      List<UUID> superGroupIds, List<SuperGroupPostIds> superGroupPosts, List<UUID> userIds) {

    public AuthorityMembers {
      superGroupIds = superGroupIds == null ? List.of() : superGroupIds;
      superGroupPosts = superGroupPosts == null ? List.of() : superGroupPosts;
      userIds = userIds == null ? List.of() : userIds;
    }

    Authority assignTo(ClientUid client, AuthorityName name) {
      return new Authority(
          client,
          name,
          distinct(superGroupIds).stream().map(SuperGroupId::new).toList(),
          distinct(superGroupPosts).stream()
              .map(pair ->
                  new AuthoritySuperGroupPost(
                      new SuperGroupId(pair.superGroupId()), new PostId(pair.postId())))
              .toList(),
          distinct(userIds).stream().map(UserId::new).toList());
    }

    static AuthorityMembers of(Authority authority, List<UserId> visible) {
      return new AuthorityMembers(
          authority.superGroups().stream().map(SuperGroupId::value).toList(),
          authority.superGroupPosts().stream()
              .map(superGroupPost ->
                  new SuperGroupPostIds(
                      superGroupPost.superGroup().value(), superGroupPost.post().value()))
              .toList(),
          visible.stream().map(UserId::value).toList());
    }

    boolean sameAs(AuthorityMembers other) {
      return Set.copyOf(this.superGroupIds).equals(Set.copyOf(other.superGroupIds))
          && Set.copyOf(this.superGroupPosts).equals(Set.copyOf(other.superGroupPosts))
          && Set.copyOf(this.userIds).equals(Set.copyOf(other.userIds));
    }
  }

  public record SuperGroupPostIds(UUID superGroupId, UUID postId) {}

  public static class ClientAuthorityNotFoundException extends Exception {}

  public abstract static sealed class MemberNotFoundException extends Exception
      permits SuperGroupNotFoundException, PostNotFoundException, UserNotFoundException {}

  public static final class SuperGroupNotFoundException extends MemberNotFoundException {}

  public static final class PostNotFoundException extends MemberNotFoundException {}

  public static final class UserNotFoundException extends MemberNotFoundException {}
}

package it.chalmers.gamma.clients;

import static it.chalmers.gamma.access.AccessGuard.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.SuperGroupSummary;
import it.chalmers.gamma.groups.SuperGroups;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.StaleDomainObjectException;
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
  private final Profiles profiles;
  private final SuperGroups superGroups;
  private final Posts posts;

  public ClientAuthorityFacade(
      AccessGuard accessGuard,
      ClientAuthorityRepository clientAuthorityRepository,
      Profiles profiles,
      SuperGroups superGroups,
      Posts posts) {
    this.accessGuard = accessGuard;
    this.clientAuthorityRepository = clientAuthorityRepository;
    this.profiles = profiles;
    this.superGroups = superGroups;
    this.posts = posts;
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
    return AuthorityDetails.load(authorities, superGroups, posts, profiles);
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
        .map(authority -> details(List.of(authority)).describe(authority));
  }

  public record ClientAuthorityDTO(
      UUID clientUid,
      String authorityName,
      List<SuperGroupSummary> superGroups,
      List<SuperGroupPostDTO> superGroupPosts,
      List<PublicProfile> users) {}

  public record SuperGroupPostDTO(SuperGroupSummary superGroup, Post post) {}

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

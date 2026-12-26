package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.directory.UserProfiles;
import it.chalmers.gamma.groups.GroupCatalog;
import it.chalmers.gamma.groups.GroupSummary;
import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.groups.SuperGroupFacade;
import it.chalmers.gamma.groups.SuperGroupSummary;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rest.PublicApi;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

/**
 * What a client can ask with its API key. It only learns about people who have approved it.
 *
 * <p>The records here are the answers. Their names and order are public.
 */
@PublicApi
@RequestMapping("/api/client/v1")
public class ClientApiController {

  record ApiSuperGroup(
      UUID id,
      String name,
      String prettyName,
      String type,
      String svDescription,
      String enDescription) {
    ApiSuperGroup(SuperGroupSummary superGroup) {
      this(
          superGroup.id(),
          superGroup.name(),
          superGroup.prettyName(),
          superGroup.type(),
          superGroup.svDescription(),
          superGroup.enDescription());
    }
  }

  record ApiGroup(UUID id, String name, String prettyName, ApiSuperGroup superGroup) {
    ApiGroup(GroupSummary group) {
      this(group.id(), group.name(), group.prettyName(), new ApiSuperGroup(group.superGroup()));
    }
  }

  record ApiPost(UUID id, int version, String svName, String enName) {
    ApiPost(Post post) {
      this(post.id(), post.version(), post.svName(), post.enName());
    }
  }

  record ApiMembership(
      UUID id, String name, String prettyName, ApiSuperGroup superGroup, ApiPost post) {
    ApiMembership(GroupSummary group, Post post) {
      this(
          group.id(),
          group.name(),
          group.prettyName(),
          new ApiSuperGroup(group.superGroup()),
          new ApiPost(post));
    }
  }

  record ApiUser(
      String cid, String nick, String firstName, String lastName, UUID id, int acceptanceYear) {
    ApiUser(PublicProfile user) {
      this(
          user.cid(),
          user.nick(),
          user.firstName(),
          user.lastName(),
          user.id(),
          user.acceptanceYear());
    }
  }

  record ApiSuperGroupPost(ApiSuperGroup superGroup, ApiPost post) {
    ApiSuperGroupPost(Authority.PostIn pair) {
      this(new ApiSuperGroup(pair.superGroup()), new ApiPost(pair.post()));
    }
  }

  record ApiAuthority(
      String name,
      List<ApiSuperGroup> superGroups,
      List<ApiSuperGroupPost> superGroupPosts,
      List<ApiUser> users) {
    ApiAuthority(Authority authority) {
      this(
          authority.name(),
          authority.superGroups().stream().map(ApiSuperGroup::new).toList(),
          authority.posts().stream().map(ApiSuperGroupPost::new).toList(),
          authority.people().stream().map(ApiUser::new).toList());
    }
  }

  private final UserProfiles profiles;
  private final Approvals approvals;
  private final GroupCatalog groups;
  private final SuperGroupFacade superGroups;
  private final Authorities authorities;

  ClientApiController(
      UserProfiles profiles,
      Approvals approvals,
      GroupCatalog groups,
      SuperGroupFacade superGroups,
      Authorities authorities) {
    this.profiles = profiles;
    this.approvals = approvals;
    this.groups = groups;
    this.superGroups = superGroups;
    this.authorities = authorities;
  }

  @GetMapping("/groups")
  List<ApiGroup> getGroups() {
    requireClient();
    return this.groups.groups().stream().map(ApiGroup::new).toList();
  }

  @GetMapping("/superGroups")
  List<ApiSuperGroup> getSuperGroups() {
    requireClient();
    return this.superGroups.getAll().stream().map(ApiSuperGroup::new).toList();
  }

  /** Refuses API keys of other types. */
  private static void requireClient() {
    Caller.client();
  }

  @GetMapping("/users")
  List<ApiUser> getUsers() {
    return this.approvals.people(Caller.client()).stream().map(ApiUser::new).toList();
  }

  @GetMapping("/users/{id}")
  ApiUser getUser(@PathVariable("id") UUID id) {
    return new ApiUser(approving(() -> this.profiles.forApiKey(id)));
  }

  @GetMapping("/groups/for/{id}")
  List<ApiMembership> getGroupsForUser(@PathVariable("id") UUID id) {
    return approving(() -> this.profiles.withGroupsForApiKey(id)).groups().stream()
        .map(membership -> new ApiMembership(membership.group(), membership.post()))
        .toList();
  }

  /** Whether someone does not exist or has not approved the client, the answer is the same. */
  private static <T> T approving(Supplier<Optional<T>> person) {
    try {
      return person.get().orElseThrow(() -> notFound("User Not Found Or Unauthorized"));
    } catch (Refusal notApproved) {
      throw notFound("User Not Found Or Unauthorized");
    }
  }

  private static ResponseStatusException notFound(String message) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
  }

  @GetMapping("/authorities")
  List<String> getAuthorities() {
    return this.authorities.names(Caller.client());
  }

  @GetMapping("/authorities/{name}")
  ApiAuthority getAuthority(@PathVariable("name") String name) {
    return this.authorities
        .find(Caller.client(), name)
        .map(ApiAuthority::new)
        .orElseThrow(() -> notFound("Authority Not Found"));
  }

  @GetMapping("/authorities/for/{id}")
  List<String> getAuthoritiesOfUser(@PathVariable("id") UUID id) {
    return this.authorities.namesOf(new UserId(id), Caller.client());
  }
}

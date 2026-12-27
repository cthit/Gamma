package it.chalmers.gamma.adapter.primary.api.client;

import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.client.ClientApprovalFacade;
import it.chalmers.gamma.app.client.ClientAuthorityFacade;
import it.chalmers.gamma.app.directory.ApiDirectory;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.UserProfiles;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(ClientApiV1Controller.URI)
public class ClientApiV1Controller {

  public static final String URI = "/api/client/v1";

  private final UserProfiles profiles;
  private final ClientApprovalFacade approvals;
  private final ApiDirectory directory;
  private final ClientAuthorityFacade clientAuthorityFacade;
  private final AccessGuard accessGuard;

  public ClientApiV1Controller(
      UserProfiles profiles,
      ClientApprovalFacade approvals,
      ApiDirectory directory,
      ClientAuthorityFacade clientAuthorityFacade,
      AccessGuard accessGuard) {
    this.profiles = profiles;
    this.approvals = approvals;
    this.directory = directory;
    this.clientAuthorityFacade = clientAuthorityFacade;
    this.accessGuard = accessGuard;
  }

  record ClientV1SuperGroup(
      UUID id,
      String name,
      String prettyName,
      String type,
      String svDescription,
      String enDescription) {
    ClientV1SuperGroup(SuperGroupSummary superGroup) {
      this(
          superGroup.id(),
          superGroup.name(),
          superGroup.prettyName(),
          superGroup.type(),
          superGroup.svDescription(),
          superGroup.enDescription());
    }
  }

  record ClientV1Post(UUID id, int version, String svName, String enName) {
    public ClientV1Post(PostSummary post) {
      this(post.id(), post.version(), post.svName(), post.enName());
    }
  }

  record ClientV1UserGroup(
      UUID id, String name, String prettyName, ClientV1SuperGroup superGroup, ClientV1Post post) {
    ClientV1UserGroup(UserProfiles.Membership userGroup) {
      this(
          userGroup.group().id(),
          userGroup.group().name(),
          userGroup.group().prettyName(),
          new ClientV1SuperGroup(userGroup.group().superGroup()),
          new ClientV1Post(userGroup.post()));
    }
  }

  record ClientV1User(
      String cid, String nick, String firstName, String lastName, UUID id, int acceptanceYear) {
    ClientV1User(PublicProfile user) {
      this(
          user.cid(),
          user.nick(),
          user.firstName(),
          user.lastName(),
          user.id(),
          user.acceptanceYear());
    }
  }

  record ClientV1Group(UUID id, String name, String prettyName, ClientV1SuperGroup superGroup) {
    ClientV1Group(GroupSummary group) {
      this(
          group.id(), group.name(), group.prettyName(), new ClientV1SuperGroup(group.superGroup()));
    }
  }

  record ClientV1SuperGroupPost(ClientV1SuperGroup superGroup, ClientV1Post post) {
    ClientV1SuperGroupPost(ClientAuthorityFacade.SuperGroupPostDTO superGroupPost) {
      this(
          new ClientV1SuperGroup(superGroupPost.superGroup()),
          new ClientV1Post(superGroupPost.post()));
    }
  }

  record ClientV1Authority(
      String name,
      List<ClientV1SuperGroup> superGroups,
      List<ClientV1SuperGroupPost> superGroupPosts,
      List<ClientV1User> users) {
    ClientV1Authority(ClientAuthorityFacade.ClientAuthorityDTO authority) {
      this(
          authority.authorityName(),
          authority.superGroups().stream().map(ClientV1SuperGroup::new).toList(),
          authority.superGroupPosts().stream().map(ClientV1SuperGroupPost::new).toList(),
          authority.users().stream().map(ClientV1User::new).toList());
    }
  }

  @GetMapping("/groups")
  List<ClientV1Group> getGroups() {
    return directory.groups(null, null, null).stream()
        .map(view -> new ClientV1Group(view.summary()))
        .toList();
  }

  @GetMapping("/superGroups")
  List<ClientV1SuperGroup> getSuperGroups() {
    return this.directory.superGroups(null).stream()
        .map(view -> new ClientV1SuperGroup(view.summary()))
        .toList();
  }

  @GetMapping("/users")
  List<ClientV1User> getUsersForClient() {
    return this.approvals.getAllByClientAccepting().stream().map(ClientV1User::new).toList();
  }

  @GetMapping("/users/{id}")
  ClientV1User getUser(@PathVariable("id") UUID id) {
    Optional<PublicProfile> maybeUser;

    try {
      maybeUser = this.profiles.forApiKey(id);
    } catch (AccessGuard.AccessDeniedException e) {
      if (isClientSelfCaller()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User Not Found Or Unauthorized");
      }
      throw e;
    }

    if (maybeUser.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User Not Found Or Unauthorized");
    }

    return maybeUser.map(ClientV1User::new).get();
  }

  @GetMapping("/groups/for/{id}")
  List<ClientV1UserGroup> getGroupsForUser(@PathVariable("id") UUID id) {
    Optional<List<UserProfiles.Membership>> maybeGroups;

    try {
      maybeGroups = this.profiles.groupsForApiKey(id);
    } catch (AccessGuard.AccessDeniedException e) {
      if (isClientSelfCaller()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User Not Found Or Unauthorized");
      }
      throw e;
    }

    if (maybeGroups.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User Not Found Or Unauthorized");
    }

    return maybeGroups.get().stream().map(ClientV1UserGroup::new).toList();
  }

  @GetMapping("/authorities")
  public List<String> getClientAuthorities() {
    return this.clientAuthorityFacade.getClientAuthorities();
  }

  @GetMapping("/authorities/{name}")
  public ClientV1Authority getClientAuthority(@PathVariable("name") String name) {
    return this.clientAuthorityFacade
        .getClientAuthority(name)
        .map(ClientV1Authority::new)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Authority Not Found"));
  }

  @GetMapping("/authorities/for/{id}")
  public List<String> getClientAuthoritiesForUser(@PathVariable("id") UUID userId) {
    return this.clientAuthorityFacade.getUserAuthorities(userId);
  }

  private boolean isClientSelfCaller() {
    return this.accessGuard.actor() instanceof Actor.Api api
        && api.hasScope(ApiKeyScope.CLIENTS_SELF);
  }
}

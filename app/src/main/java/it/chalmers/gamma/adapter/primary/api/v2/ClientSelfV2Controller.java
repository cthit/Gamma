package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.Post;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.SuperGroup;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.User;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.UserMembership;
import it.chalmers.gamma.app.client.ClientApprovalFacade;
import it.chalmers.gamma.app.client.ClientAuthorityFacade;
import it.chalmers.gamma.app.directory.ApiDirectory;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v2/clients/self")
public class ClientSelfV2Controller {
  private final ClientApprovalFacade approvals;
  private final ClientAuthorityFacade authorities;
  private final ApiDirectory directory;

  public ClientSelfV2Controller(
      ClientApprovalFacade approvals, ClientAuthorityFacade authorities, ApiDirectory directory) {
    this.approvals = approvals;
    this.authorities = authorities;
    this.directory = directory;
  }

  @GetMapping("/users")
  public List<User> listUsers() {
    return approvals.getAllByClientAccepting().stream().map(User::from).toList();
  }

  @GetMapping("/users/{id}")
  public User getUser(@PathVariable("id") UUID id) {
    return approvals
        .getApprovedUser(id)
        .map(User::from)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
  }

  @GetMapping("/users/{id}/groups")
  public List<UserMembership> getUserGroups(
      @PathVariable("id") UUID id,
      @RequestParam(value = "active", required = false) Boolean active) {
    if (approvals.getApprovedUser(id).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
    }
    return directory
        .userGroupsForClient(id, active)
        .map(list -> list.stream().map(UserMembership::from).toList())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
  }

  @GetMapping("/users/{id}/authorities")
  public List<String> getUserAuthorities(@PathVariable("id") UUID id) {
    return authorities
        .getApprovedUserAuthorities(id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
  }

  @GetMapping("/authorities")
  public List<String> listAuthorities() {
    return authorities.getClientAuthorities();
  }

  @GetMapping("/authorities/{name}")
  public ClientAuthority getAuthority(@PathVariable("name") String name) {
    return authorities
        .getClientAuthority(name)
        .map(ClientAuthority::from)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Authority not found"));
  }

  public record SuperGroupPost(SuperGroup superGroup, Post post) {
    static SuperGroupPost from(ClientAuthorityFacade.SuperGroupPostDTO dto) {
      return new SuperGroupPost(SuperGroup.from(dto.superGroup(), null), Post.from(dto.post()));
    }
  }

  public record ClientAuthority(
      String name,
      List<SuperGroup> superGroups,
      List<SuperGroupPost> superGroupPosts,
      List<User> users) {
    static ClientAuthority from(ClientAuthorityFacade.ClientAuthorityDTO dto) {
      return new ClientAuthority(
          dto.authorityName(),
          dto.superGroups().stream().map(sg -> SuperGroup.from(sg, null)).toList(),
          dto.superGroupPosts().stream().map(SuperGroupPost::from).toList(),
          dto.users().stream().map(User::from).toList());
    }
  }
}

package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.User;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.UserMembership;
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
@RequestMapping("/api/v2/users")
public class UsersV2Controller {
  private final ApiDirectory directory;

  public UsersV2Controller(ApiDirectory directory) {
    this.directory = directory;
  }

  @GetMapping
  public List<User> listUsers(
      @RequestParam(value = "acceptanceYear", required = false) Integer acceptanceYear) {
    return directory.users(acceptanceYear).stream().map(User::from).toList();
  }

  @GetMapping("/{id}")
  public User getUser(@PathVariable("id") UUID id) {
    return directory
        .user(id)
        .map(User::from)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
  }

  @GetMapping("/{id}/groups")
  public List<UserMembership> getUserGroups(
      @PathVariable("id") UUID id,
      @RequestParam(value = "active", required = false) Boolean active) {
    return directory
        .userGroups(id, active)
        .map(list -> list.stream().map(UserMembership::from).toList())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
  }
}

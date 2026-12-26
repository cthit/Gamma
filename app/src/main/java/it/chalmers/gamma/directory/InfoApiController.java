package it.chalmers.gamma.directory;

import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rest.PublicApi;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

@PublicApi
@RequestMapping("/api/info/v1")
public class InfoApiController {

  private final InfoApi info;
  private final UserProfiles profiles;

  InfoApiController(InfoApi info, UserProfiles profiles) {
    this.info = info;
    this.profiles = profiles;
  }

  record UserWithGroups(InfoApi.User user, List<UserProfiles.Membership> groups) {}

  /** The key of a client may ask too. It is refused for people who have not approved the client. */
  @GetMapping("/users/{id}")
  UserWithGroups user(@PathVariable("id") UUID id) {
    var found =
        this.profiles
            .withGroupsForApiKey(id)
            .orElseThrow(() -> Refusal.notFound("USER_NOT_FOUND_RESPONSE"));
    return new UserWithGroups(InfoApi.User.of(found.user()), found.groups());
  }

  @GetMapping("/blob")
  List<InfoApi.SuperGroupType> everyone() {
    return this.info.everyone();
  }
}

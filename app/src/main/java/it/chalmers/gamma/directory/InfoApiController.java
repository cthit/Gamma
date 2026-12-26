package it.chalmers.gamma.directory;

import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rest.PublicApi;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

/** {@link InfoApi} over HTTP, and one person at a time. */
@PublicApi
@RequestMapping("/api/info/v1")
public class InfoApiController {

  private final InfoApi info;
  private final PeopleForApiKeys people;

  InfoApiController(InfoApi info, PeopleForApiKeys people) {
    this.info = info;
    this.people = people;
  }

  record UserWithGroups(InfoApi.User user, List<PeopleForApiKeys.Membership> groups) {}

  /** The key of a client may ask too. It is refused for people who have not approved the client. */
  @GetMapping("/users/{id}")
  UserWithGroups user(@PathVariable("id") UUID id) {
    var found =
        this.people
            .findWithGroups(id)
            .orElseThrow(() -> Refusal.notFound("USER_NOT_FOUND_RESPONSE"));
    return new UserWithGroups(InfoApi.User.of(found.user()), found.groups());
  }

  @GetMapping("/blob")
  List<InfoApi.SuperGroupType> everyone() {
    return this.info.everyone();
  }
}

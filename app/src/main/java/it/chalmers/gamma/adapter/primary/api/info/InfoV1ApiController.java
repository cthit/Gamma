package it.chalmers.gamma.adapter.primary.api.info;

import it.chalmers.gamma.adapter.primary.api.PublicApi;
import it.chalmers.gamma.app.directory.InfoDirectory;
import it.chalmers.gamma.app.directory.InfoQueries;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.UserProfiles;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

@PublicApi
@RequestMapping(InfoV1ApiController.URI)
public class InfoV1ApiController {

  public static final String URI = "/api/info/v1";

  private final InfoDirectory directory;
  private final UserProfiles profiles;

  public InfoV1ApiController(InfoDirectory directory, UserProfiles profiles) {
    this.directory = directory;
    this.profiles = profiles;
  }

  @GetMapping("/users/{id}")
  public UserWithGroups getUser(@PathVariable("id") UUID id) {
    var profile =
        this.profiles
            .withGroupsForApiKey(id)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND_RESPONSE"));
    return new UserWithGroups(new BlobUser(profile.user()), profile.groups());
  }

  public record UserWithGroups(BlobUser user, List<UserProfiles.Membership> groups) {}

  public record BlobItem(String type, List<BlobSuperGroupWithMembers> superGroups) {}

  public record BlobSuperGroupWithMembers(
      BlobSuperGroup superGroup,
      boolean hasBanner,
      boolean hasAvatar,
      List<BlobGroupMember> members) {

    public BlobSuperGroupWithMembers(InfoQueries.Membership s) {
      this(
          new BlobSuperGroup(s.superGroup()),
          s.hasBanner(),
          s.hasAvatar(),
          s.members().stream().map(BlobGroupMember::new).toList());
    }
  }

  public record BlobSuperGroup(
      UUID id,
      String name,
      String prettyName,
      String type,
      String svDescription,
      String enDescription) {

    public BlobSuperGroup(SuperGroupSummary superGroup) {
      this(
          superGroup.id(),
          superGroup.name(),
          superGroup.prettyName(),
          superGroup.type(),
          superGroup.svDescription(),
          superGroup.enDescription());
    }
  }

  public record BlobGroupMember(BlobUser user, BlobPost post, String unofficialPostName) {
    public BlobGroupMember(RosterEntry groupMember) {
      this(
          new BlobUser(groupMember.user()),
          new BlobPost(groupMember.post()),
          groupMember.unofficialPostName());
    }
  }

  public record BlobUser(
      String cid, String nick, String firstName, String lastName, UUID id, int acceptanceYear) {
    public BlobUser(PublicProfile user) {
      this(
          user.cid(),
          user.nick(),
          user.firstName(),
          user.lastName(),
          user.id(),
          user.acceptanceYear());
    }
  }

  public record BlobPost(UUID id, String svName, String enName, String emailPrefix) {
    public BlobPost(PostSummary post) {
      this(post.id(), post.svName(), post.enName(), post.emailPrefix());
    }
  }

  @GetMapping("/blob")
  public List<BlobItem> getGroups() {
    return directory.groups().stream()
        .map(item ->
            new BlobItem(
                item.type(),
                item.superGroups().stream().map(BlobSuperGroupWithMembers::new).toList()))
        .toList();
  }
}

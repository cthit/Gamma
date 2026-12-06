package it.chalmers.gamma.adapter.primary.web;

import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Everything the search dialog (search.js) searches: people, super groups with their groups, and
 * posts. Signed in users can already see all of it on the people and groups pages; the dialog
 * fetches it once and searches it in the browser, so results come as fast as you type.
 */
@RestController
public class SearchIndexController {

  private final UserFacade userFacade;
  private final GroupFacade groupFacade;
  private final SuperGroupFacade superGroupFacade;
  private final PostFacade postFacade;

  public SearchIndexController(
      UserFacade userFacade,
      GroupFacade groupFacade,
      SuperGroupFacade superGroupFacade,
      PostFacade postFacade) {
    this.userFacade = userFacade;
    this.groupFacade = groupFacade;
    this.superGroupFacade = superGroupFacade;
    this.postFacade = postFacade;
  }

  @GetMapping("/search/index")
  public ResponseEntity<SearchIndex> getIndex() {
    UUID me = null;
    boolean admin = false;
    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user) {
      me = user.gammaUser().id().value();
      admin = user.isAdmin();
    }

    Map<UUID, List<GroupFacade.GroupWithMembersDTO>> groupsBySuperGroup =
        this.groupFacade.getAllWithMembers().stream()
            .collect(Collectors.groupingBy(group -> group.superGroup().id()));

    List<SuperGroup> superGroups =
        this.superGroupFacade.getAll().stream()
            .map(superGroup ->
                new SuperGroup(
                    superGroup.id(),
                    superGroup.prettyName(),
                    superGroup.type(),
                    GroupsController.typeLabel(superGroup.type()),
                    superGroup.enDescription(),
                    groupsBySuperGroup.getOrDefault(superGroup.id(), List.of()).stream()
                        .sorted(GroupsController.NEWEST_LAST.reversed())
                        .map(Group::new)
                        .toList()))
            .toList();

    List<Person> people =
        this.userFacade.getAll().stream()
            .map(user ->
                new Person(user.id(), user.nick(), user.firstName(), user.lastName(), user.cid()))
            .toList();

    List<Post> posts =
        this.postFacade.getAll().stream()
            .sorted(Comparator.comparingInt(PostFacade.PostDTO::order))
            .map(post -> new Post(post.id(), post.enName(), post.svName(), post.emailPrefix()))
            .toList();

    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(new SearchIndex(me, admin, people, superGroups, posts));
  }

  public record SearchIndex(
      UUID me,
      boolean admin,
      List<Person> people,
      List<SuperGroup> superGroups,
      List<Post> posts) {}

  public record Person(UUID id, String nick, String firstName, String lastName, String cid) {}

  public record SuperGroup(
      UUID id,
      String name,
      String type,
      String typeLabel,
      String description,
      List<Group> groups) {}

  /** {@code name} is the full name ("digIT 2025"), {@code years} only the years ("2025"). */
  public record Group(
      UUID id,
      String name,
      String baseName,
      String years,
      Integer yearStart,
      Integer yearEnd,
      Instant createdAt,
      String avatarVersion,
      String bannerVersion,
      List<Member> members) {
    Group(GroupFacade.GroupWithMembersDTO group) {
      this(
          group.id(),
          group.prettyName(),
          group.baseName(),
          group.years(),
          group.yearStart(),
          group.yearEnd(),
          group.createdAt(),
          group.avatarVersion(),
          group.bannerVersion(),
          group.groupMembers().stream()
              .map(member ->
                  new Member(member.user().id(), member.post().id(), member.unofficialPostName()))
              .toList());
    }
  }

  public record Member(UUID user, UUID post, String unofficialPostName) {}

  public record Post(UUID id, String enName, String svName, String emailPrefix) {}
}

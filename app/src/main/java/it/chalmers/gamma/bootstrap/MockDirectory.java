package it.chalmers.gamma.bootstrap;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.GroupId;
import it.chalmers.gamma.groups.GroupYears;
import it.chalmers.gamma.groups.Groups;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.SuperGroupTypes;
import it.chalmers.gamma.groups.SuperGroups;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** People, posts, super groups and groups to try Gamma with. What there is already is left. */
@Component
class MockDirectory {
  private static final Logger LOGGER = LoggerFactory.getLogger(MockDirectory.class);

  private final People people;
  private final Posts posts;
  private final SuperGroupTypes superGroupTypes;
  private final SuperGroups superGroups;
  private final Groups groups;

  MockDirectory(
      People people,
      Posts posts,
      SuperGroupTypes superGroupTypes,
      SuperGroups superGroups,
      Groups groups) {
    this.people = people;
    this.posts = posts;
    this.superGroupTypes = superGroupTypes;
    this.superGroups = superGroups;
    this.groups = groups;
  }

  void create(MockData mock) {
    // The first administrator may already be there.
    if (!this.people.hasSeveral()) createPeople(mock.users());
    if (this.posts.list().isEmpty()) createPosts(mock.posts());
    if (this.superGroups.list().isEmpty()) createSuperGroups(mock.superGroups());
    if (!this.groups.areThereAny()) createGroups(mock.groups(), mock.superGroups());
  }

  private void createPeople(List<MockData.User> users) {
    LOGGER.info("========== USER BOOTSTRAP ==========");
    for (var user : users) {
      try {
        this.people.create(
            new NewPerson(
                new UserId(user.id()),
                new Cid(user.cid()),
                new Person.Profile(user.nick(), user.firstName(), user.lastName(), Language.EN),
                user.acceptanceYear(),
                new Email(user.cid() + "@example.org")),
            new NewPassword("password1337"));
      } catch (People.CidTaken | People.EmailTaken e) {
        LOGGER.error("Error creating user: {};", user.cid(), e);
      }
    }
    LOGGER.info(
        "Generated the users: {}", users.stream().map(MockData.User::cid).collect(joining(", ")));
    LOGGER.info("Use a cid from the row above and use the value: value to sign in");
    LOGGER.info("==========                ==========");
  }

  private void createPosts(List<MockData.Post> posts) {
    LOGGER.info("========== POST BOOTSTRAP ==========");
    for (var post : posts) this.posts.add(new PostId(post.id()), post.postName(), "");
    LOGGER.info("Posts created");
    LOGGER.info("==========                ==========");
  }

  private void createSuperGroups(List<MockData.SuperGroup> superGroups) {
    LOGGER.info("========== SUPERGROUP BOOTSTRAP ==========");
    for (var type : superGroups.stream().map(MockData.SuperGroup::type).distinct().toList()) {
      try {
        this.superGroupTypes.add(type.toLowerCase(Locale.ROOT));
      } catch (Refusal e) {
        LOGGER.error("Error creating supergroup type: {};", type, e);
      }
    }
    LOGGER.info("Supergroup types created");
    for (var superGroup : superGroups) {
      this.superGroups.create(
          new SuperGroupId(superGroup.id()),
          new SuperGroups.Details(
              superGroup.name(),
              superGroup.prettyName(),
              superGroup.type().toLowerCase(Locale.ROOT),
              Text.EMPTY,
              new SuperGroups.Link.Remove()));
    }
    LOGGER.info("Supergroups created");
    LOGGER.info("==========                      ==========");
  }

  /** Alumni groups are of a year that is over, and the others of the present one. */
  private void createGroups(List<MockData.Group> groups, List<MockData.SuperGroup> superGroups) {
    LOGGER.info("========== GROUP BOOTSTRAP ==========");
    var types =
        superGroups.stream().collect(toMap(MockData.SuperGroup::id, MockData.SuperGroup::type));
    var today = LocalDate.now(ZoneOffset.UTC);
    int activeYear = today.minusDays(1).getYear();
    int inactiveYear = today.minusDays(366).getYear();
    for (var group : groups) {
      int year =
          SuperGroupTypes.isAlumni(types.get(group.superGroupId())) ? inactiveYear : activeYear;
      this.groups.addMock(
          new GroupId(group.id()),
          new Groups.Details(
              group.name() + year,
              group.prettyName(),
              Optional.of(GroupYears.single(year)),
              new SuperGroupId(group.superGroupId()),
              group.members().stream().map(MockDirectory::member).toList()));
    }
    LOGGER.info("==========                 ==========");
  }

  private static Groups.Member member(MockData.Member member) {
    return new Groups.Member(
        new UserId(member.userId()),
        new PostId(member.postId()),
        Objects.requireNonNullElse(member.unofficialPostName(), ""));
  }
}

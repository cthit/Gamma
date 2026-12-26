package it.chalmers.gamma.bootstrap;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.Group;
import it.chalmers.gamma.groups.GroupId;
import it.chalmers.gamma.groups.GroupMember;
import it.chalmers.gamma.groups.GroupRepository;
import it.chalmers.gamma.groups.GroupYears;
import it.chalmers.gamma.groups.Name;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.groups.SuperGroup;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.SuperGroupRepository;
import it.chalmers.gamma.groups.SuperGroupType;
import it.chalmers.gamma.groups.SuperGroupTypeRepository;
import it.chalmers.gamma.groups.UnofficialPostName;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.PrettyName;
import it.chalmers.gamma.platform.Text;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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
  private final SuperGroupTypeRepository superGroupTypes;
  private final SuperGroupRepository superGroups;
  private final GroupRepository groups;

  MockDirectory(
      People people,
      Posts posts,
      SuperGroupTypeRepository superGroupTypes,
      SuperGroupRepository superGroups,
      GroupRepository groups) {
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
    if (this.superGroups.getAll().isEmpty()) createSuperGroups(mock.superGroups());
    if (this.groups.isEmpty()) createGroups(mock.groups(), mock.superGroups());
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
        this.superGroupTypes.add(new SuperGroupType(type.toLowerCase()));
      } catch (SuperGroupTypeRepository.SuperGroupTypeAlreadyExistsException e) {
        LOGGER.error("Error creating supergroup type: {};", type);
      }
    }
    LOGGER.info("Supergroup types created");
    for (var superGroup : superGroups) {
      this.superGroups.save(
          new SuperGroup(
              new SuperGroupId(superGroup.id()),
              0,
              new Name(superGroup.name()),
              new PrettyName(superGroup.prettyName()),
              new SuperGroupType(superGroup.type().toLowerCase()),
              Text.EMPTY));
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
          SuperGroupType.isAlumni(types.get(group.superGroupId())) ? inactiveYear : activeYear;
      this.groups.save(
          new Group(
              new GroupId(group.id()),
              0,
              new Name(group.name() + year),
              new PrettyName(group.prettyName()),
              Optional.of(GroupYears.single(year)),
              new SuperGroupId(group.superGroupId()),
              group.members().stream().map(MockDirectory::member).toList(),
              Optional.empty(),
              Optional.empty(),
              Instant.now()));
    }
    LOGGER.info("==========                 ==========");
  }

  private static GroupMember member(MockData.Member member) {
    return new GroupMember(
        new UserId(member.userId()),
        new PostId(member.postId()),
        new UnofficialPostName(member.unofficialPostName()));
  }
}

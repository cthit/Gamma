package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.Group;
import it.chalmers.gamma.groups.GroupId;
import it.chalmers.gamma.groups.GroupMember;
import it.chalmers.gamma.groups.GroupRepository;
import it.chalmers.gamma.groups.GroupYears;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.UnofficialPostName;
import it.chalmers.gamma.people.Name;
import it.chalmers.gamma.platform.PrettyName;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class GroupBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(GroupBootstrap.class);

  private final MockData mockData;
  private final GroupRepository groupRepository;
  private final BootstrapSettings bootstrapSettings;

  public GroupBootstrap(
      MockData mockData, GroupRepository groupRepository, BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.groupRepository = groupRepository;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createGroups() {
    if (!this.bootstrapSettings.mocking() || !this.groupRepository.isEmpty()) {
      return;
    }

    LOGGER.info("========== GROUP BOOTSTRAP ==========");

    var today = Instant.now().atZone(ZoneOffset.UTC).toLocalDate();
    int activeYear = today.minusDays(1).getYear();
    int inactiveYear = today.minusDays(366).getYear();

    mockData
        .groups()
        .forEach(mockGroup -> {
          String type =
              mockData.superGroups().stream()
                  .filter(sg -> sg.id().equals(mockGroup.superGroupId()))
                  .findFirst()
                  .orElseThrow()
                  .type();

          boolean active = !type.equalsIgnoreCase("alumni");
          int year = active ? activeYear : inactiveYear;
          Name name = new Name(mockGroup.name() + year);
          PrettyName prettyName = new PrettyName(mockGroup.prettyName());

          Group group =
              new Group(
                  new GroupId(mockGroup.id()),
                  0,
                  name,
                  prettyName,
                  Optional.of(GroupYears.single(year)),
                  new SuperGroupId(mockGroup.superGroupId()),
                  mockGroup.members().stream()
                      .map(member ->
                          new GroupMember(
                              new UserId(member.userId()),
                              new PostId(member.postId()),
                              new UnofficialPostName(member.unofficialPostName())))
                      .toList(),
                  Optional.empty(),
                  Optional.empty(),
                  Instant.now());

          this.groupRepository.save(group);
        });

    LOGGER.info("==========                 ==========");
  }
}

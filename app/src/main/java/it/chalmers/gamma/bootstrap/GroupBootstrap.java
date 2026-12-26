package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.GroupId;
import it.chalmers.gamma.groups.GroupYears;
import it.chalmers.gamma.groups.Groups;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class GroupBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(GroupBootstrap.class);

  private final MockData mockData;
  private final Groups groups;
  private final BootstrapSettings bootstrapSettings;

  public GroupBootstrap(MockData mockData, Groups groups, BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.groups = groups;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createGroups() {
    if (!this.bootstrapSettings.mocking() || this.groups.areThereAny()) {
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
          this.groups.addMock(
              new GroupId(mockGroup.id()),
              new Groups.Details(
                  mockGroup.name() + year,
                  mockGroup.prettyName(),
                  Optional.of(GroupYears.single(year)),
                  new SuperGroupId(mockGroup.superGroupId()),
                  mockGroup.members().stream()
                      .map(member ->
                          new Groups.Member(
                              new UserId(member.userId()),
                              new PostId(member.postId()),
                              Objects.requireNonNullElse(member.unofficialPostName(), "")))
                      .toList()));
        });

    LOGGER.info("==========                 ==========");
  }
}

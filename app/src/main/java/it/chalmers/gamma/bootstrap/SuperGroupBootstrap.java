package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.SuperGroupTypeList;
import it.chalmers.gamma.groups.SuperGroups;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class SuperGroupBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(SuperGroupBootstrap.class);

  private final MockData mockData;
  private final SuperGroupTypeList superGroupTypes;
  private final SuperGroups superGroups;
  private final BootstrapSettings bootstrapSettings;

  public SuperGroupBootstrap(
      MockData mockData,
      SuperGroupTypeList superGroupTypes,
      SuperGroups superGroups,
      BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.superGroupTypes = superGroupTypes;
    this.superGroups = superGroups;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createSuperGroups() {
    if (!this.bootstrapSettings.mocking() || !this.superGroups.list().isEmpty()) {
      return;
    }

    LOGGER.info("========== SUPERGROUP BOOTSTRAP ==========");

    mockData.superGroups().stream()
        .map(MockData.MockSuperGroup::type)
        .distinct()
        .forEach(type -> {
          try {
            this.superGroupTypes.add(type.toLowerCase());
          } catch (Refusal alreadyExists) {
            LOGGER.error("Error creating supergroup type: " + type + ";");
          }
        });

    LOGGER.info("Supergroup types created");

    mockData
        .superGroups()
        .forEach(mockSuperGroup -> {
          this.superGroups.create(
              new SuperGroupId(mockSuperGroup.id()),
              new SuperGroups.Details(
                  mockSuperGroup.name(),
                  mockSuperGroup.prettyName(),
                  mockSuperGroup.type().toLowerCase(),
                  Text.EMPTY,
                  new SuperGroups.Link.Remove()));
        });

    LOGGER.info("Supergroups created");

    LOGGER.info("==========                      ==========");
  }
}

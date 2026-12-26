package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Email;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class UserBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(UserBootstrap.class);

  private final MockData mockData;
  private final People userRepository;
  private final BootstrapSettings bootstrapSettings;

  public UserBootstrap(
      MockData mockData, People userRepository, BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.userRepository = userRepository;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createUsers() {
    if (!this.bootstrapSettings.mocking() || this.userRepository.hasSeveral()) {
      return;
    }

    LOGGER.info("========== USER BOOTSTRAP ==========");

    this.mockData
        .users()
        .forEach(mockUser -> {
          try {
            this.userRepository.create(
                new NewPerson(
                    new UserId(mockUser.id()),
                    new Cid(mockUser.cid()),
                    new Person.Profile(
                        mockUser.nick(), mockUser.firstName(), mockUser.lastName(), Language.EN),
                    mockUser.acceptanceYear(),
                    new Email(mockUser.cid() + "@example.org")),
                new NewPassword("password1337"));
          } catch (People.CidTaken | People.EmailTaken e) {
            e.printStackTrace();
          }
        });

    LOGGER.info(
        "Generated the users: "
            + this.mockData.users().stream()
                .map(MockData.MockUser::cid)
                .collect(Collectors.joining(", ")));
    LOGGER.info("Use a cid from the row above and use the value: value to sign in");
    LOGGER.info("==========                ==========");
  }
}

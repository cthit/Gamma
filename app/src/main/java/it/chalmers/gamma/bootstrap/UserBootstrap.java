package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.signin.UnencryptedPassword;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class UserBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(UserBootstrap.class);

  private final MockData mockData;
  private final UserRepository userRepository;
  private final BootstrapSettings bootstrapSettings;

  public UserBootstrap(
      MockData mockData, UserRepository userRepository, BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.userRepository = userRepository;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createUsers() {
    if (!this.bootstrapSettings.mocking() || this.userRepository.hasMultipleAccounts()) {
      return;
    }

    LOGGER.info("========== USER BOOTSTRAP ==========");

    this.mockData
        .users()
        .forEach(mockUser -> {
          try {
            this.userRepository.create(
                new GammaUser(
                    new UserId(mockUser.id()),
                    new Cid(mockUser.cid()),
                    new Nick(mockUser.nick()),
                    new FirstName(mockUser.firstName()),
                    new LastName(mockUser.lastName()),
                    new AcceptanceYear(mockUser.acceptanceYear()),
                    Language.EN,
                    new UserExtended(new Email(mockUser.cid() + "@example.org"), 0, false, null)),
                new UnencryptedPassword("password1337"));
          } catch (UserRepository.CidAlreadyInUseException
              | UserRepository.EmailAlreadyInUseException e) {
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

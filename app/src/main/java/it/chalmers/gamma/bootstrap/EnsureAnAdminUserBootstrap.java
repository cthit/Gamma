package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.accounts.GdprTrainedRepository;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.AdminRepository;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.signin.UnencryptedPassword;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class EnsureAnAdminUserBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(EnsureAnAdminUserBootstrap.class);

  private final UserRepository userRepository;
  private final AdminRepository adminRepository;
  private final GdprTrainedRepository gdprTrainedRepository;
  private final BootstrapSettings bootstrapSettings;
  private final boolean production;

  public EnsureAnAdminUserBootstrap(
      UserRepository userRepository,
      AdminRepository adminRepository,
      GdprTrainedRepository gdprTrainedRepository,
      BootstrapSettings bootstrapSettings,
      @Value("${application.production}") boolean production) {
    this.userRepository = userRepository;
    this.adminRepository = adminRepository;
    this.gdprTrainedRepository = gdprTrainedRepository;
    this.bootstrapSettings = bootstrapSettings;
    this.production = production;
  }

  public void ensureAnAdminUser() {
    LOGGER.info("========== ENSURE AN ADMIN BOOTSTRAP ==========");

    if (!this.bootstrapSettings.adminSetup()) {
      LOGGER.info("Administrator setup is disabled.");
      return;
    }

    if (adminRepository.hasAdminOrPendingRecovery()) {
      LOGGER.info("An administrator already exists or is recovering access.");
      return;
    }

    String admin = "admin";

    if (this.userRepository.findId(new Cid(admin)).isPresent()) {
      LOGGER.error(
          "There's no user that is admin right now, but there is a user that is named admin. "
              + "Note that there are no admin users right now and none will be created.");
      return;
    }

    String password;
    if (!production) {
      password = "password1337";
    } else {
      password =
          Tokens.generate(
              72,
              Tokens.CharacterTypes.LOWERCASE,
              Tokens.CharacterTypes.UPPERCASE,
              Tokens.CharacterTypes.NUMBERS);
    }

    UserId adminId = UserId.generate();
    String name = "admin";

    GammaUser adminUser =
        new GammaUser(
            adminId,
            new Cid(name),
            new Nick(name),
            new FirstName(name),
            new LastName(name),
            new AcceptanceYear(2018),
            Language.EN,
            new UserExtended(new Email(name + "@chalmers.it"), 0, false, null));

    try {
      this.userRepository.create(adminUser, new UnencryptedPassword(password));
    } catch (UserRepository.CidAlreadyInUseException
        | UserRepository.EmailAlreadyInUseException e) {
      LOGGER.error(e.getMessage());
      return;
    }

    this.adminRepository.setAdmin(adminUser.id(), true);
    this.gdprTrainedRepository.train(List.of(adminUser.id()));

    LOGGER.info("Admin user created -> cid:" + name + ",password:" + password);

    LOGGER.info("==========                           ==========");
  }
}

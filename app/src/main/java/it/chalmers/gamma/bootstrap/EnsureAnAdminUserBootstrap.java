package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.accounts.GdprTraining;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Tokens;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class EnsureAnAdminUserBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(EnsureAnAdminUserBootstrap.class);

  private final People userRepository;
  private final Admins adminRepository;
  private final GdprTraining gdprTraining;
  private final BootstrapSettings bootstrapSettings;
  private final boolean production;

  public EnsureAnAdminUserBootstrap(
      People userRepository,
      Admins adminRepository,
      GdprTraining gdprTraining,
      BootstrapSettings bootstrapSettings,
      @Value("${application.production}") boolean production) {
    this.userRepository = userRepository;
    this.adminRepository = adminRepository;
    this.gdprTraining = gdprTraining;
    this.bootstrapSettings = bootstrapSettings;
    this.production = production;
  }

  public void ensureAnAdminUser() {
    LOGGER.info("========== ENSURE AN ADMIN BOOTSTRAP ==========");

    if (!this.bootstrapSettings.adminSetup()) {
      LOGGER.info("Administrator setup is disabled.");
      return;
    }

    if (adminRepository.anyOrRecovering()) {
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

    var adminUser =
        new NewPerson(
            adminId,
            new Cid(name),
            new Person.Profile(name, name, name, Language.EN),
            2018,
            new Email(name + "@chalmers.it"));

    try {
      this.userRepository.create(adminUser, new NewPassword(password));
    } catch (People.CidTaken | People.EmailTaken e) {
      LOGGER.error(e.getMessage());
      return;
    }

    this.adminRepository.set(adminUser.id(), true);
    this.gdprTraining.train(Set.of(adminUser.id()));

    LOGGER.info("Admin user created -> cid:" + name + ",password:" + password);

    LOGGER.info("==========                           ==========");
  }
}

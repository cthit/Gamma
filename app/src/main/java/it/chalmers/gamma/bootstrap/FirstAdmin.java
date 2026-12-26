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
import it.chalmers.gamma.platform.Tokens.CharacterTypes;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Creates the user {@code admin} when there is no administrator. The password is only told in the
 * log.
 */
@Component
class FirstAdmin {
  private static final Logger LOGGER = LoggerFactory.getLogger(FirstAdmin.class);
  private static final String NAME = "admin";

  private final People people;
  private final Admins admins;
  private final GdprTraining gdprTraining;
  private final boolean enabled;
  private final boolean production;

  FirstAdmin(
      People people,
      Admins admins,
      GdprTraining gdprTraining,
      @Value("${application.admin-setup}") boolean enabled,
      @Value("${application.production}") boolean production) {
    this.people = people;
    this.admins = admins;
    this.gdprTraining = gdprTraining;
    this.enabled = enabled;
    this.production = production;
  }

  void create() {
    LOGGER.info("========== ENSURE AN ADMIN BOOTSTRAP ==========");
    if (!this.enabled) {
      LOGGER.info("Administrator setup is disabled.");
      return;
    }
    if (this.admins.anyOrRecovering()) {
      LOGGER.info("An administrator already exists or is recovering access.");
      return;
    }
    if (this.people.findId(new Cid(NAME)).isPresent()) {
      LOGGER.error(
          "There's no user that is admin right now, but there is a user that is named admin. "
              + "Note that there are no admin users right now and none will be created.");
      return;
    }

    var email = new Email(NAME + "@chalmers.it");
    if (this.people.findId(email).isPresent()) {
      LOGGER.error("No admin user was created, as another account uses {}.", email.value());
      return;
    }

    var id = UserId.generate();
    String password = password();
    this.people.create(
        new NewPerson(
            id, new Cid(NAME), new Person.Profile(NAME, NAME, NAME, Language.EN), 2018, email),
        new NewPassword(password));
    this.admins.set(id, true);
    this.gdprTraining.train(Set.of(id));

    // Scripts and tests look for this line.
    LOGGER.info("Admin user created -> cid:{},password:{}", NAME, password);
    LOGGER.info("==========                           ==========");
  }

  private String password() {
    return this.production
        ? Tokens.generate(
            72, CharacterTypes.LOWERCASE, CharacterTypes.UPPERCASE, CharacterTypes.NUMBERS)
        : "password1337";
  }
}

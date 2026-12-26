package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Row;
import org.jspecify.annotations.Nullable;

public record Person(
    UserId id,
    Cid cid,
    Profile profile,
    int acceptanceYear,
    Email email,
    boolean locked,
    int version,
    @Nullable ImageUri avatar,
    SessionState sessions) {

  public record Profile(String nick, String firstName, String lastName, @Nullable String language) {

    public Profile {
      if ("".equals(language)) language = null;
    }

    public FieldErrors check(FieldErrors errors) {
      return errors
          .check("nick", PersonRules.NAME, this.nick)
          .check("firstName", PersonRules.NAME, this.firstName)
          .check("lastName", PersonRules.NAME, this.lastName)
          .check("language", PersonRules.LANGUAGE, this.language);
    }

    public String fullName() {
      return this.firstName + " '" + this.nick + "' " + this.lastName;
    }
  }

  static final String SELECT =
      """
      SELECT u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.language,u.acceptance_year,u.email,
             u.locked,u.version,a.avatar_uri,u.session_generation,u.sessions_revoked_at
      FROM g_user u LEFT JOIN g_user_avatar_uri a ON a.user_id=u.user_id
      """;

  static Person read(Row row) {
    return new Person(
        new UserId(row.uuid("user_id")),
        new Cid(row.text("cid")),
        new Profile(
            row.text("nick"), row.text("first_name"), row.text("last_name"), row.text("language")),
        row.number("acceptance_year"),
        new Email(row.text("email")),
        row.is("locked"),
        row.number("version"),
        ImageUri.orNull(row.text("avatar_uri")),
        new SessionState(row.big("session_generation"), row.time("sessions_revoked_at")));
  }

  public String fullName() {
    return this.profile.fullName();
  }

  public String avatarVersion() {
    return ImageUri.userAvatarVersion(this.avatar);
  }

  public static UserId id(String text) {
    return new UserId(Id.parse(text, Person::notFound));
  }

  public static Refusal notFound() {
    return Refusal.notFound("The user was not found.");
  }
}

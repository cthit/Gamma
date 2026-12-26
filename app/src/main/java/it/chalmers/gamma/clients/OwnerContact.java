package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Row;

/** How to reach the person who owns a client. */
public record OwnerContact(
    UserId id, String nick, String firstName, String lastName, String email, boolean locked) {

  /** To select from {@code g_client_owner_contact o}, which has no row for official clients. */
  static final String COLUMNS = "o.user_id,o.nick,o.first_name,o.last_name,o.email,o.locked";

  static OwnerContact read(Row row) {
    return new OwnerContact(
        new UserId(row.uuid("user_id")),
        row.text("nick"),
        row.text("first_name"),
        row.text("last_name"),
        row.text("email"),
        row.is("locked"));
  }

  public String fullName() {
    return this.firstName + " '" + this.nick + "' " + this.lastName;
  }
}

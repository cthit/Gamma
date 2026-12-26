package it.chalmers.gamma.deletion;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.rpc.MailtoLink;
import it.chalmers.gamma.rpc.v1.ClientOwnerContact;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Which clients have data about the person who is signed in.
 *
 * <p>Gamma asks the official clients to delete it, see {@link DeletionRequests}. The owners of the
 * others get a mail from the person, which is written here.
 */
@Service
public class DataHolders {

  private record Owner(UserId id, String email) {}

  private record UsedClient(String name, Owner owner) {}

  private final Db db;
  private final Profiles profiles;

  DataHolders(Db db, Profiles profiles) {
    this.db = db;
    this.profiles = profiles;
  }

  /** Also those that were asked to delete their data and have not done so yet. */
  public List<String> officialClients() {
    var me = Caller.me();
    return this.db
        .list(
            """
            SELECT c.pretty_name AS name
            FROM g_consent_contact JOIN g_client_summary c USING(client_uid)
            WHERE user_id=? AND c.official
            UNION
            SELECT client_name FROM g_data_deletion_request WHERE user_id=? AND cleared_at IS NULL
            """,
            row -> row.text("name"),
            me,
            me)
        .stream()
        .sorted(String::compareToIgnoreCase)
        .toList();
  }

  /** The owners of the unofficial ones, with a link that opens the mail to them. */
  public List<ClientOwnerContact> owners() {
    var me = this.profiles.find(Caller.me()).orElseThrow(Refusal::denied);
    var clients =
        this.db
            .list(
                """
                SELECT c.pretty_name,o.user_id,o.email
                FROM g_client_owner_contact o JOIN g_client_summary c USING(client_uid)
                WHERE client_uid IN (SELECT client_uid FROM g_consent_contact WHERE user_id=?)
                """,
                row ->
                    new UsedClient(
                        row.text("pretty_name"),
                        new Owner(new UserId(row.uuid("user_id")), row.text("email"))),
                Caller.me())
            .stream()
            .sorted(Comparator.comparing(UsedClient::name, String::compareToIgnoreCase))
            .collect(groupingBy(UsedClient::owner, mapping(UsedClient::name, toList())));
    var visible = this.profiles.find(clients.keySet().stream().map(Owner::id).collect(toSet()));
    return clients.entrySet().stream()
        .map(owned -> {
          var owner = owned.getKey();
          return contact(me, owner.email(), visible.get(owner.id()), owned.getValue());
        })
        .sorted(Comparator.comparing(ClientOwnerContact::getName, String::compareToIgnoreCase))
        .toList();
  }

  /** An owner whose profile the person may not see is only an address. */
  private static ClientOwnerContact contact(
      PublicProfile me, String email, @Nullable PublicProfile profile, List<String> clients) {
    String names = String.join(", ", clients);
    String body =
        """
        %s

        Please delete all personal data you have about me in %s.

        My Gamma user id is %s and my cid is %s.

        Thanks,
        %s
        """
            .formatted(
                profile == null ? "Hi," : "Hi " + profile.firstName() + ",",
                names,
                me.id(),
                me.cid(),
                me.firstName());
    return ClientOwnerContact.newBuilder()
        .setName(profile == null ? email : profile.fullName())
        .setEmail(email)
        .addAllClients(clients)
        .setMailto(MailtoLink.href(email, "Delete my data from " + names, body))
        .build();
  }

  /** The person has the data of others in these. */
  public List<String> ownClients() {
    return this.db
        .list(
            "SELECT pretty_name FROM g_client_summary WHERE created_by=?",
            row -> row.text("pretty_name"),
            Caller.me())
        .stream()
        .sorted(String::compareToIgnoreCase)
        .toList();
  }
}

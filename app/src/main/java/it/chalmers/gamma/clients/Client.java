package it.chalmers.gamma.clients;

import static java.util.stream.Collectors.toUnmodifiableSet;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Row;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A service that people sign in to with their Gamma account.
 *
 * <p>It has two ids. {@code uid} is ours. {@code clientId} is the one that the service is set up
 * with and sends when someone signs in, together with its secret.
 *
 * @param owner the person who made it, or null if it is official, which means that the
 *     administrators look after it
 * @param restrictedTo if there are any, only members of one of these super groups can sign in
 * @param apiKey for the client API, if the client has asked for one
 */
public record Client(
    ClientUid uid,
    String clientId,
    String secretHash,
    String redirectUrl,
    String name,
    Text description,
    @Nullable UserId owner,
    Set<Scope> scopes,
    List<SuperGroupId> restrictedTo,
    @Nullable ApiKeyId apiKey) {

  static final String COLUMNS =
      """
      c.client_uid,c.client_id,c.client_secret,c.redirect_uri,c.pretty_name,c.created_by,
      t.sv,t.en,k.api_key_id,
      ARRAY(SELECT s.scope FROM g_client_scope s WHERE s.client_uid=c.client_uid) AS scopes,
      ARRAY(SELECT r.super_group_id::text FROM g_client_restriction_super_group r
            WHERE r.restriction_id=c.client_uid) AS restricted_to
      """;

  static final String FROM =
      """
       FROM g_client c
      JOIN g_text t ON t.text_id=c.description
      LEFT JOIN g_client_api_key k ON k.client_uid=c.client_uid
      """;

  static Client read(Row row) {
    var owner = row.uuid("created_by");
    var apiKey = row.uuid("api_key_id");
    return new Client(
        new ClientUid(row.uuid("client_uid")),
        row.text("client_id"),
        row.text("client_secret"),
        row.text("redirect_uri"),
        row.text("pretty_name"),
        new Text(row.text("sv"), row.text("en")),
        owner == null ? null : new UserId(owner),
        row.texts("scopes").stream().map(Scope::valueOf).collect(toUnmodifiableSet()),
        row.texts("restricted_to").stream().map(UUID::fromString).map(SuperGroupId::new).toList(),
        apiKey == null ? null : new ApiKeyId(apiKey));
  }

  /** Without the secret, which must not end up in a log even as a hash. */
  @Override
  public String toString() {
    return "Client[" + this.uid + "]";
  }

  public boolean isOfficial() {
    return this.owner == null;
  }

  /** The id in a request. */
  static ClientUid id(String text) {
    return new ClientUid(Ids.parse(text).orElseThrow(Client::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("This client was not found.");
  }
}

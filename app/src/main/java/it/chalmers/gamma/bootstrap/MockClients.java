package it.chalmers.gamma.bootstrap;

import static java.util.stream.Collectors.toSet;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.ApiKeys;
import it.chalmers.gamma.clients.Authorities;
import it.chalmers.gamma.clients.AuthorityMembers;
import it.chalmers.gamma.clients.Client;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.clients.Scope;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * API keys and clients for those who develop another service. The log tells how to use them, and
 * scripts and tests look for those lines.
 */
@Component
class MockClients {
  private static final Logger LOGGER = LoggerFactory.getLogger(MockClients.class);

  private final ApiKeys apiKeys;
  private final Clients clients;
  private final Authorities authorities;
  private final PasswordEncoder passwords;
  private final TransactionOperations transactions;

  MockClients(
      ApiKeys apiKeys,
      Clients clients,
      Authorities authorities,
      PasswordEncoder passwords,
      TransactionOperations transactions) {
    this.apiKeys = apiKeys;
    this.clients = clients;
    this.authorities = authorities;
    this.passwords = passwords;
    this.transactions = transactions;
  }

  /** One of each type. */
  void createKeys() {
    if (!this.apiKeys.list().isEmpty()) return;
    LOGGER.info("========== API BOOTSTRAP ==========");
    LOGGER.info("Generating mock api keys...");
    for (var type : ApiKeys.TYPES) {
      var key = this.apiKeys.create(type.name().toLowerCase() + "-mock", Text.EMPTY, type);
      LOGGER.info(
          "Api key of type {} has been generated with id: {} and code: {}",
          type.name(),
          key.id().value(),
          key.token());
    }
    LOGGER.info("Add the header: Authorization: pre-shared <ID>:<TOKEN> to start using the APIs");
    LOGGER.info("==========               ==========");
  }

  void create(List<MockData.Client> clients) {
    if (clients.isEmpty() || this.clients.hasAny()) return;
    LOGGER.info("========== CLIENT BOOTSTRAP ==========");
    // A restart skips the entire list as soon as one client exists.
    this.transactions.executeWithoutResult(transaction -> clients.forEach(this::store));
    for (var client : clients) {
      var uid = new ClientUid(client.id());
      for (var authority : client.authorities()) create(uid, authority);
      logClient(client);
    }
    LOGGER.info("==========                  ==========");
  }

  private void store(MockData.Client client) {
    var uid = new ClientUid(client.id());
    this.clients.add(
        new Client(
            uid,
            client.clientId(),
            this.passwords.encode(client.clientSecret()),
            client.redirectUrl(),
            client.prettyName(),
            client.description(),
            client.ownerId() == null ? null : new UserId(client.ownerId()),
            client.emailScope() ? Set.of(Scope.PROFILE, Scope.EMAIL) : Set.of(Scope.PROFILE),
            List.of()));
    var key = client.apiKey();
    if (key != null) {
      this.apiKeys.addFor(
          uid, client.prettyName(), new ApiKeys.Credentials(new ApiKeyId(key.id()), key.token()));
    }
  }

  private static void logClient(MockData.Client client) {
    var key = client.apiKey();
    LOGGER.info(
        "Client {} has been created with client id: {}, client secret: {} and redirect url: {}",
        client.prettyName(),
        client.clientId(),
        client.clientSecret(),
        client.redirectUrl());
    if (key != null) {
      LOGGER.info(
          "Client {} has the client api key with id: {} and token: {}",
          client.prettyName(),
          key.id(),
          key.token());
    }
  }

  private void create(ClientUid client, MockData.Authority authority) {
    var members =
        new AuthorityMembers(
            authority.superGroupIds().stream().map(SuperGroupId::new).collect(toSet()),
            authority.superGroupPosts().stream()
                .map(post ->
                    new AuthorityMembers.PostIn(
                        new SuperGroupId(post.superGroupId()), new PostId(post.postId())))
                .collect(toSet()),
            authority.userIds().stream().map(UserId::new).collect(toSet()));
    try {
      this.authorities.create(client, authority.name(), members);
    } catch (Refusal e) {
      LOGGER.error("Error creating client authority: {};", authority.name(), e);
    }
  }
}

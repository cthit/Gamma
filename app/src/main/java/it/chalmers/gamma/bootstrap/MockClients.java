package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.ApiKeys;
import it.chalmers.gamma.clients.Authority;
import it.chalmers.gamma.clients.AuthorityName;
import it.chalmers.gamma.clients.AuthoritySuperGroupPost;
import it.chalmers.gamma.clients.Client;
import it.chalmers.gamma.clients.ClientAuthorityRepository;
import it.chalmers.gamma.clients.ClientId;
import it.chalmers.gamma.clients.ClientOwnerOfficial;
import it.chalmers.gamma.clients.ClientRedirectUrl;
import it.chalmers.gamma.clients.ClientRepository;
import it.chalmers.gamma.clients.ClientSecret;
import it.chalmers.gamma.clients.ClientUserOwner;
import it.chalmers.gamma.clients.Scope;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.platform.PrettyName;
import it.chalmers.gamma.platform.Text;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * API keys and clients for those who develop another service. The log tells how to use them, and
 * scripts and tests look for those lines.
 */
@Component
class MockClients {
  private static final Logger LOGGER = LoggerFactory.getLogger(MockClients.class);

  private final ApiKeys apiKeys;
  private final ClientRepository clients;
  private final ClientAuthorityRepository authorities;
  private final PasswordEncoder passwords;

  MockClients(
      ApiKeys apiKeys,
      ClientRepository clients,
      ClientAuthorityRepository authorities,
      PasswordEncoder passwords) {
    this.apiKeys = apiKeys;
    this.clients = clients;
    this.authorities = authorities;
    this.passwords = passwords;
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
    if (clients.isEmpty() || !this.clients.getAll().isEmpty()) return;
    LOGGER.info("========== CLIENT BOOTSTRAP ==========");
    for (var client : clients) create(client);
    LOGGER.info("==========                  ==========");
  }

  private void create(MockData.Client client) {
    var uid = new ClientUid(client.id());
    this.clients.create(
        new Client(
            uid,
            new ClientId(client.clientId()),
            new ClientSecret(this.passwords.encode(client.clientSecret())),
            new ClientRedirectUrl(client.redirectUrl()),
            new PrettyName(client.prettyName()),
            client.description(),
            client.emailScope() ? List.of(Scope.PROFILE, Scope.EMAIL) : List.of(Scope.PROFILE),
            null,
            client.ownerId() == null
                ? new ClientOwnerOfficial()
                : new ClientUserOwner(new UserId(client.ownerId())),
            null));
    var key = client.apiKey();
    if (key != null) {
      this.apiKeys.addFor(
          uid, client.prettyName(), new ApiKeys.Credentials(new ApiKeyId(key.id()), key.token()));
    }
    for (var authority : client.authorities()) create(uid, authority);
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
    var name = new AuthorityName(authority.name());
    try {
      this.authorities.create(client, name);
    } catch (ClientAuthorityRepository.ClientAuthorityAlreadyExistsException e) {
      LOGGER.error("Error creating client authority: {};", authority.name());
      return;
    }
    this.authorities.save(
        new Authority(
            client,
            name,
            authority.superGroupIds().stream().map(SuperGroupId::new).toList(),
            authority.superGroupPosts().stream()
                .map(post ->
                    new AuthoritySuperGroupPost(
                        new SuperGroupId(post.superGroupId()), new PostId(post.postId())))
                .toList(),
            authority.userIds().stream().map(UserId::new).toList()),
        List.of());
  }
}

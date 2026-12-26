package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.platform.Text;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import tools.jackson.databind.ObjectMapper;

/**
 * What is in {@code mock.json}, or in another file that is set to be used instead. The names of the
 * parts are the names in the file.
 */
record MockData(
    List<User> users,
    List<Group> groups,
    List<SuperGroup> superGroups,
    List<Post> posts,
    List<Client> clients) {
  private static final Logger LOGGER = LoggerFactory.getLogger(MockData.class);

  MockData {
    clients = emptyIfMissing(clients);
  }

  record User(
      UUID id, String cid, String nick, String firstName, String lastName, int acceptanceYear) {}

  /** The name is without the year, which is this one or the last. */
  record Group(UUID id, String name, String prettyName, List<Member> members, UUID superGroupId) {}

  record Member(UUID userId, UUID postId, @Nullable String unofficialPostName) {}

  record SuperGroup(UUID id, String name, String prettyName, String type) {}

  record Post(UUID id, Text postName) {}

  /** Without an owner it is an official client. */
  record Client(
      UUID id,
      String clientId,
      String clientSecret,
      String redirectUrl,
      String prettyName,
      Text description,
      boolean emailScope,
      @Nullable UUID ownerId,
      @Nullable ApiKey apiKey,
      List<Authority> authorities) {}

  record ApiKey(UUID id, String token) {}

  record Authority(
      String name,
      List<UUID> superGroupIds,
      List<SuperGroupPost> superGroupPosts,
      List<UUID> userIds) {
    Authority {
      superGroupIds = emptyIfMissing(superGroupIds);
      superGroupPosts = emptyIfMissing(superGroupPosts);
      userIds = emptyIfMissing(userIds);
    }
  }

  record SuperGroupPost(UUID superGroupId, UUID postId) {}

  private static <T> List<T> emptyIfMissing(@Nullable List<T> list) {
    return list == null ? List.of() : list;
  }

  /** Nothing if there is no such file. A file with mistakes in it stops Gamma from starting. */
  static MockData read(Resource file) {
    try (var json = file.getInputStream()) {
      return new ObjectMapper().readValue(json, MockData.class);
    } catch (IOException e) {
      LOGGER.error("Error when trying to read mock.json", e);
      return new MockData(List.of(), List.of(), List.of(), List.of(), List.of());
    }
  }
}

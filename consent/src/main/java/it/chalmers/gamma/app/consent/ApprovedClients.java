package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public interface ApprovedClients {
  record Summary(UUID clientUid, String name, String enDescription) {}

  record Terms(List<String> scopes, boolean ownerLocked) {
    public Terms {
      scopes = List.copyOf(scopes);
    }

    public Set<String> consentScopes() {
      return Stream.concat(scopes.stream(), Stream.of("openid"))
          .map(s -> s.toLowerCase(Locale.ROOT))
          .collect(Collectors.toUnmodifiableSet());
    }
  }

  Optional<Terms> terms(ClientUid client);

  List<Summary> current(UserId user);

  List<Summary> withdrawn(UserId user);
}

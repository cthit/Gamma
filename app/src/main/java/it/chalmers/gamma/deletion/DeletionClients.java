package it.chalmers.gamma.deletion;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.PrettyName;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface DeletionClients {
  record Official(ClientUid id, PrettyName name) {}

  record Owner(UserId id, Email email, @Nullable String firstName, String name) {}

  record Shared(String name, Optional<Owner> owner) {}

  List<Official> officialApprovals(UserId user);

  Optional<Official> officialApproval(UserId user, ClientUid client);

  List<Shared> sharedWith(UserId user);

  List<String> ownedBy(UserId user);
}

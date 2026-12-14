package it.chalmers.gamma.app.datadeletion;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.DeletionClients.Owner;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequest;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeletionOverview {

  private final AccessGuard accessGuard;
  private final DeletionClients clients;
  private final DataDeletionRequestRepository requests;
  private final PublicProfiles profiles;

  public DeletionOverview(
      AccessGuard accessGuard,
      DeletionClients clients,
      DataDeletionRequestRepository requests,
      PublicProfiles profiles) {
    this.accessGuard = accessGuard;
    this.clients = clients;
    this.requests = requests;
    this.profiles = profiles;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Overview forCurrentUser() {
    UserId me = accessGuard.requireUser().userId();
    PublicProfile profile =
        profiles.publicProfile(me).orElseThrow(AccessGuard.AccessDeniedException::new);
    List<String> officialClients = new ArrayList<>();
    Map<Owner, List<String>> owners = new LinkedHashMap<>();
    for (var client : clients.sharedWith(me)) {
      client
          .owner()
          .ifPresentOrElse(
              owner -> owners.computeIfAbsent(owner, key -> new ArrayList<>()).add(client.name()),
              () -> officialClients.add(client.name()));
    }

    List<ClientOwner> contacts =
        owners.entrySet().stream()
            .map(entry -> new ClientOwner(entry.getKey(), entry.getValue()))
            .sorted(Comparator.comparing(ClientOwner::name, String::compareToIgnoreCase))
            .toList();

    return new Overview(
        me.value(),
        profile.cid(),
        profile.firstName(),
        Stream.concat(
                officialClients.stream(),
                requests.getOpenFor(me).stream()
                    .map(DataDeletionRequest::clientName)
                    .map(PrettyName::value))
            .distinct()
            .sorted(String::compareToIgnoreCase)
            .toList(),
        requests.hasClearedFor(me),
        contacts,
        clients.ownedBy(me).stream().sorted(String::compareToIgnoreCase).toList());
  }

  public record Overview(
      UUID userId,
      String cid,
      String firstName,
      List<String> officialClients,
      boolean hasClearedDeletionRecords,
      List<ClientOwner> unofficialClientOwners,
      List<String> ownedClients) {}

  public record ClientOwner(
      String name, @Nullable String firstName, String email, List<String> clients) {
    private ClientOwner(Owner owner, List<String> clients) {
      this(
          owner.name(),
          owner.firstName(),
          owner.email().value(),
          clients.stream().sorted(String::compareToIgnoreCase).toList());
    }
  }
}

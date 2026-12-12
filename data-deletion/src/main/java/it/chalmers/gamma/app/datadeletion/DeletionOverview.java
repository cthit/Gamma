package it.chalmers.gamma.app.datadeletion;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientOwnerOfficial;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequest;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
public class DeletionOverview {

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final ClientApprovalsRepository approvals;
  private final ClientRepository clientRepository;
  private final DataDeletionRequestRepository dataDeletionRequestRepository;

  public DeletionOverview(
      AccessGuard accessGuard,
      UserRepository userRepository,
      ClientRepository clientRepository,
      ClientApprovalsRepository approvals,
      DataDeletionRequestRepository dataDeletionRequestRepository) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.clientRepository = clientRepository;
    this.approvals = approvals;
    this.dataDeletionRequestRepository = dataDeletionRequestRepository;
  }

  public Overview forCurrentUser() {
    GammaUser me = accessGuard.requireUser().gammaUser();
    List<String> officialClients = new ArrayList<>();
    Map<UserId, OwnerContact> owners = new LinkedHashMap<>();

    for (Client client : sharedWith(me.id())) {
      String name = client.prettyName().value();
      switch (client.owner()) {
        case ClientOwnerOfficial official -> officialClients.add(name);
        case ClientUserOwner(UserId ownerId) -> {
          OwnerContact contact = owners.computeIfAbsent(ownerId, id -> contactFor(id, client));
          if (contact != null) {
            contact.clients().add(name);
          }
        }
      }
    }

    List<ClientOwner> contacts =
        owners.values().stream()
            .map(OwnerContact::toClientOwner)
            .sorted(Comparator.comparing(ClientOwner::name, String::compareToIgnoreCase))
            .toList();

    return new Overview(
        me.id().value(),
        me.cid().value(),
        me.firstName().value(),
        Stream.concat(
                officialClients.stream(),
                this.dataDeletionRequestRepository.getOpenFor(me.id()).stream()
                    .map(DataDeletionRequest::clientName)
                    .map(PrettyName::value))
            .distinct()
            .sorted(String::compareToIgnoreCase)
            .toList(),
        this.dataDeletionRequestRepository.hasClearedFor(me.id()),
        contacts,
        this.clientRepository.getAllUserClients(me.id()).stream()
            .map(client -> client.prettyName().value())
            .sorted(String::compareToIgnoreCase)
            .toList());
  }

  private List<Client> sharedWith(UserId user) {
    return Stream.concat(
            approvals.getClientsByUserApproved(user).stream(),
            approvals.getWithdrawnContacts(user).stream())
        .distinct()
        .toList();
  }

  private @Nullable OwnerContact contactFor(UserId ownerId, Client client) {
    return clientRepository
        .getUserOwnerEmail(client.clientUid())
        .map(email ->
            new OwnerContact(userRepository.get(ownerId).orElse(null), email, new ArrayList<>()))
        .orElse(null);
  }

  public record Overview(
      UUID userId,
      String cid,
      String firstName,
      List<String> officialClients,
      boolean hasClearedDeletionRecords,
      List<ClientOwner> unofficialClientOwners,
      List<String> ownedClients) {}

  private record OwnerContact(@Nullable GammaUser owner, Email email, List<String> clients) {
    ClientOwner toClientOwner() {
      String name =
          owner == null
              ? email.value()
              : "%s '%s' %s"
                  .formatted(
                      owner.firstName().value(), owner.nick().value(), owner.lastName().value());
      return new ClientOwner(
          name,
          owner == null ? null : owner.firstName().value(),
          email.value(),
          clients.stream().sorted(String::compareToIgnoreCase).toList());
    }
  }

  public record ClientOwner(
      String name, @Nullable String firstName, String email, List<String> clients) {}
}

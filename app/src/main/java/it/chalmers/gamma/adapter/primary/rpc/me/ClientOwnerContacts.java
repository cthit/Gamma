package it.chalmers.gamma.adapter.primary.rpc.me;

import it.chalmers.gamma.adapter.primary.web.MailtoLink;
import it.chalmers.gamma.app.user.MeFacade;
import it.chalmers.gamma.rpc.v1.ClientOwnerContact;
import java.util.List;

/**
 * The owners of clients made by other users that the signed in user has shared data with, and a
 * ready written email that asks them to delete it.
 */
final class ClientOwnerContacts {

  private ClientOwnerContacts() {}

  static List<ClientOwnerContact> of(MeFacade.AccountDeletionOverviewDTO overview) {
    return overview.unofficialClientOwners().stream()
        .map(owner ->
            ClientOwnerContact.newBuilder()
                .setName(owner.name())
                .setEmail(owner.email())
                .addAllClients(owner.clients())
                .setMailto(
                    MailtoLink.href(owner.email(), subject(owner.clients()), body(overview, owner)))
                .build())
        .toList();
  }

  private static String subject(List<String> clients) {
    return "Delete my data from " + String.join(", ", clients);
  }

  private static String body(
      MeFacade.AccountDeletionOverviewDTO me, MeFacade.UnofficialClientOwnerDTO owner) {
    String clients = String.join(", ", owner.clients());
    return """
    %s

    Please delete all personal data you have about me in %s.

    My Gamma user id is %s and my cid is %s.

    Thanks,
    %s
    """
        .formatted(
            owner.firstName() == null ? "Hi," : "Hi " + owner.firstName() + ",",
            clients,
            me.userId(),
            me.cid(),
            me.firstName());
  }
}

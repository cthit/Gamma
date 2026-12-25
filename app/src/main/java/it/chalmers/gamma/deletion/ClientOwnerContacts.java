package it.chalmers.gamma.deletion;


import it.chalmers.gamma.deletion.DeletionOverview;
import it.chalmers.gamma.platform.rpc.MailtoLink;
import it.chalmers.gamma.rpc.v1.ClientOwnerContact;
import java.util.List;

public final class ClientOwnerContacts {

  private ClientOwnerContacts() {}

  public static List<ClientOwnerContact> of(DeletionOverview.Overview overview) {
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

  private static String body(DeletionOverview.Overview me, DeletionOverview.ClientOwner owner) {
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

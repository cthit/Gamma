package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.MailtoLink;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.Consent;
import it.chalmers.gamma.rpc.v1.ConsentClientOwner;
import it.chalmers.gamma.rpc.v1.ConsentIssue;
import it.chalmers.gamma.rpc.v1.ConsentServiceRpc;
import it.chalmers.gamma.rpc.v1.GetConsentRequest;
import it.chalmers.gamma.rpc.v1.GetConsentResponse;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The page that asks whether a client may know who the person is. Spring sends the browser there
 * with the parameters, and gets the answer itself. See {@link ConsentAnswers}.
 */
@Component
public class ConsentRpc implements ConsentServiceRpc {

  private final RegisteredClients registered;
  private final Clients clients;
  private final Grants grants;

  ConsentRpc(RegisteredClients registered, Clients clients, Grants grants) {
    this.registered = registered;
    this.clients = clients;
    this.grants = grants;
  }

  @Override
  @Allow(Who.MEMBER)
  public GetConsentResponse getConsent(GetConsentRequest request) {
    if (!request.hasClientId()) {
      return issue("Client id missing", "A client_id must be provided to authorize");
    }
    if (!request.hasScope()) {
      return issue("Client scopes missing", "A scope must be specified to authorize.");
    }
    if (!request.hasState()) {
      return issue("Client state missing", "A state must be specified to authorize.");
    }

    var client = this.registered.findByClientId(request.getClientId());
    if (client == null) {
      return issue("Client not found", "A client with the given client id was not found.");
    }
    var scopes = List.of(request.getScope().split(" "));
    if (scopes.size() != client.getScopes().size()
        || !Set.copyOf(scopes).equals(client.getScopes())) {
      return issue(
          "Mismatch scopes for client",
          "There is a mismatch between registered client scopes, and the scopes specified for this authorization.");
    }

    var uid = ClientUid.valueOf(client.getId());
    var owner = this.clients.owner(uid);
    if (owner.isPresent() && owner.get().locked()) {
      return issue(
          "Client can't be approved",
          "This client can't be approved right now, because the account of its owner is locked.");
    }

    var consent =
        Consent.newBuilder()
            .setClientName(client.getClientName())
            .setEmailScope(scopes.contains("email"))
            .addAllScopes(scopes);
    owner.ifPresent(member -> {
      var shown = ConsentClientOwner.newBuilder().setName(member.fullName());
      // Otherwise any member could look up the address with an invented state.
      if (this.grants.isBeingAsked(Caller.me(), uid, request.getState())) {
        shown.setEmail(member.email()).setMailto(MailtoLink.href(member.email()));
      }
      consent.setOwner(shown);
    });
    return GetConsentResponse.newBuilder().setConsent(consent).build();
  }

  private static GetConsentResponse issue(String title, String description) {
    return GetConsentResponse.newBuilder()
        .setIssue(ConsentIssue.newBuilder().setTitle(title).setDescription(description))
        .build();
  }
}

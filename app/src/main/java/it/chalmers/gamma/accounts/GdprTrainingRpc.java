package it.chalmers.gamma.accounts;

import it.chalmers.gamma.groups.Yearbook;
import it.chalmers.gamma.people.AdminPageUsers;
import it.chalmers.gamma.platform.StaleDomainObjectException;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.ChangeGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ChangeGdprTrainedResponse;
import it.chalmers.gamma.rpc.v1.GdprTrainingServiceRpc;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedResponse;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
public class GdprTrainingRpc implements GdprTrainingServiceRpc {

  private final UserGdprTrainingFacade gdprTrainingFacade;
  private final Yearbook yearbook;

  public GdprTrainingRpc(UserGdprTrainingFacade gdprTrainingFacade, Yearbook yearbook) {
    this.gdprTrainingFacade = gdprTrainingFacade;
    this.yearbook = yearbook;
  }

  @Override
  public ListGdprTrainedResponse listGdprTrained(ListGdprTrainedRequest request) {
    UserGdprTrainingFacade.GdprTrained trained = this.gdprTrainingFacade.getGdprTrained();
    return ListGdprTrainedResponse.newBuilder()
        .addAllUsers(AdminPageUsers.of(this.yearbook.profiles(), trained.users()))
        .setRevision(trained.revision())
        .build();
  }

  @Override
  public SetGdprTrainedResponse setGdprTrained(SetGdprTrainedRequest request) {
    List<UUID> trained = AdminPageUsers.ids("userIds", request.getUserIdsList());
    List<UUID> loaded = AdminPageUsers.ids("loadedUserIds", request.getLoadedUserIdsList());

    try {
      this.gdprTrainingFacade.setGdprTrained(loaded, trained);
    } catch (StaleDomainObjectException e) {
      throw RpcException.aborted(CHANGED_MEANWHILE);
    }
    return SetGdprTrainedResponse.getDefaultInstance();
  }

  @Override
  public ChangeGdprTrainedResponse changeGdprTrained(ChangeGdprTrainedRequest request) {
    List<UUID> added = AdminPageUsers.ids("addedUserIds", request.getAddedUserIdsList());
    List<UUID> removed = AdminPageUsers.ids("removedUserIds", request.getRemovedUserIdsList());

    try {
      return ChangeGdprTrainedResponse.newBuilder()
          .setRevision(
              this.gdprTrainingFacade.changeGdprTrained(
                  request.getLoadedRevision(), added, removed))
          .build();
    } catch (StaleDomainObjectException e) {
      throw RpcException.aborted(CHANGED_MEANWHILE);
    }
  }

  static final String CHANGED_MEANWHILE =
      "Someone else changed who is GDPR trained since this page was loaded, so nothing was saved."
          + " Reload the page to see who is GDPR trained now, then make your changes again.";
}

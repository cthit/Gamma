package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.app.user.UserGdprTrainingFacade;
import it.chalmers.gamma.rpc.v1.GdprTrainingServiceRpc;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedResponse;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class GdprTrainingRpc implements GdprTrainingServiceRpc {

  private final UserGdprTrainingFacade gdprTrainingFacade;
  private final UserFacade userFacade;

  public GdprTrainingRpc(UserGdprTrainingFacade gdprTrainingFacade, UserFacade userFacade) {
    this.gdprTrainingFacade = gdprTrainingFacade;
    this.userFacade = userFacade;
  }

  @Override
  public ListGdprTrainedResponse listGdprTrained(ListGdprTrainedRequest request) {
    List<UUID> trained = this.gdprTrainingFacade.getGdprTrained();
    return ListGdprTrainedResponse.newBuilder()
        .addAllUsers(AdminPageUsers.of(this.userFacade.getAll(), trained))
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

  static final String CHANGED_MEANWHILE =
      "Someone else changed who is GDPR trained since this page was loaded, so nothing was saved."
          + " Reload the page to see who is GDPR trained now, then make your changes again.";
}

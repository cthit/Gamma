package it.chalmers.gamma.accounts;

import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.ChangeGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ChangeGdprTrainedResponse;
import it.chalmers.gamma.rpc.v1.GdprTrainingServiceRpc;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedResponse;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedResponse;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
class GdprTrainingRpc implements GdprTrainingServiceRpc {
  private final GdprTraining training;
  private final Profiles profiles;

  GdprTrainingRpc(GdprTraining training, Profiles profiles) {
    this.training = training;
    this.profiles = profiles;
  }

  @Override
  public ListGdprTrainedResponse listGdprTrained(ListGdprTrainedRequest request) {
    var trained = this.training.list();
    return ListGdprTrainedResponse.newBuilder()
        .addAllUsers(AdminPageUsers.of(this.profiles.namesForAdminList(), trained.users()))
        .setRevision(trained.revision())
        .build();
  }

  @Override
  public SetGdprTrainedResponse setGdprTrained(SetGdprTrainedRequest request) {
    var trained = AdminPageUsers.ids("userIds", request.getUserIdsList());
    var loaded = AdminPageUsers.ids("loadedUserIds", request.getLoadedUserIdsList());
    this.training.replace(loaded, trained);
    return SetGdprTrainedResponse.getDefaultInstance();
  }

  @Override
  public ChangeGdprTrainedResponse changeGdprTrained(ChangeGdprTrainedRequest request) {
    var added = AdminPageUsers.ids("addedUserIds", request.getAddedUserIdsList());
    var removed = AdminPageUsers.ids("removedUserIds", request.getRemovedUserIdsList());
    var revision = this.training.change(request.getLoadedRevision(), added, removed);
    return ChangeGdprTrainedResponse.newBuilder().setRevision(revision).build();
  }
}

package it.chalmers.gamma.accounts;

import it.chalmers.gamma.groups.Yearbook;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.AdminServiceRpc;
import it.chalmers.gamma.rpc.v1.ListAdminsRequest;
import it.chalmers.gamma.rpc.v1.ListAdminsResponse;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.rpc.v1.SetAdminsResponse;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.RECENT_ADMIN)
public class AdminRpc implements AdminServiceRpc {
  private final AdminList admins;
  private final Yearbook yearbook;

  AdminRpc(AdminList admins, Yearbook yearbook) {
    this.admins = admins;
    this.yearbook = yearbook;
  }

  @Override
  public ListAdminsResponse listAdmins(ListAdminsRequest request) {
    return ListAdminsResponse.newBuilder()
        .addAllUsers(AdminPageUsers.of(this.yearbook.profiles(), this.admins.get()))
        .build();
  }

  @Override
  public SetAdminsResponse setAdmins(SetAdminsRequest request) {
    var admins = AdminPageUsers.ids("userIds", request.getUserIdsList());
    var loaded = AdminPageUsers.ids("loadedUserIds", request.getLoadedUserIdsList());
    this.admins.replace(loaded, admins);
    return SetAdminsResponse.getDefaultInstance();
  }
}

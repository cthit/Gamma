package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.admin.AdminFacade;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.rpc.v1.AdminServiceRpc;
import it.chalmers.gamma.rpc.v1.ListAdminsRequest;
import it.chalmers.gamma.rpc.v1.ListAdminsResponse;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.rpc.v1.SetAdminsResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class AdminRpc implements AdminServiceRpc {

  private final AdminFacade adminFacade;
  private final UserFacade userFacade;

  public AdminRpc(AdminFacade adminFacade, UserFacade userFacade) {
    this.adminFacade = adminFacade;
    this.userFacade = userFacade;
  }

  @Override
  public ListAdminsResponse listAdmins(ListAdminsRequest request) {
    List<UUID> admins = this.adminFacade.getAllAdmins();
    return ListAdminsResponse.newBuilder()
        .addAllUsers(AdminPageUsers.of(this.userFacade.getAll(), admins))
        .build();
  }

  @Override
  public SetAdminsResponse setAdmins(SetAdminsRequest request) {
    List<UUID> admins = AdminPageUsers.ids("userIds", request.getUserIdsList());
    List<UUID> loaded = AdminPageUsers.ids("loadedUserIds", request.getLoadedUserIdsList());

    try {
      this.adminFacade.setAdmins(loaded, admins);
    } catch (IllegalArgumentException e) {
      throw RpcException.failedPrecondition("There must be at least one admin.");
    } catch (StaleDomainObjectException e) {
      throw RpcException.aborted(CHANGED_MEANWHILE);
    }
    return SetAdminsResponse.getDefaultInstance();
  }

  static final String CHANGED_MEANWHILE =
      "Someone else changed who is an admin since this page was loaded, so nothing was saved."
          + " Reload the page to see who is an admin now, then make your changes again.";
}

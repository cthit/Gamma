package it.chalmers.gamma.accounts;

import it.chalmers.gamma.rpc.v1.AdminPageUser;
import it.chalmers.gamma.rpc.v1.AdminServiceRpc;
import it.chalmers.gamma.rpc.v1.ListAdminsRequest;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.stream.Stream;

record Admins(AdminServiceRpc rpc) {

  Admins(Browser admin) {
    this(admin.rpc(AdminServiceRpc.class));
  }

  List<AdminPageUser> list() {
    return this.rpc.listAdmins(ListAdminsRequest.getDefaultInstance()).getUsersList();
  }

  List<String> cids() {
    return list().stream().filter(AdminPageUser::getChecked).map(AdminPageUser::getCid).toList();
  }

  void replace(List<Person> loaded, Person... chosen) {
    this.rpc.setAdmins(
        SetAdminsRequest.newBuilder()
            .addAllLoadedUserIds(loaded.stream().map(Person::id).toList())
            .addAllUserIds(Stream.of(chosen).map(Person::id).toList())
            .build());
  }
}

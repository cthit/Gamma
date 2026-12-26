package it.chalmers.gamma.accounts;

import it.chalmers.gamma.rpc.v1.CreateUserRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountResponse;
import it.chalmers.gamma.rpc.v1.GetUserForEditRequest;
import it.chalmers.gamma.rpc.v1.GetUserForEditResponse;
import it.chalmers.gamma.rpc.v1.LoadedUser;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.rpc.v1.UpdateUserRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;

/** What an admin does on the pages of the people. */
record Users(PeopleServiceRpc rpc) {

  static Users of(Browser admin) {
    return new Users(admin.rpc(PeopleServiceRpc.class));
  }

  /** A form for a new account in which everything is right. */
  static CreateUserRequest.Builder form(String cid) {
    return CreateUserRequest.newBuilder()
        .setCid(cid)
        .setNick("Nick of " + cid)
        .setFirstName("Nina")
        .setLastName("Nyberg")
        .setEmail(cid + "@example.org")
        .setPassword("a long new password")
        .setAcceptanceYear(2021)
        .setLanguage("SV");
  }

  String create(CreateUserRequest.Builder form) {
    return this.rpc.createUser(form.build()).getId();
  }

  GetUserAccountResponse account(Person person) {
    return account(person.id());
  }

  GetUserAccountResponse account(String id) {
    return this.rpc.getUserAccount(GetUserAccountRequest.newBuilder().setId(id).build());
  }

  GetUserForEditResponse editable(Person person) {
    return editable(person.id());
  }

  GetUserForEditResponse editable(String id) {
    return this.rpc.getUserForEdit(GetUserForEditRequest.newBuilder().setId(id).build());
  }

  /** Opens the form of a person. What it shows is sent along when it is saved. */
  UpdateUserRequest.Builder open(Person person) {
    var shown = editable(person);
    return UpdateUserRequest.newBuilder()
        .setId(person.id())
        .setNick(shown.getNick())
        .setFirstName(shown.getFirstName())
        .setLastName(shown.getLastName())
        .setEmail(shown.getEmail())
        .setAcceptanceYear(shown.getAcceptanceYear())
        .setLanguage(shown.getLanguage())
        .setLoaded(
            LoadedUser.newBuilder()
                .setNick(shown.getNick())
                .setFirstName(shown.getFirstName())
                .setLastName(shown.getLastName())
                .setEmail(shown.getEmail())
                .setAcceptanceYear(shown.getAcceptanceYear())
                .setLanguage(shown.getLanguage()));
  }

  void save(UpdateUserRequest.Builder form) {
    this.rpc.updateUser(form.build());
  }

  void lock(Person person) {
    this.rpc.setUserLocked(
        SetUserLockedRequest.newBuilder().setId(person.id()).setLocked(true).build());
  }

  void unlock(Person person) {
    this.rpc.setUserLocked(
        SetUserLockedRequest.newBuilder().setId(person.id()).setLocked(false).build());
  }

  void delete(Person person) {
    delete(person.id());
  }

  void delete(String id) {
    this.rpc.deleteUser(DeleteUserRequest.newBuilder().setId(id).build());
  }

  /** Returns the link that the admin gives to the person. */
  String resetSignIn(Person person) {
    return this.rpc
        .resetSignIn(ResetSignInRequest.newBuilder().setId(person.id()).build())
        .getRecoveryLink();
  }
}

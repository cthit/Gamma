package it.chalmers.gamma.adapter.primary.rpc.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.admin.AdminFacade;
import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.ClientOwnership;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.datadeletion.DataDeletionFacade;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRecipientRepository;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.directory.DirectoryQueries;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.throttling.ThrottleCounters;
import it.chalmers.gamma.app.throttling.ThrottlingManagementFacade;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.UserGdprTrainingFacade;
import it.chalmers.gamma.app.user.activation.ActivationCodeFacade;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.allowlist.AllowListFacade;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.gdpr.GdprTrainedRepository;
import it.chalmers.gamma.rpc.v1.AddDataDeletionRecipientRequest;
import it.chalmers.gamma.rpc.v1.AllowCidRequest;
import it.chalmers.gamma.rpc.v1.ChangeGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ClearDataDeletionRequestRequest;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeRequest;
import it.chalmers.gamma.rpc.v1.DeleteThrottlingKeyRequest;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.ListActivationCodesRequest;
import it.chalmers.gamma.rpc.v1.ListAdminsRequest;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysRequest;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidRequest;
import it.chalmers.gamma.rpc.v1.RemoveDataDeletionRecipientRequest;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AdminRpcsTest {

  private final UUID me = UUID.randomUUID();
  private final UUID other = UUID.randomUUID();
  private final List<String> calls = new ArrayList<>();

  private final Map<String, Answer> answers = new HashMap<>();

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void everyMethodRefusesASignedInUserWhoIsNotAnAdminBeforeTouchingAnyData() {
    signIn(false);
    List<Executable> calls =
        List.of(
            () ->
                activationCodes()
                    .listActivationCodes(ListActivationCodesRequest.getDefaultInstance()),
            () ->
                activationCodes()
                    .deleteActivationCode(
                        DeleteActivationCodeRequest.newBuilder().setCid("tester").build()),
            () -> admins().listAdmins(ListAdminsRequest.getDefaultInstance()),
            () ->
                admins()
                    .setAdmins(
                        SetAdminsRequest.newBuilder().addUserIds(this.me.toString()).build()),
            () -> gdpr().listGdprTrained(ListGdprTrainedRequest.getDefaultInstance()),
            () ->
                gdpr()
                    .setGdprTrained(
                        SetGdprTrainedRequest.newBuilder().addUserIds(this.me.toString()).build()),
            () ->
                gdpr()
                    .changeGdprTrained(
                        ChangeGdprTrainedRequest.newBuilder()
                            .addAddedUserIds(this.me.toString())
                            .build()),
            () -> dataDeletion().getDataDeletion(GetDataDeletionRequest.getDefaultInstance()),
            () ->
                dataDeletion()
                    .clearDataDeletionRequest(
                        ClearDataDeletionRequestRequest.newBuilder()
                            .setId(UUID.randomUUID().toString())
                            .build()),
            () ->
                dataDeletion()
                    .addDataDeletionRecipient(
                        AddDataDeletionRecipientRequest.newBuilder()
                            .setEmail("dpo@example.org")
                            .build()),
            () ->
                dataDeletion()
                    .removeDataDeletionRecipient(
                        RemoveDataDeletionRecipientRequest.newBuilder()
                            .setEmail("dpo@example.org")
                            .build()),
            () -> allowList().listAllowedCids(ListAllowedCidsRequest.getDefaultInstance()),
            () -> allowList().allowCid(AllowCidRequest.newBuilder().setCid("tester").build()),
            () ->
                allowList()
                    .removeAllowedCid(
                        RemoveAllowedCidRequest.newBuilder().setCid("tester").build()),
            () -> throttling().listThrottlingKeys(ListThrottlingKeysRequest.getDefaultInstance()),
            () ->
                throttling()
                    .deleteThrottlingKey(
                        DeleteThrottlingKeyRequest.newBuilder().setKey("login:1").build()));

    for (Executable call : calls) {
      assertThrows(AccessGuard.AccessDeniedException.class, call);
    }
    assertEquals(List.of(), this.calls);
  }

  @Test
  void savingAdminsOnlyChangesWhoChanged() {
    signIn(true);
    UUID third = UUID.randomUUID();
    List<String> changes = new ArrayList<>();
    var clearedKeys = new ArrayList<UserId>();
    this.answers.put(
        "delete",
        args -> {
          clearedKeys.add((UserId) args[0]);
          return null;
        });
    this.answers.put("getAll", args -> List.of(new UserId(this.me), new UserId(this.other)));
    this.answers.put("lockAdminChanges", args -> null);
    this.answers.put("countUsableAdmins", args -> 1L);
    this.answers.put("lockActiveAdmin", args -> true);
    this.answers.put(
        "setAdmin",
        args -> {
          changes.add(((UserId) args[0]).value() + "=" + args[1]);
          return null;
        });

    admins()
        .setAdmins(
            SetAdminsRequest.newBuilder()
                .addUserIds(this.me.toString())
                .addUserIds(this.me.toString())
                .addUserIds(third.toString())
                .addLoadedUserIds(this.other.toString())
                .addLoadedUserIds(this.me.toString())
                .addLoadedUserIds(this.other.toString())
                .build());

    assertEquals(List.of(third + "=true", this.other + "=false"), changes);
    assertEquals(List.of(new UserId(third)), clearedKeys);
  }

  @Test
  void savingAdminsThatSomeoneElseChangedMeanwhileChangesNothing() {
    signIn(true);
    UUID third = UUID.randomUUID();
    this.answers.put("getAll", args -> List.of(new UserId(this.me), new UserId(this.other)));
    this.answers.put("lockAdminChanges", args -> null);
    this.answers.put("countUsableAdmins", args -> 1L);
    this.answers.put("lockActiveAdmin", args -> true);

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                admins()
                    .setAdmins(
                        SetAdminsRequest.newBuilder()
                            .addUserIds(this.me.toString())
                            .addUserIds(third.toString())
                            .addLoadedUserIds(this.me.toString())
                            .build()));

    assertEquals(RpcCode.ABORTED, error.code());
    assertEquals(AdminRpc.CHANGED_MEANWHILE, error.getMessage());
    assertEquals(false, this.calls.contains("setAdmin"));
    assertTrue(this.calls.indexOf("lockAdminChanges") < this.calls.indexOf("getAll"));
  }

  @Test
  void savingAdminsWithoutTheAdminsItWasLoadedWithChangesNothing() {
    signIn(true);
    this.answers.put("getAll", args -> List.of(new UserId(this.me)));
    this.answers.put("lockAdminChanges", args -> null);
    this.answers.put("countUsableAdmins", args -> 1L);
    this.answers.put("lockActiveAdmin", args -> true);

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                admins()
                    .setAdmins(
                        SetAdminsRequest.newBuilder().addUserIds(this.other.toString()).build()));

    assertEquals(RpcCode.ABORTED, error.code());
    assertEquals(false, this.calls.contains("setAdmin"));
  }

  @Test
  void savingAdminsRefusesIdsThatAreNotUsers() {
    signIn(true);

    RpcException error =
        assertThrows(
            RpcException.class,
            () -> admins().setAdmins(SetAdminsRequest.newBuilder().addUserIds("me").build()));

    assertField(error, "userIds", "Not a user");
    assertEquals(List.of(), this.calls);
  }

  @Test
  void savingNoAdminsAtAllIsRefused() {
    signIn(true);
    this.answers.put("getAll", args -> List.of(new UserId(this.me)));
    this.answers.put("lockAdminChanges", args -> null);
    this.answers.put("countUsableAdmins", args -> 1L);
    this.answers.put("lockActiveAdmin", args -> true);

    RpcException error =
        assertThrows(
            RpcException.class, () -> admins().setAdmins(SetAdminsRequest.getDefaultInstance()));

    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertEquals(false, this.calls.contains("setAdmin"));
  }

  @Test
  void savingGdprTrainedOnlyChangesWhoChanged() {
    signIn(true);
    UUID third = UUID.randomUUID();
    List<String> changes = new ArrayList<>();
    this.answers.put("lockChanges", args -> null);
    this.answers.put("getAll", args -> List.of(new UserId(this.me), new UserId(this.other)));
    this.answers.put(
        "train",
        args -> {
          var users = (List<?>) args[0];
          users.forEach(user -> changes.add(((UserId) user).value() + "=true"));
          return users.size();
        });
    this.answers.put(
        "untrain",
        args -> {
          ((List<?>) args[0]).forEach(user -> changes.add(((UserId) user).value() + "=false"));
          return null;
        });

    gdpr()
        .setGdprTrained(
            SetGdprTrainedRequest.newBuilder()
                .addUserIds(this.me.toString())
                .addUserIds(third.toString())
                .addLoadedUserIds(this.other.toString())
                .addLoadedUserIds(this.me.toString())
                .build());

    assertEquals(List.of(third + "=true", this.other + "=false"), changes);
  }

  @Test
  void aChangeToWhoIsGdprTrainedIsSavedOnlyFromTheListItWasMadeOn() {
    signIn(true);
    UUID third = UUID.randomUUID();
    List<UserId> trained = new ArrayList<>(List.of(new UserId(this.me), new UserId(this.other)));
    this.answers.put("lockChanges", args -> null);
    this.answers.put("people", args -> List.of());
    this.answers.put("getAll", args -> List.copyOf(trained));
    this.answers.put(
        "train",
        args -> {
          ((List<?>) args[0]).forEach(user -> trained.add((UserId) user));
          return ((List<?>) args[0]).size();
        });
    this.answers.put(
        "untrain",
        args -> {
          trained.removeAll((List<?>) args[0]);
          return null;
        });
    String loaded =
        gdpr().listGdprTrained(ListGdprTrainedRequest.getDefaultInstance()).getRevision();
    ChangeGdprTrainedRequest change =
        ChangeGdprTrainedRequest.newBuilder()
            .setLoadedRevision(loaded)
            .addAddedUserIds(third.toString())
            .addRemovedUserIds(this.other.toString())
            .build();

    String saved = gdpr().changeGdprTrained(change).getRevision();

    assertEquals(List.of(new UserId(this.me), new UserId(third)), trained);
    assertEquals(
        saved, gdpr().listGdprTrained(ListGdprTrainedRequest.getDefaultInstance()).getRevision());
    assertEquals(false, saved.equals(loaded));
    this.calls.clear();
    RpcException error = assertThrows(RpcException.class, () -> gdpr().changeGdprTrained(change));
    assertEquals(RpcCode.ABORTED, error.code());
    assertEquals(GdprTrainingRpc.CHANGED_MEANWHILE, error.getMessage());
    assertEquals(false, this.calls.contains("train"));
    assertEquals(false, this.calls.contains("untrain"));
    assertTrue(this.calls.indexOf("lockChanges") < this.calls.indexOf("getAll"));
    assertEquals(List.of(new UserId(this.me), new UserId(third)), trained);
  }

  @Test
  void savingGdprTrainedThatSomeoneElseChangedMeanwhileChangesNothing() {
    signIn(true);
    this.answers.put("lockChanges", args -> null);
    this.answers.put("getAll", args -> List.of(new UserId(this.me)));

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                gdpr()
                    .setGdprTrained(
                        SetGdprTrainedRequest.newBuilder()
                            .addUserIds(this.me.toString())
                            .addUserIds(this.other.toString())
                            .addUserIds(UUID.randomUUID().toString())
                            .addLoadedUserIds(this.me.toString())
                            .addLoadedUserIds(this.other.toString())
                            .build()));

    assertEquals(RpcCode.ABORTED, error.code());
    assertEquals(GdprTrainingRpc.CHANGED_MEANWHILE, error.getMessage());
    assertEquals(false, this.calls.contains("train"));
    assertEquals(false, this.calls.contains("untrain"));
    assertTrue(this.calls.indexOf("lockChanges") < this.calls.indexOf("getAll"));
  }

  @Test
  void savingGdprTrainedRefusesLoadedIdsThatAreNotUsers() {
    signIn(true);

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                gdpr()
                    .setGdprTrained(
                        SetGdprTrainedRequest.newBuilder().addLoadedUserIds("me").build()));

    assertField(error, "loadedUserIds", "Not a user");
    assertEquals(List.of(), this.calls);
  }

  @Test
  void anInvalidCidIsRefusedOnItsField() {
    signIn(true);

    RpcException error =
        assertThrows(
            RpcException.class,
            () -> allowList().allowCid(AllowCidRequest.newBuilder().setCid("A1").build()));

    assertField(
        error, "cid", "Cid length must be between 4 and 12, and only have letters between a - z");
    assertEquals(List.of(), this.calls);
  }

  @Test
  void aCidThatIsAlreadyAllowedOrAUserIsRefusedOnItsField() {
    signIn(true);
    this.answers.put("findId", args -> java.util.Optional.empty());
    this.answers.put(
        "allow",
        args -> {
          throw new AllowListRepository.AlreadyAllowedException();
        });

    RpcException allowed =
        assertThrows(
            RpcException.class,
            () -> allowList().allowCid(AllowCidRequest.newBuilder().setCid("tester").build()));
    assertField(allowed, "cid", "The cid is already allowed");

    this.answers.put("findId", args -> java.util.Optional.of(new UserId(this.other)));
    RpcException user =
        assertThrows(
            RpcException.class,
            () -> allowList().allowCid(AllowCidRequest.newBuilder().setCid("tester").build()));
    assertField(user, "cid", "The cid already has an account");
  }

  @Test
  void anInvalidOrTooLongRecipientIsRefusedOnItsField() {
    signIn(true);

    for (String email : List.of("not an email", "a".repeat(95) + "@example.org")) {
      RpcException error =
          assertThrows(
              RpcException.class,
              () ->
                  dataDeletion()
                      .addDataDeletionRecipient(
                          AddDataDeletionRecipientRequest.newBuilder().setEmail(email).build()));
      assertField(error, "email", "Not a valid email");
    }
    assertEquals(List.of(), this.calls);
  }

  @Test
  void aRecipientWhoAlreadyGetsTheEmailIsRefusedOnItsField() {
    signIn(true);
    this.answers.put(
        "add",
        args -> {
          assertEquals(new Email("dpo@example.org"), args[0]);
          throw new DataDeletionRecipientRepository.RecipientAlreadyExistsException();
        });

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                dataDeletion()
                    .addDataDeletionRecipient(
                        AddDataDeletionRecipientRequest.newBuilder()
                            .setEmail(" dpo@example.org ")
                            .build()));

    assertField(error, "email", "Already gets the email");
  }

  @Test
  void clearingARequestThatIsNotAnIdIsNotFound() {
    signIn(true);

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                dataDeletion()
                    .clearDataDeletionRequest(
                        ClearDataDeletionRequestRequest.newBuilder().setId("1").build()));

    assertEquals(RpcCode.NOT_FOUND, error.code());
    assertEquals(List.of(), this.calls);
  }

  private static void assertField(RpcException error, String field, String message) {
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    FieldViolations violations = (FieldViolations) error.details().getFirst();
    assertEquals(field, violations.getViolations(0).getField());
    assertEquals(message, violations.getViolations(0).getMessage());
  }

  private AccessGuard accessGuard() {
    return new AccessGuard(new AuthenticationExtractor(), fake(ClientOwnership.class));
  }

  private ActivationCodeRpc activationCodes() {
    return new ActivationCodeRpc(
        new ActivationCodeFacade(
            accessGuard(), fake(UserActivationRepository.class), fake(MailService.class)));
  }

  private AdminRpc admins() {
    AdminRepository admins = fake(AdminRepository.class);
    RecentSignIn recent = fake(RecentSignIn.class);
    this.answers.putIfAbsent("isRecent", args -> true);
    return new AdminRpc(
        new AdminFacade(
            accessGuard(),
            admins,
            fake(RecoveryKeyRepository.class),
            recent,
            new UsableAdminGuard(admins, new AuthenticationExtractor())),
        users());
  }

  private GdprTrainingRpc gdpr() {
    return new GdprTrainingRpc(
        new UserGdprTrainingFacade(accessGuard(), fake(GdprTrainedRepository.class)), users());
  }

  private DataDeletionRpc dataDeletion() {
    return new DataDeletionRpc(
        new DataDeletionFacade(
            accessGuard(),
            fake(DataDeletionRequestRepository.class),
            fake(DataDeletionRecipientRepository.class),
            fake(PublicProfiles.class)));
  }

  private AllowListRpc allowList() {
    return new AllowListRpc(
        new AllowListFacade(
            accessGuard(), fake(AllowListRepository.class), fake(UserRepository.class)),
        new ActivationCodeFacade(
            accessGuard(), fake(UserActivationRepository.class), fake(MailService.class)));
  }

  private ThrottlingRpc throttling() {
    return new ThrottlingRpc(
        new ThrottlingManagementFacade(accessGuard(), fake(ThrottleCounters.class)));
  }

  private Yearbook users() {
    return new Yearbook(accessGuard(), fake(DirectoryQueries.class));
  }

  private interface Answer {
    Object apply(Object[] args) throws Exception;
  }

  @SuppressWarnings("unchecked")
  private <T> T fake(Class<T> type) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                  case "hashCode" -> System.identityHashCode(proxy);
                  case "equals" -> proxy == args[0];
                  default -> type.getSimpleName();
                };
              }
              this.calls.add(method.getName());
              Answer answer = this.answers.get(method.getName());
              if (answer == null) {
                throw new AssertionError(
                    "Unexpected " + type.getSimpleName() + "." + method.getName());
              }
              return answer.apply(args);
            });
  }

  private void signIn(boolean admin) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(new UserId(this.me), admin), null, List.of()));
  }
}

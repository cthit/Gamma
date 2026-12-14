package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.directory.GroupCatalog;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.CreateGroupRequest;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.UpdateGroupRequest;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.unit.DataSize;

class GroupNameTakenTest {

  private static final GroupFields FIELDS =
      GroupFields.newBuilder()
          .setName("digit")
          .setPrettyName("digIT")
          .setSuperGroupId(UUID.randomUUID().toString())
          .build();

  private final GroupsRpc groups =
      new GroupsRpc(
          null,
          new GroupFacade(null, null) {
            @Override
            public UUID createWithMembers(NewGroup details, List<ShallowMember> members) {
              throw new NameTakenRuntimeException();
            }

            @Override
            public void updateWithMembers(UpdateGroup details, List<ShallowMember> members) {
              throw new NameTakenRuntimeException();
            }
          },
          new GroupCatalog(null, null) {
            @Override
            public boolean nameTaken(UUID id, String name) {
              return false;
            }
          },
          null,
          null,
          null,
          DataSize.ofMegabytes(2));

  @BeforeEach
  void signIn() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(new UserId(UUID.randomUUID()), true), null, List.of()));
  }

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void aNameTakenAfterTheFormWasCheckedIsShownOnTheNameField() {
    assertNameTaken(
        () -> groups.createGroup(CreateGroupRequest.newBuilder().setGroup(FIELDS).build()));
    assertNameTaken(() ->
        groups.updateGroup(
            UpdateGroupRequest.newBuilder()
                .setId(UUID.randomUUID().toString())
                .setGroup(FIELDS)
                .build()));
  }

  private static void assertNameTaken(Executable call) {
    RpcException error = assertThrows(RpcException.class, call);
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    FieldViolation violation =
        ((FieldViolations) error.details().getFirst()).getViolationsList().getFirst();
    assertEquals("name", violation.getField());
    assertEquals("Group with name already exists", violation.getMessage());
  }
}

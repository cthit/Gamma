package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.SuperGroupFields;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SuperGroupFieldsTest {

  private static SuperGroupFields.Builder valid() {
    return SuperGroupFields.newBuilder()
        .setName("digit")
        .setPrettyName("digIT")
        .setType("committee")
        .setSvDescription("Datorföreningen")
        .setEnDescription("");
  }

  @Test
  void validFieldsAreTrimmed() {
    SuperGroupFields fields =
        SuperGroupsRpc.checked(valid().setName(" digit ").setPrettyName(" digIT ").build());
    assertEquals("digit", fields.getName());
    assertEquals("digIT", fields.getPrettyName());
  }

  @Test
  void omittedLinkKeepsTheExistingTargetWhileAnExplicitEmptyValueRemovesIt() {
    var previous = Optional.of(SuperGroupId.generate());
    var fields = valid().setType("alumni");
    assertEquals(
        previous,
        SuperGroupsRpc.alumniChange(SuperGroupsRpc.checked(fields.build())).apply(previous));
    assertEquals(
        Optional.empty(),
        SuperGroupsRpc.alumniChange(SuperGroupsRpc.checked(fields.setAlumniOf(" ").build()))
            .apply(previous));
    var target = SuperGroupId.generate();
    assertEquals(
        Optional.of(target),
        SuperGroupsRpc.alumniChange(
                SuperGroupsRpc.checked(fields.setAlumniOf(" " + target.value() + " ").build()))
            .apply(previous));
  }

  @Test
  void malformedAndNonAlumniLinksAreFieldErrors() {
    for (var fields :
        List.of(
            valid().setType("alumni").setAlumniOf("not-a-group"),
            valid().setAlumniOf(SuperGroupId.generate().value().toString()))) {
      var failure =
          assertThrows(RpcException.class, () -> SuperGroupsRpc.alumniChange(fields.build()));
      assertEquals(RpcCode.INVALID_ARGUMENT, failure.code());
      assertEquals(
          "alumniOf", ((FieldViolations) failure.details().getFirst()).getViolations(0).getField());
    }
  }

  @Test
  void everyInvalidFieldIsReported() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                SuperGroupsRpc.checked(
                    valid()
                        .setName("Digit!")
                        .setPrettyName("")
                        .setType("")
                        .setEnDescription("<img>")
                        .build()));
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    List<String> fields =
        ((FieldViolations) error.details().getFirst())
            .getViolationsList().stream().map(FieldViolation::getField).toList();
    assertEquals(List.of("name", "prettyName", "enDescription", "type"), fields);
  }
}

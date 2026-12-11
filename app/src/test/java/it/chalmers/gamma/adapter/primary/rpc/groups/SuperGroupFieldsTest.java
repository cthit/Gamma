package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.SuperGroupFields;
import java.util.List;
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

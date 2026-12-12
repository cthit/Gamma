package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PublicProfileTest {
  @Test
  void directoryProfilesOnlyContainPublicFields() {
    var fields = PublicProfile.class.getRecordComponents();
    assertEquals(
        List.of(
            String.class,
            String.class,
            String.class,
            String.class,
            UUID.class,
            int.class,
            String.class),
        Arrays.stream(fields).map(RecordComponent::getType).toList());
    assertEquals(
        List.of("cid", "nick", "firstName", "lastName", "id", "acceptanceYear", "avatarVersion"),
        Arrays.stream(fields).map(RecordComponent::getName).toList());
  }
}

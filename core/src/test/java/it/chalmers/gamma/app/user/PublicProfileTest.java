package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PublicProfileTest {
  @Test
  void directoryProfilesOnlyContainPublicFields() {
    assertEquals(
        List.of("cid", "nick", "firstName", "lastName", "id", "acceptanceYear", "avatarVersion"),
        Arrays.stream(PublicProfile.class.getRecordComponents())
            .map(RecordComponent::getName)
            .toList());
  }
}

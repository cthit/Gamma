package it.chalmers.gamma.adapter.primary.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.user.UserFacade;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PeopleSearchTest {

  private static final UserFacade.UserDTO JIM =
      new UserFacade.UserDTO("jhalpert", "Big Tuna", "Jim", "Halpert", UUID.randomUUID(), 2005);
  private static final UserFacade.UserDTO AKE =
      new UserFacade.UserDTO("akeand", "Åke-påk", "Åke", "Andersson", UUID.randomUUID(), 2020);

  @ParameterizedTest
  @ValueSource(
      strings = {
        "jim halpert",
        "Jim Halpert",
        "halpert jim",
        "halpert",
        "jim",
        "big tuna",
        "tuna",
        "jhal",
        "alpert",
        ""
      })
  void findsByAnyMixOfNameNickAndCid(String query) {
    assertTrue(PeopleSearch.matches(JIM, query));
  }

  @ParameterizedTest
  @ValueSource(strings = {"jim beesly", "pam", "im halpert", "halperts"})
  void everyWordMustMatch(String query) {
    assertFalse(PeopleSearch.matches(JIM, query));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ake", "Åke andersson", "pak", "ake-pak"})
  void ignoresAccents(String query) {
    assertTrue(PeopleSearch.matches(AKE, query));
  }
}

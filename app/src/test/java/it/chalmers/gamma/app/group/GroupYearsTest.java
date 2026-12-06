package it.chalmers.gamma.app.group;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.group.domain.GroupYears;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GroupYearsTest {

  @Test
  void showsYearsWithTwoDigits() {
    assertEquals(
        "hookit 23", GroupYears.displayName("hookit", Optional.of(GroupYears.single(2023))));
    assertEquals("digIT 05", GroupYears.displayName("digIT", Optional.of(GroupYears.single(2005))));
    assertEquals(
        "RevisIT 24/25", GroupYears.displayName("RevisIT", Optional.of(GroupYears.span(2024))));
    assertEquals(
        "styrIT 99/00", GroupYears.displayName("styrIT", Optional.of(GroupYears.span(1999))));
    assertEquals("Kandidatmiddagen", GroupYears.displayName("Kandidatmiddagen", Optional.empty()));
  }

  @Test
  void nextKeepsTheKindOfYears() {
    assertEquals(GroupYears.single(2024), GroupYears.single(2023).next());
    assertEquals(GroupYears.span(2025), GroupYears.span(2024).next());
  }

  @Test
  void suggestsThisYearOrNextYear() {
    assertEquals(
        GroupYears.single(2026),
        GroupFacade.suggestedYears(
            GroupYears.single(2023), List.of(GroupYears.single(2023)), 2026));
    assertEquals(
        GroupYears.single(2027),
        GroupFacade.suggestedYears(
            GroupYears.single(2025),
            List.of(GroupYears.single(2025), GroupYears.single(2026)),
            2026));
    assertEquals(
        GroupYears.span(2026),
        GroupFacade.suggestedYears(GroupYears.span(2025), List.of(GroupYears.span(2025)), 2026));
    assertEquals(
        GroupYears.span(2027),
        GroupFacade.suggestedYears(GroupYears.span(2026), List.of(GroupYears.span(2026)), 2026));
  }

  @Test
  void rejectsYearsThatAreNotATerm() {
    assertThrows(IllegalArgumentException.class, () -> new GroupYears(2024, 2026));
    assertThrows(IllegalArgumentException.class, () -> new GroupYears(2024, 2024));
    assertThrows(IllegalArgumentException.class, () -> GroupYears.single(1989));
    assertThrows(IllegalArgumentException.class, () -> GroupYears.of(null, 2025));
    assertEquals(Optional.empty(), GroupYears.of(null, null));
  }

  @ParameterizedTest
  @CsvSource({
    "digit2025, 2025, , digit2026",
    "hookit23, 2023, , hookit24",
    "revisit2425, 2024, 2025, revisit2526",
    "styrit20242025, 2024, 2025, styrit20252026",
    "kaffe24, 2024, 2025, kaffe25",
    "kandidatmiddagen, 2024, , "
  })
  void movesTheYearsInTheShortName(String name, int start, Integer end, String expected) {
    GroupYears years = new GroupYears(start, end);
    assertEquals(expected, GroupFacade.nextName(name, years, years.next()));
  }
}

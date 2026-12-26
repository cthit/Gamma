package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.STALE;
import static it.chalmers.gamma.groups.Requests.superGroupFields;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.AlumniDecision;
import it.chalmers.gamma.rpc.v1.AlumniLink;
import it.chalmers.gamma.rpc.v1.ListAlumniLinksRequest;
import it.chalmers.gamma.rpc.v1.ReviewAlumniSuggestionRequest;
import it.chalmers.gamma.rpc.v1.ReviewAlumniSuggestionResponse;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Gamma suggests which current group an alumni group belongs to, and an admin decides. */
class AlumniSuggestionsTest extends GammaTest {

  private Person alice;
  private UUID digit;
  private UUID didit;
  private SuperGroupsServiceRpc superGroups;

  @BeforeEach
  void theAlumniOfDigit() {
    this.alice = this.given.admin("alice");
    this.digit = superGroup("digIT", "committee");
    this.didit = superGroup("didIT", "alumni");
    this.superGroups = signIn(this.alice).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void aSuggestionShowsWhatItIsBasedOn() {
    term(didit, "digIT", 2023, 2024);
    term(didit, "DIGIT", 2020, null);

    var link = link(didit);

    assertThat(link.getAlumni().getPrettyName()).isEqualTo("didIT");
    assertThat(link.getAlumni().getVersion()).isEqualTo(1);
    var suggestion = link.getSuggestion();
    assertThat(suggestion.getCurrent().getId()).isEqualTo(digit.toString());
    assertThat(suggestion.getCurrent().getPrettyName()).isEqualTo("digIT");
    assertThat(suggestion.getCurrent().getVersion()).isEqualTo(1);
    assertThat(suggestion.getTerms()).isEqualTo(2);
    assertThat(suggestion.getFirstYear()).isEqualTo(2020);
    assertThat(suggestion.getLastYear()).isEqualTo(2024);
    assertThat(suggestion.getNamesList()).containsExactlyInAnyOrder("digIT", "DIGIT");
    assertThat(suggestion.getDismissed()).isFalse();
  }

  @Test
  void anEarlierNameOfTheCurrentGroupMatchesToo() {
    term(digit, "Former name", 2001, null);
    term(didit, "\tformer name ", 2002, null);
    term(didit, "digit", 2003, null);

    assertThat(link(didit).getSuggestion().getCurrent().getId()).isEqualTo(digit.toString());
  }

  @Test
  void aTypeFromBeforeTypesHadOnlySmallLettersCountsAsAlumniToo() {
    var old = superGroup("Old digIT", "Alumni");
    term(old, "digIT", 2003, null);

    assertThat(link(old).getSuggestion().getCurrent().getId()).isEqualTo(digit.toString());
  }

  @Test
  void everyTermMustPointToOneAndTheSameGroup() {
    superGroup("styrIT", "board");
    superGroup("P.R.I.T.", "committee");
    superGroup("Common", "committee");
    superGroup("Common", "society");
    superGroup("  ", "society");
    term(digit, "Undated name", null, null);
    term(superGroup("Ambiguous", "alumni"), "Common", 2024, null);
    var mixed = superGroup("Mixed", "alumni");
    term(mixed, "styrIT", 2023, null);
    term(mixed, "digIT", 2024, null);
    var unknown = superGroup("Unknown", "alumni");
    term(unknown, "No match", 2022, null);
    term(unknown, "digIT", 2023, null);
    var undated = superGroup("Undated", "alumni");
    term(undated, "digIT", null, null);
    term(undated, "digIT", 2023, null);
    term(superGroup("Undated current", "alumni"), "Undated name", 2023, null);
    term(superGroup("Blank", "alumni"), "\t ", 2023, null);
    term(superGroup("Other punctuation", "alumni"), "PRIT", 2023, null);

    var links = links();

    assertThat(links)
        .extracting(link -> link.getAlumni().getPrettyName())
        .as("didIT has no terms at all")
        .containsExactly(
            "Ambiguous",
            "Blank",
            "didIT",
            "Mixed",
            "Other punctuation",
            "Undated",
            "Undated current",
            "Unknown");
    assertThat(links)
        .extracting(AlumniLink::getStatusCase)
        .containsOnly(AlumniLink.StatusCase.STATUS_NOT_SET);
  }

  @Test
  void connectingLinksBothYearbooks() {
    term(didit, "digIT", 2023, null);

    review(1, 1, AlumniDecision.ALUMNI_DECISION_CONNECT);

    var link = link(didit);
    assertThat(link.getStatusCase()).isEqualTo(AlumniLink.StatusCase.LINKED);
    assertThat(link.getLinked().getId()).isEqualTo(digit.toString());
    assertThat(link.getLinked().getPrettyName()).isEqualTo("digIT");
    assertThat(link.getLinked().getVersion()).isEqualTo(2);
    assertThat(link.getAlumni().getVersion()).isEqualTo(2);
    assertThat(db.queryForObject("SELECT super_group_id FROM g_group", UUID.class))
        .isEqualTo(didit);
  }

  @Test
  void keepingThemApartIsRememberedAndCanBeRegretted() {
    term(didit, "digIT", 2023, null);

    review(1, 1, AlumniDecision.ALUMNI_DECISION_KEEP_SEPARATE);

    var kept = link(didit);
    assertThat(kept.getSuggestion().getDismissed()).isTrue();
    assertThat(kept.getSuggestion().getCurrent().getVersion()).isEqualTo(1);
    assertThat(kept.getAlumni().getVersion()).isEqualTo(2);

    review(2, 1, AlumniDecision.ALUMNI_DECISION_CONNECT);

    assertThat(link(didit).hasLinked()).isTrue();
  }

  @Test
  void keepingThemApartIsRememberedWhenTheAlumniGroupIsEdited() {
    term(didit, "digIT", 2023, null);
    review(1, 1, AlumniDecision.ALUMNI_DECISION_KEEP_SEPARATE);

    superGroups.updateSuperGroup(
        update(didit, 2, superGroupFields("didit", "alumni").setPrettyName("Old didIT")));

    assertThat(link(didit).getSuggestion().getDismissed()).isTrue();
  }

  @Test
  void aLinkThatWasRemovedIsNotSuggestedAsNew() {
    term(didit, "digIT", 2023, null);
    review(1, 1, AlumniDecision.ALUMNI_DECISION_CONNECT);

    superGroups.updateSuperGroup(
        update(
            didit, 2, superGroupFields("didit", "alumni").setPrettyName("didIT").setAlumniOf("")));

    assertThat(link(didit).getSuggestion().getDismissed()).isTrue();
  }

  @Test
  void aDecisionAboutSomethingElseThanWhatIsSuggestedNowIsRefused() {
    var styrit = superGroup("styrIT", "board");
    term(didit, "digIT", 2023, null);
    var connect = AlumniDecision.ALUMNI_DECISION_CONNECT;

    assertStale(() -> send(review(didit, 0, digit, 1, connect)));
    assertStale(() -> send(review(didit, 1, digit, 0, connect)));
    assertStale(() -> send(review(didit, 1, styrit, 1, connect)));
    assertStale(() -> send(review(digit, 1, didit, 1, connect)));

    assertThat(link(didit).hasSuggestion()).isTrue();
    assertThat(link(didit).getAlumni().getVersion()).isEqualTo(1);
  }

  @Test
  void aDecisionIsOnlyAboutOneAlumniGroup() {
    var old = superGroup("Old digIT", "alumni");
    term(didit, "digIT", 2023, null);
    term(old, "digIT", 2003, null);

    review(1, 1, AlumniDecision.ALUMNI_DECISION_CONNECT);

    assertThat(link(didit).hasLinked()).isTrue();
    assertThat(link(old).hasSuggestion()).isTrue();
    assertThat(link(old).getAlumni().getVersion()).isEqualTo(1);
  }

  @Test
  void aDecisionIsMadeOnlyOnce() {
    term(didit, "digIT", 2023, null);
    review(1, 1, AlumniDecision.ALUMNI_DECISION_CONNECT);

    assertStale(() -> review(1, 1, AlumniDecision.ALUMNI_DECISION_CONNECT));
    assertStale(() -> review(2, 2, AlumniDecision.ALUMNI_DECISION_KEEP_SEPARATE));

    assertThat(link(didit).hasLinked()).isTrue();
  }

  @Test
  void aTermAddedSinceTheSuggestionWasShownCanEndIt() {
    term(didit, "digIT", 2023, null);
    term(didit, "Something else", 2024, null);

    assertStale(() -> review(1, 1, AlumniDecision.ALUMNI_DECISION_CONNECT));

    assertThat(link(didit).getStatusCase()).isEqualTo(AlumniLink.StatusCase.STATUS_NOT_SET);
  }

  @Test
  void aDecisionMustBeChosenAndTheGroupsExist() {
    var undecided = refused(() -> review(1, 1, AlumniDecision.ALUMNI_DECISION_UNSPECIFIED));
    var malformed =
        refused(() ->
            superGroups.reviewAlumniSuggestion(
                ReviewAlumniSuggestionRequest.newBuilder()
                    .setAlumniId("didit")
                    .setCurrentId(digit.toString())
                    .setDecision(AlumniDecision.ALUMNI_DECISION_CONNECT)
                    .build()));

    assertThat(undecided.fields())
        .containsExactly(entry("decision", "Choose how to handle the suggestion."));
    assertThat(malformed.fields())
        .containsExactly(
            entry("alumniOf", "Choose an existing group outside Alumni or remove the link."));
  }

  @Test
  void anApprovalDuringARenameOfTheCurrentGroupIsDecidedAfterIt() {
    term(didit, "digIT", 2001, null);
    var second = signIn(alice).rpc(SuperGroupsServiceRpc.class);
    var third = signIn(alice).rpc(SuperGroupsServiceRpc.class);

    // Holding the description stops the rename half way, after it has changed the super group.
    try (var descriptionLock =
        hold(
            "SELECT 1 FROM g_text WHERE text_id=(SELECT description FROM g_super_group WHERE super_group_id=?) FOR UPDATE",
            digit)) {
      var rename =
          descriptionLock.next(() ->
              superGroups.updateSuperGroup(
                  update(
                      digit, 1, superGroupFields("digit", "committee").setPrettyName("New name"))));
      var approval =
          descriptionLock.next(() ->
              second.reviewAlumniSuggestion(
                  review(didit, 1, digit, 1, AlumniDecision.ALUMNI_DECISION_CONNECT).build()));
      var linking =
          descriptionLock.next(() ->
              third.updateSuperGroup(
                  update(
                      didit,
                      2,
                      superGroupFields("didit", "alumni").setAlumniOf(digit.toString()))));

      assertThat(
              db.queryForList(
                  "SELECT 1 FROM g_super_group WHERE super_group_id=? FOR NO KEY UPDATE NOWAIT",
                  didit))
          .as("someone who waits for the current group does not hold the alumni group")
          .hasSize(1);

      descriptionLock.commit();
      rename.answer();
      assertThat(refused(approval::answer).text()).isEqualTo(STALE);
      assertThat(refused(linking::answer).text()).isEqualTo(STALE);
    }
    assertThat(link(didit).getStatusCase()).isEqualTo(AlumniLink.StatusCase.STATUS_NOT_SET);
    assertThat(link(didit).getAlumni().getVersion()).isEqualTo(1);
  }

  @Test
  void twoAlumniGroupsCanExchangeTheirCurrentGroupsAtTheSameTime() {
    var styrit = superGroup("styrIT", "board");
    var dstyrit = superGroup("dstyrIT", "alumni");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", digit, didit);
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", styrit, dstyrit);
    var other = signIn(alice).rpc(SuperGroupsServiceRpc.class);
    int diditVersion = link(didit).getAlumni().getVersion();
    int dstyritVersion = link(dstyrit).getAlumni().getVersion();

    var calls =
        hold("SELECT 1 FROM g_super_group WHERE super_group_id=? FOR NO KEY UPDATE", didit)
            .inOrder(
                () ->
                    superGroups.updateSuperGroup(
                        update(
                            didit,
                            diditVersion,
                            superGroupFields("didit", "alumni").setAlumniOf(styrit.toString()))),
                () ->
                    other.updateSuperGroup(
                        update(
                            dstyrit,
                            dstyritVersion,
                            superGroupFields("dstyrit", "alumni").setAlumniOf(digit.toString()))));

    assertThat(calls).extracting(Background::outcome).containsExactly("done", "done");
    assertThat(link(didit).getLinked().getId()).isEqualTo(styrit.toString());
    assertThat(link(dstyrit).getLinked().getId()).isEqualTo(digit.toString());
  }

  private int names;

  private UUID superGroup(String prettyName, String type) {
    var id = given.superGroup("super-" + names++, type);
    db.update("UPDATE g_super_group SET pretty_name=? WHERE super_group_id=?", prettyName, id);
    return id;
  }

  private void term(UUID superGroup, String prettyName, Integer start, Integer end) {
    var id = given.group("group-" + names++, superGroup, start, end);
    db.update("UPDATE g_group SET pretty_name=? WHERE group_id=?", prettyName, id);
  }

  private List<AlumniLink> links() {
    return superGroups.listAlumniLinks(ListAlumniLinksRequest.getDefaultInstance()).getLinksList();
  }

  private AlumniLink link(UUID alumni) {
    return links().stream()
        .filter(link -> link.getAlumni().getId().equals(alumni.toString()))
        .findFirst()
        .orElseThrow();
  }

  private ReviewAlumniSuggestionResponse review(
      int version, int currentVersion, AlumniDecision decision) {
    return send(review(didit, version, digit, currentVersion, decision));
  }

  private ReviewAlumniSuggestionResponse send(ReviewAlumniSuggestionRequest.Builder review) {
    return superGroups.reviewAlumniSuggestion(review.build());
  }

  private static ReviewAlumniSuggestionRequest.Builder review(
      UUID alumni, int version, UUID current, int currentVersion, AlumniDecision decision) {
    return ReviewAlumniSuggestionRequest.newBuilder()
        .setAlumniId(alumni.toString())
        .setVersion(version)
        .setCurrentId(current.toString())
        .setCurrentVersion(currentVersion)
        .setDecision(decision);
  }

  private static void assertStale(Runnable decision) {
    var refused = refused(decision);

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(STALE);
  }
}

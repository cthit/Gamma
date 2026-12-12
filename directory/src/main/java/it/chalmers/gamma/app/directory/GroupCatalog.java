package it.chalmers.gamma.app.directory;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.directory.GroupQueries.Term;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.Name;
import java.time.Year;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class GroupCatalog {
  private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");

  private final AccessGuard access;
  private final GroupQueries queries;

  public GroupCatalog(AccessGuard access, GroupQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public boolean nameTaken(UUID id, String name) {
    access.require(isSignedIn());
    return queries
        .named(new Name(name))
        .filter(existing -> !existing.value().equals(id))
        .isPresent();
  }

  public boolean exists(UUID id) {
    access.require(isSignedIn());
    return queries.exists(new GroupId(id));
  }

  public List<GroupSummary> groups() {
    access.requireEither(isSignedIn(), isClientApi());
    return queries.groups();
  }

  public Optional<NewGroupSuggestion> suggestNext(UUID superGroupId) {
    access.require(isAdmin());
    List<Term> terms = queries.terms(new SuperGroupId(superGroupId));
    var taken = terms.stream().flatMap(term -> term.years().stream()).toList();
    int thisYear = Year.now(SWEDEN).getValue();
    return terms.stream()
        .max(Comparator.comparingInt(Term::year).thenComparing(Term::createdAt))
        .map(latest -> {
          if (latest.years().isEmpty())
            return new NewGroupSuggestion(null, latest.prettyName(), null, null);
          var previous = latest.years().orElseThrow();
          var next = GroupYears.suggestedYears(previous, taken, thisYear);
          return new NewGroupSuggestion(
              GroupYears.nextName(latest.name(), previous, next),
              latest.prettyName(),
              next.start(),
              next.end());
        });
  }

  public record NewGroupSuggestion(
      String name, String prettyName, Integer yearStart, Integer yearEnd) {}
}

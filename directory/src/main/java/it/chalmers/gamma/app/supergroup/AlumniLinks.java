package it.chalmers.gamma.app.supergroup;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public class AlumniLinks {
  private final AccessGuard access;
  private final Store store;

  public AlumniLinks(AccessGuard access, Store store) {
    this.access = access;
    this.store = store;
  }

  public List<Entry> list() {
    access.require(isAdmin());
    return store.list();
  }

  public void review(Review review) {
    access.require(isAdmin());
    store.review(review);
  }

  public record Group(SuperGroupId id, String name, int version) {}

  public record Entry(Group alumni, Status status) {}

  public sealed interface Status permits Separate, Linked, Suggestion {}

  public record Separate() implements Status {}

  public record Linked(Group current) implements Status {}

  public record Suggestion(
      Group current, int terms, int firstYear, int lastYear, List<String> names, boolean dismissed)
      implements Status {
    public Suggestion {
      names = List.copyOf(names);
    }
  }

  public enum Decision {
    CONNECT,
    KEEP_SEPARATE
  }

  public record Review(
      SuperGroupId alumni,
      int version,
      SuperGroupId current,
      int currentVersion,
      Decision decision) {
    public Review {
      Objects.requireNonNull(alumni);
      Objects.requireNonNull(current);
      Objects.requireNonNull(decision);
    }
  }

  public interface Store {
    List<Entry> list();

    void review(Review review);
  }
}

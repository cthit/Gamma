package it.chalmers.gamma.accounts;

import static java.util.stream.Collectors.toUnmodifiableSet;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who has been trained in GDPR. */
@Service
public class GdprTraining {
  /** The revision tells whether someone changed the list since a page loaded it. */
  record Trained(Set<UserId> users, String revision) {
    private Trained(Set<UserId> users) {
      this(users, revisionOf(users));
    }
  }

  private final Db db;

  GdprTraining(Db db) {
    this.db = db;
  }

  public boolean has(UserId user) {
    return this.db.exists("SELECT 1 FROM g_gdpr_trained WHERE user_id=?", user);
  }

  Trained list() {
    return new Trained(
        this.db
            .list("SELECT user_id FROM g_gdpr_trained", row -> new UserId(row.uuid("user_id")))
            .stream()
            .collect(toUnmodifiableSet()));
  }

  @Transactional
  public void replace(Set<UserId> loaded, Set<UserId> after) {
    this.db.lock(Lock.GDPR_TRAINED);
    var before = list().users();
    if (!before.equals(loaded)) throw changedMeanwhile();
    change(before, after);
  }

  /** The new revision, so that the page can go on from there. Removed wins over added. */
  @Transactional
  public String change(String loadedRevision, Set<UserId> added, Set<UserId> removed) {
    this.db.lock(Lock.GDPR_TRAINED);
    var before = list();
    if (!before.revision().equals(loadedRevision)) throw changedMeanwhile();
    var after = new HashSet<>(before.users());
    after.addAll(added);
    after.removeAll(removed);
    change(before.users(), after);
    return revisionOf(after);
  }

  private void change(Set<UserId> before, Set<UserId> after) {
    var added = new HashSet<>(after);
    added.removeAll(before);
    var removed = new HashSet<>(before);
    removed.removeAll(after);
    if (!added.isEmpty() && train(added) != added.size()) throw changedMeanwhile();
    if (!removed.isEmpty()) {
      this.db.update("DELETE FROM g_gdpr_trained WHERE user_id = ANY (?)", removed);
    }
  }

  /** Skips those who were deleted. The number of people it was new for. */
  public int train(Set<UserId> users) {
    return this.db.update(
        """
        INSERT INTO g_gdpr_trained(user_id,created_at)
        SELECT user_id,now() FROM g_user WHERE user_id = ANY (?) FOR KEY SHARE
        ON CONFLICT DO NOTHING
        """,
        users);
  }

  private static Refusal changedMeanwhile() {
    return Refusal.changed(
        "Someone else changed who is GDPR trained since this page was loaded, so nothing was saved."
            + " Reload the page to see who is GDPR trained now, then make your changes again.");
  }

  private static String revisionOf(Set<UserId> users) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      users.stream()
          .map(UserId::value)
          .sorted()
          .forEach(user -> digest.update(user.toString().getBytes(StandardCharsets.US_ASCII)));
      return HexFormat.of().formatHex(digest.digest(), 0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

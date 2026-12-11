package it.chalmers.gamma.adapter.secondary.jpa.util;

import it.chalmers.gamma.app.common.StaleDomainObjectException;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.time.Instant;
import java.util.Optional;

@MappedSuperclass
public abstract class MutableEntity<ID> extends AbstractEntity<ID> {

  /**
   * It is the responsibility of each entity converter to manage the version. Not
   * using @jakarta.persistence.Version since it doesn't handle foreign keys such as members for a
   * group.
   */
  @Column(name = "version")
  private int version;

  @Column(name = "updated_at")
  private Instant updatedAt;

  @Override
  protected void onCreate() {
    super.onCreate();
    updatedAt = Instant.now();
  }

  protected MutableEntity() {
    this.version = 0;
  }

  /**
   * Checks the version that a change was made from against the version stored now, read with its
   * row locked until the transaction ends ({@code SELECT version ... FOR NO KEY UPDATE}). Check it
   * before reading the entity to change: a change that another transaction commits between that
   * read and the write would otherwise pass {@link #increaseVersion(int)}, which compares with the
   * version as read, and be undone unseen.
   *
   * <p>The lock is the one that writing the row takes anyway, so other changes of the row and its
   * deletion wait for it. Rows that only refer to it, such as a membership that refers to a post or
   * a user, don't: a save that adds a group's members locks those posts and users for their keys as
   * it goes, in its own order, and would otherwise wait on a save of several of them that waits on
   * it in turn.
   *
   * @param lockedVersion the stored version, read with the row locked, or empty when there is no
   *     such row
   * @param currentVersion the version the change was made from: 0 for a row that is new
   * @throws StaleDomainObjectException when it has changed since, or when a row that the change was
   *     made from is gone: it was deleted after it was read
   */
  public static void requireVersion(Optional<Integer> lockedVersion, int currentVersion) {
    boolean stale =
        lockedVersion.isEmpty() ? currentVersion != 0 : lockedVersion.get() != currentVersion;
    if (stale) {
      throw new StaleDomainObjectException();
    }
  }

  /**
   * Like {@link #requireVersion}, for a change that only updates a row that is already there, such
   * as a user's or an api key's settings: version 0 is the version of a row that has never changed,
   * not of a new one, so a row that is gone is never written anew.
   *
   * @throws StaleDomainObjectException when it has changed since, or when it is gone: it was
   *     deleted after it was read
   */
  public static void requireExistingVersion(Optional<Integer> lockedVersion, int currentVersion) {
    if (lockedVersion.isEmpty() || lockedVersion.get() != currentVersion) {
      throw new StaleDomainObjectException();
    }
  }

  /**
   * If not the correct version is provided, then the data that is being tried to be converted is
   * outdated. Lock the row and check its version with {@link #requireVersion} first.
   */
  public void increaseVersion(int currentVersion) {
    /*
     * If id is null, then currentVersion must be 0. This to indicate that the incoming entity is new.
     * If not, then something is trying to save an entity that has been deleted.
     */
    if (this.getId() == null && currentVersion != 0) {
      throw new IllegalEntityStateException();
    }
    // Version has to match the current version.
    else if (this.version != currentVersion) {
      throw new StaleDomainObjectException();
    }

    // Checks passed, updating the version.
    this.version++;
    this.updatedAt = Instant.now();
  }

  public int getVersion() {
    return this.version;
  }

  public static class IllegalEntityStateException extends RuntimeException {}
}

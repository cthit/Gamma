package it.chalmers.gamma.platform.db;

/**
 * Locks for rules that concern more than one row.
 *
 * <p>A transaction that needs several takes them in this order, and takes {@link #ADMINS} before
 * any row of a user. Otherwise two requests can wait for each other. Scripts in {@code operations}
 * use the same numbers.
 */
public enum Lock {
  /** Someone must always be able to sign in as an administrator. */
  ADMINS(7102463),
  /** The list of people trained in GDPR is changed as a whole. */
  GDPR_TRAINED(7102464),
  /** Super groups and their links from an alumni group to a current one. */
  SUPER_GROUPS(7102466),
  /** The order of the posts has no gaps. */
  POSTS(7102468);

  private final long number;

  Lock(long number) {
    this.number = number;
  }

  long number() {
    return this.number;
  }
}

package it.chalmers.gamma.platform.db;

public enum Lock {
  ADMINS(7102463),
  GDPR_TRAINED(7102464),
  SUPER_GROUPS(7102466),
  POSTS(7102468),
  MAIL(7102467);

  private final int number;

  Lock(int number) {
    this.number = number;
  }

  int number() {
    return this.number;
  }
}

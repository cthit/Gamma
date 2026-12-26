package it.chalmers.gamma.accounts;

import it.chalmers.gamma.testing.Browser;

final class Passwords {

  private Passwords() {}

  /** Whether the sign-in page accepts the password. Most accounts must then also show a code. */
  static boolean accepted(Browser browser, String cidOrEmail, String password) {
    String next = browser.post("/login", "username", cidOrEmail, "password", password).location();
    return switch (next) {
      case "/" -> true;
      case "/login?error" -> false;
      default -> throw new AssertionError("Neither accepted nor wrong: " + next);
    };
  }
}

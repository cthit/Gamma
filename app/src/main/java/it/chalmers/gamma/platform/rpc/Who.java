package it.chalmers.gamma.platform.rpc;

/** Who may call a method. A caller who only lacks a step of signing in is sent there first. */
public enum Who {
  ANYONE,

  /** Not signed in, for example to register or to reset a forgotten password. */
  SIGNED_OUT,

  /** Has given the right password or passkey, whether or not another step is left. */
  SIGNING_IN,

  /** Has given the right password and must now enter the code from an email. */
  SIGNING_IN_WITH_EMAIL,

  /** Is choosing how to sign in, as a new member or after losing the old way. */
  SETTING_UP_SIGN_IN,

  MEMBER,

  /** A member who has just shown that it is them. For changes to how they sign in. */
  RECENT_MEMBER,

  /** As {@link #RECENT_MEMBER} without a password. With one, the form asks for it instead. */
  RECENT_MEMBER_IF_PASSWORDLESS,

  ADMIN,

  /** An administrator who has just shown that it is them. */
  RECENT_ADMIN
}

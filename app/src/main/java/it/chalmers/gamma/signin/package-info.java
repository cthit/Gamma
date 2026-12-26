/**
 * Showing who you are, and everything that lets someone in to their account.
 *
 * <p>Someone signs in with a passkey, or with a password and a code. {@link SignInMethods} has the
 * rules for that. What they have shown, and when, is kept in the session as a list of {@link
 * Factor}s, and {@link SignInAccess} decides whether it is enough for what they ask for.
 *
 * <ul>
 *   <li>The steps of signing in: {@link SignInPages}, {@link SignInStepRpc}, {@link
 *       EmailSignInCodes}, {@link TrustedBrowsers} and {@link SignInLimits}
 *   <li>What an account has: {@link Credentials}, {@link Passkeys}, {@link AuthenticatorApps} and
 *       {@link RecoveryKeys}
 *   <li>Getting back in: {@link RecoveryKeySignIn}, {@link PasswordResets}, {@link SignInReset} and
 *       then {@link SignInSetup}
 *   <li>The session: {@link SignInSessions}, {@link SessionGeneration}, {@link CallerFilter} and
 *       {@link SessionStorageConfig}
 *   <li>Adding a passkey: {@link PasskeyRegistration}, which the classes named {@code Passkey...}
 *       connect to Spring Security
 * </ul>
 *
 * <p>{@link SignInSecurity} puts it all into Spring Security.
 */
package it.chalmers.gamma.signin;

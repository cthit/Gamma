/**
 * Signing in to other services with a Gamma account, with OAuth 2.0 and OpenID Connect. Spring
 * speaks the protocols, and {@link AuthorizationServer} tells it what is ours.
 *
 * <ol>
 *   <li>The service sends the browser to {@code /oauth2/authorize}. {@link RegisteredClients} finds
 *       the client.
 *   <li>The first time, {@link ConsentRpc} asks whether the service may know who the person is.
 *       {@link ConsentAnswers} takes the answer, and {@link Consents} saves it as an approval.
 *   <li>The service exchanges the code it got for tokens, and asks for {@link Claims}.
 * </ol>
 *
 * <p>{@link Grants} saves what the service has been given at each of these steps, and each time
 * {@link GrantPolicy} is asked whether it still may have it. People take their approval back in
 * {@link AcceptedClients}.
 */
package it.chalmers.gamma.oauth;

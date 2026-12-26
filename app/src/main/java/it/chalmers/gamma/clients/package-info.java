/**
 * The services that people sign in to with Gamma, and the keys that services call the public API
 * with. How the signing in works is in the package oauth.
 *
 * <ul>
 *   <li>{@link Clients} has the clients, and says who may change one
 *   <li>{@link Authorities}: who has which role in a client, which only the client knows the
 *       meaning of
 *   <li>{@link Approvals}: who has let a client know who they are
 *   <li>{@link ApiKeys}, and {@link ClientApiController} for what a client can ask with its key
 * </ul>
 */
package it.chalmers.gamma.clients;

/**
 * Calls from the web, in the Connect protocol.
 *
 * <p>{@code proto/} says which calls there are, and the build generates a Java interface for each
 * service. To answer the calls of a new service, implement its interface in a {@code @Component}
 * and say who may call it with {@link Allow}.
 */
package it.chalmers.gamma.platform.rpc;

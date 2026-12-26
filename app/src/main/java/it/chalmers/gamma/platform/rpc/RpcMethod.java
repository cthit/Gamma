package it.chalmers.gamma.platform.rpc;

import com.google.protobuf.Message;
import java.util.function.Function;

/**
 * One method of a service in {@code proto/}. One whose name begins with Get, List or Suggest is a
 * query, which the build knows. All others are commands.
 */
public record RpcMethod<Q extends Message, R extends Message>(
    String name, Q requestPrototype, Function<Q, R> implementation, boolean isQuery) {

  public static <Q extends Message, R extends Message> RpcMethod<Q, R> query(
      String name, Q requestPrototype, Function<Q, R> implementation) {
    return new RpcMethod<>(name, requestPrototype, implementation, true);
  }

  public static <Q extends Message, R extends Message> RpcMethod<Q, R> command(
      String name, Q requestPrototype, Function<Q, R> implementation) {
    return new RpcMethod<>(name, requestPrototype, implementation, false);
  }

  @SuppressWarnings("unchecked")
  Message invoke(Message request) {
    return this.implementation.apply((Q) request);
  }
}

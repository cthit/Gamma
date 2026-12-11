package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.Message;
import java.util.function.Function;

/** A unary method of a service: how to read its request, and the implementation. */
public record RpcMethod<Q extends Message, R extends Message>(
    String name, Q requestPrototype, Function<Q, R> implementation) {

  public static <Q extends Message, R extends Message> RpcMethod<Q, R> of(
      String name, Q requestPrototype, Function<Q, R> implementation) {
    return new RpcMethod<>(name, requestPrototype, implementation);
  }

  @SuppressWarnings("unchecked")
  Message invoke(Message request) {
    return this.implementation.apply((Q) request);
  }
}

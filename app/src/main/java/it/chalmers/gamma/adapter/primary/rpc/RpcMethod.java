package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.Message;
import java.util.function.Function;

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

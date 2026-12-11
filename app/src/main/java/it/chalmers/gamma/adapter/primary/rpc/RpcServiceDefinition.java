package it.chalmers.gamma.adapter.primary.rpc;

import java.util.List;

/** The methods of a service, by their protobuf names. Created by the generated interfaces. */
public record RpcServiceDefinition(String name, List<RpcMethod<?, ?>> methods) {

  public RpcServiceDefinition {
    methods = List.copyOf(methods);
  }
}

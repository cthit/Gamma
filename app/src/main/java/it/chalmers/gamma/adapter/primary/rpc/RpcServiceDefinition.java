package it.chalmers.gamma.adapter.primary.rpc;

import java.util.List;

public record RpcServiceDefinition(String name, List<RpcMethod<?, ?>> methods) {

  public RpcServiceDefinition {
    methods = List.copyOf(methods);
  }
}

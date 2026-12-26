package it.chalmers.gamma.platform.rpc;

import java.util.List;

/** What the generated interface of a service says about it. */
public record RpcServiceDefinition(String name, List<RpcMethod<?, ?>> methods) {

  public RpcServiceDefinition {
    methods = List.copyOf(methods);
  }
}

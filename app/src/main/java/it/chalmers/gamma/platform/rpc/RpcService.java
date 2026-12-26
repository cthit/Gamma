package it.chalmers.gamma.platform.rpc;

/**
 * Implements a service in {@code proto/}. The build generates one interface for each, such as
 * {@code GroupsServiceRpc}, and a {@code @Component} that implements it is found by {@link
 * RpcMethods}.
 */
public interface RpcService {

  RpcServiceDefinition rpcDefinition();
}

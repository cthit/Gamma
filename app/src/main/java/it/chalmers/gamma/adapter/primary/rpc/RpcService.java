package it.chalmers.gamma.adapter.primary.rpc;

/**
 * A protobuf service of the web interface. Each service in {@code /proto} gets a generated {@code
 * <Service>Rpc} interface that extends this one, and a Spring bean that implements that interface
 * is served by {@link RpcDispatcher}.
 */
public interface RpcService {

  RpcServiceDefinition rpcDefinition();
}

package it.chalmers.gamma.app.user;

@FunctionalInterface
public interface LinkDeliveryLimit {
  boolean reserve();
}

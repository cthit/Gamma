package it.chalmers.gamma.mail;

@FunctionalInterface
public interface LinkDeliveryLimit {
  boolean reserve();
}

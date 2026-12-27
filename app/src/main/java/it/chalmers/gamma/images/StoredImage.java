package it.chalmers.gamma.images;

public record StoredImage(byte[] bytes, String extension, String version) {}

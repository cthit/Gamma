package it.chalmers.gamma.images;

/**
 * An image as it is served.
 *
 * @param extension of its file, such as png
 * @param version changes when the image is replaced, so that browsers can keep each version
 */
public record StoredImage(byte[] bytes, String extension, String version) {}

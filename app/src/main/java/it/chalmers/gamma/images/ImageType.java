package it.chalmers.gamma.images;

import java.util.Arrays;
import java.util.Optional;

/** The kinds of images people can upload, told apart by how their files start. */
public enum ImageType {
  JPEG("jpg", 0xFF, 0xD8, 0xFF),
  PNG("png", 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A),
  GIF("gif", 'G', 'I', 'F', '8');

  private final String extension;
  private final byte[] start;

  ImageType(String extension, int... start) {
    this.extension = extension;
    this.start = new byte[start.length];
    for (int i = 0; i < start.length; i++) this.start[i] = (byte) start[i];
  }

  String extension() {
    return this.extension;
  }

  /** Empty if the file is something else. */
  public static Optional<ImageType> of(byte[] file) {
    return Arrays.stream(values()).filter(type -> type.starts(file)).findFirst();
  }

  private boolean starts(byte[] file) {
    return file.length >= this.start.length
        && Arrays.equals(file, 0, this.start.length, this.start, 0, this.start.length);
  }
}

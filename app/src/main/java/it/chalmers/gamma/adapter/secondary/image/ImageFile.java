package it.chalmers.gamma.adapter.secondary.image;

import it.chalmers.gamma.app.image.domain.Image;
import java.util.Objects;
import java.util.Optional;

public record ImageFile(byte[] bytes) implements Image {

  public enum Type {
    JPEG("jpg"),
    PNG("png"),
    GIF("gif");

    private final String extension;

    Type(String extension) {
      this.extension = extension;
    }

    public String extension() {
      return this.extension;
    }
  }

  public ImageFile {
    Objects.requireNonNull(bytes);
  }

  public Optional<Type> type() {
    if (startsWith(0xFF, 0xD8, 0xFF)) {
      return Optional.of(Type.JPEG);
    }
    if (startsWith(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
      return Optional.of(Type.PNG);
    }
    if (startsWith('G', 'I', 'F', '8')) {
      return Optional.of(Type.GIF);
    }
    return Optional.empty();
  }

  private boolean startsWith(int... prefix) {
    if (this.bytes.length < prefix.length) {
      return false;
    }
    for (int i = 0; i < prefix.length; i++) {
      if ((this.bytes[i] & 0xFF) != prefix[i]) {
        return false;
      }
    }
    return true;
  }
}

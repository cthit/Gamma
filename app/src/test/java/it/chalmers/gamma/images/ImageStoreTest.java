package it.chalmers.gamma.images;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

class ImageStoreTest {

  private static final byte[] JPEG = jpeg();

  @TempDir Path temp;

  @Test
  void anUploadIsServedUntilItIsRemoved() throws Exception {
    Path directory = this.temp.resolve("uploads");
    var images = store(directory + "/");

    var uri = images.save(JPEG);

    assertThat(directory.resolve(uri.value())).hasBinaryContent(JPEG).hasFileName("file.jpg");
    assertThat(images.read(uri).bytes()).isEqualTo(JPEG);
    assertThat(images.read(uri).extension()).isEqualTo("jpg");

    images.remove(uri);
    images.remove(uri);

    assertThat(directory).isEmptyDirectory();
  }

  @Test
  void defaultImagesAreAddedOnceSoThatAnInstallationCanReplaceThem() throws Exception {
    var images = store(this.temp + "/");
    var defaults = new DefaultImages(images);

    defaults.addMissing();
    assertThat(images.read(ImageUri.DEFAULT_USER_AVATAR).bytes()).isEqualTo(JPEG);

    Path banner = this.temp.resolve(ImageUri.DEFAULT_GROUP_BANNER.value());
    Files.writeString(banner, "custom");
    defaults.addMissing();
    assertThat(banner).hasContent("custom");
  }

  @Test
  void aPathWithoutASlashAtItsEndKeepsImagesBesideTheDirectoryAndCleanupLeavesThem()
      throws Exception {
    Path directory = this.temp.resolve("uploads");
    var images = store(directory.toString());
    var uri = new ImageUri(UUID.randomUUID() + "/avatar.jpeg");
    Path beside = Path.of(directory.toString() + uri.value());
    Files.createDirectories(beside.getParent());
    Files.write(beside, new byte[] {1, 2, 3});

    assertThat(images.read(uri).bytes()).containsExactly(1, 2, 3);
    assertThat(images.read(uri).extension()).isEqualTo("jpeg");
    images.remove(uri);
    assertThat(beside).exists();

    var upload = images.save(JPEG);
    assertThat(Path.of(directory.toString() + upload.value())).exists();
  }

  @Test
  void cleanupOnlyFindsOldFilesInTheDirectoriesOfUploads() throws Exception {
    Path upload = Files.createDirectory(this.temp.resolve(UUID.randomUUID().toString()));
    Path old = Files.createFile(upload.resolve("file.png"));
    Path unrelated =
        Files.createFile(Files.createDirectory(this.temp.resolve("other")).resolve("image.jpg"));
    Files.createFile(upload.resolve("fresh.jpg"));
    Files.setLastModifiedTime(old, FileTime.from(Instant.EPOCH));
    Files.setLastModifiedTime(unrelated, FileTime.from(Instant.EPOCH));

    try (var found = store(this.temp.toString()).uploadsBefore(Instant.EPOCH.plusSeconds(1))) {
      assertThat(found).containsExactly(this.temp.relativize(old).toString());
    }
  }

  @Test
  void nothingOutsideTheDirectoryIsAnImage() throws Exception {
    var images = store(this.temp.resolve("uploads").toString());
    Path outside = Files.createFile(this.temp.resolve("outside.jpg"));
    var uri = new ImageUri("../outside.jpg");

    assertThatThrownBy(() -> images.read(uri)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> images.remove(uri)).isInstanceOf(IOException.class);
    assertThat(outside).exists();
  }

  private static ImageStore store(String path) {
    return new ImageStore(path, DataSize.ofMegabytes(5));
  }

  private static byte[] jpeg() {
    try {
      return new ClassPathResource("image/default_user_avatar.jpg").getContentAsByteArray();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}

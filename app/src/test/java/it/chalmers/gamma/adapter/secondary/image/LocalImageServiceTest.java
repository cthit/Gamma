package it.chalmers.gamma.adapter.secondary.image;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.image.domain.ImageService.ImageCouldNotBeRemovedException;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.bootstrap.MiscBootstrap;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

class LocalImageServiceTest {
  @TempDir Path temp;

  @Test
  void defaultsUploadsAndCleanupShareOneDirectory() throws Exception {
    Path directory = this.temp.resolve("uploads");
    var paths = new ImagePaths(directory + "/");
    var images = new LocalImageService(paths, DataSize.ofMegabytes(5));
    var avatar = new ClassPathResource("image/default_user_avatar.jpg");
    var bootstrap =
        new MiscBootstrap(
            paths,
            avatar,
            new ClassPathResource("image/default_group_avatar.jpg"),
            new ClassPathResource("image/default_group_banner.jpg"));
    bootstrap.runImageBootstrap();
    byte[] bytes = avatar.getContentAsByteArray();
    assertArrayEquals(bytes, images.getImage(ImageUri.defaultUserAvatar()).data());
    Files.writeString(directory.resolve(ImageUri.defaultGroupBanner().value()), "custom");
    bootstrap.runImageBootstrap();
    assertEquals(
        "custom", Files.readString(directory.resolve(ImageUri.defaultGroupBanner().value())));

    ImageUri uri = images.saveImage(new ImageFile(bytes));
    Path file = directory.resolve(uri.value());
    assertEquals("file.jpg", file.getFileName().toString());
    assertArrayEquals(bytes, Files.readAllBytes(file));
    assertArrayEquals(bytes, images.getImage(uri).data());
    assertEquals("jpg", images.getImage(uri).type());

    images.removeImage(uri);
    images.removeImage(uri);
    assertFalse(Files.exists(file.getParent()));
    assertTrue(Files.isDirectory(directory));
  }

  @Test
  void existingUploadPrefixesRemainReadableButCleanupNeverDeletesSiblings() throws Exception {
    Path directory = this.temp.resolve("uploads");
    var images =
        new LocalImageService(new ImagePaths(directory.toString()), DataSize.ofMegabytes(5));
    var uri = new ImageUri(UUID.randomUUID() + "/avatar.jpeg");
    Path legacy = Path.of(directory.toString() + uri.value());
    Files.createDirectories(legacy.getParent());
    byte[] bytes = {1, 2, 3};
    Files.write(legacy, bytes);

    assertArrayEquals(bytes, images.getImage(uri).data());
    assertEquals("jpeg", images.getImage(uri).type());
    assertTrue(Files.exists(legacy));
    assertFalse(Files.exists(directory));
    images.removeImage(uri);
    assertTrue(Files.exists(legacy));
    var avatar = new ClassPathResource("image/default_user_avatar.jpg");
    var upload = images.saveImage(new ImageFile(avatar.getContentAsByteArray()));
    assertTrue(Files.exists(Path.of(directory.toString() + upload.value())));
  }

  @Test
  void cleanupOnlyDiscoversOldFilesInsideUploadDirectories() throws Exception {
    var paths = new ImagePaths(this.temp.toString());
    Path folder = Files.createDirectory(this.temp.resolve(UUID.randomUUID().toString()));
    Path old = Files.createFile(folder.resolve("file.png"));
    Path unrelated = Files.createDirectory(this.temp.resolve("other")).resolve("image.jpg");
    Files.createFile(folder.resolve("fresh.jpg"));
    Files.setLastModifiedTime(Files.createFile(unrelated), FileTime.from(Instant.EPOCH));
    Files.setLastModifiedTime(old, FileTime.from(Instant.EPOCH));
    try (var uploads = paths.uploadsBefore(Instant.EPOCH.plusSeconds(1))) {
      assertEquals(List.of(this.temp.relativize(old).toString()), uploads.toList());
    }
  }

  @Test
  void pathsOutsideTheUploadDirectoryAreNotImages() throws Exception {
    var paths = new ImagePaths(this.temp.resolve("uploads").toString());
    var images = new LocalImageService(paths, DataSize.ofMegabytes(5));
    Path outside = Files.createFile(this.temp.resolve("outside.jpg"));
    var uri = new ImageUri("../outside.jpg");
    assertNull(images.getImage(uri));
    assertThrows(ImageCouldNotBeRemovedException.class, () -> images.removeImage(uri));
    assertTrue(Files.exists(outside));
  }
}

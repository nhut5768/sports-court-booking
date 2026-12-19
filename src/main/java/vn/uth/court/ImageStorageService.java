package vn.uth.court;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ImageStorageService {

  private static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

  /** Video ngắn trong bài cộng đồng: khoảng 30 giây quay bằng điện thoại. */
  public static final long MAX_VIDEO_BYTES = 20L * 1024 * 1024;

  private static final Set<String> NAMES =
      Set.of(".jpg", ".jpeg", ".png", ".webp");

  private final Path root;
  private final boolean database;
  private final StoredUploadRepository uploads;

  public ImageStorageService(
      @Value("${app.upload-dir}") String dir,
      @Value("${app.storage.mode:filesystem}") String mode,
      StoredUploadRepository uploads) throws IOException {
    if (!Set.of("filesystem", "database").contains(mode)) throw new IllegalArgumentException("Invalid storage mode");
    this.database = "database".equals(mode);
    this.uploads = uploads;

    this.root = Path.of(dir).toAbsolutePath().normalize();
    Files.createDirectories(root);
  }

  public StoredImage save(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new IllegalArgumentException("Chưa chọn tệp ảnh.");
    }

    if (file.getSize() > MAX_IMAGE_BYTES) {
      throw new IllegalArgumentException("Ảnh vượt quá 10 MB.");
    }

    Detected type = detect(file);
    String storedName = UUID.randomUUID() + "." + type.ext();

    return new StoredImage(storedName, type.mediaType());
  }

  public void write(
      Long courtId,
      String storedName,
      MultipartFile file) {
    write(courtDir(courtId), storedName, file);
  }

  public void writePaymentQr(Long ownerId, String storedName, MultipartFile file) {
    write(paymentQrDir(ownerId), storedName, file);
  }

  public Path resolvePaymentQr(Long ownerId, String storedName) {
    return resolveIn(paymentQrDir(ownerId), storedName);
  }

  public void deletePaymentQr(Long ownerId, String storedName) {
    deleteIn(paymentQrDir(ownerId), storedName);
  }

  private void write(Path dir, String storedName, MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new IllegalArgumentException("Chưa chọn tệp ảnh.");
    }

    if (file.getSize() > MAX_IMAGE_BYTES) {
      throw new IllegalArgumentException("Ảnh vượt quá 10 MB.");
    }

    validateStoredName(dir, storedName);
    if (database) detect(file);
    persist(dir, storedName, file);
  }

  private void persist(Path dir, String storedName, MultipartFile file) {
    validateStoredName(dir, storedName);
    if (database) {
      try {
        uploads.save(new StoredUpload(objectKey(dir, storedName), file.getBytes()));
        return;
      } catch (IOException e) { throw new IllegalStateException("Không lưu được ảnh.", e); }
    }

    try {
      Files.createDirectories(dir);

      Path destination = dir.resolve(storedName).normalize();

      if (!destination.startsWith(dir)) {
        throw new IllegalArgumentException("Tên tệp không hợp lệ.");
      }

      try (InputStream input = file.getInputStream()) {
        Files.copy(input, destination);
      }
    } catch (IOException exception) {
      throw new IllegalStateException(
          "Không lưu được ảnh. Vui lòng thử lại.",
          exception);
    }
  }

  public Path resolve(Long courtId, String storedName) {
    return resolveIn(courtDir(courtId), storedName);
  }

  private Path resolveIn(Path dir, String storedName) {
    validateStoredName(dir, storedName);

    Path destination = dir.resolve(storedName).normalize();

    if (database && !Files.isRegularFile(destination)) {
      var original = uploads.findById(objectKey(dir, storedName))
          .orElseThrow(() -> new NotFoundException("Không tìm thấy ảnh."));
      try {
        Files.createDirectories(dir);
        Path temporary = Files.createTempFile(dir, "restore-", ".tmp");
        try {
          Files.write(temporary, original.getContent());
          Files.move(temporary, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
      } catch (IOException e) { throw new IllegalStateException("Không đọc được ảnh.", e); }
    }
    if (!destination.startsWith(dir)
        || !Files.isRegularFile(destination)) {
      throw new NotFoundException("Không tìm thấy ảnh.");
    }

    return destination;
  }

  public void delete(Long courtId, String storedName) {
    deleteIn(courtDir(courtId), storedName);
  }

  /** Enumerate private cached originals only; static/shared directories are excluded. */
  public Set<String> privateKeys(Long accountId, java.util.List<Long> courtIds) {
    var keys=new java.util.HashSet<String>();
    var directories=new java.util.ArrayList<Path>();
    directories.add(paymentQrDir(accountId));
    for(Long id:courtIds)directories.add(courtDir(id));
    for(Path dir:directories){
      if(!Files.isDirectory(dir,java.nio.file.LinkOption.NOFOLLOW_LINKS))continue;
      try(var entries=Files.list(dir)){
        entries.filter(p->Files.isRegularFile(p,java.nio.file.LinkOption.NOFOLLOW_LINKS)).forEach(p->{
          String name=p.getFileName().toString();
          try{validateStoredName(dir,name);keys.add(objectKey(dir,name));}catch(NotFoundException ignored){}
        });
      }catch(IOException ex){throw new IllegalStateException("Không đọc được danh sách ảnh riêng để xóa.",ex);}
    }
    return keys;
  }

  private String objectKey(Path dir, String storedName) {
    return root.relativize(dir.resolve(storedName)).toString().replace('\\', '/');
  }

  private void deleteIn(Path dir, String storedName) {
    validateStoredName(dir, storedName);
    if (database) uploads.deleteById(objectKey(dir, storedName));

    try {
      Path destination = dir.resolve(storedName).normalize();

      if (!destination.startsWith(dir)) {
        throw new IllegalArgumentException("Tên tệp không hợp lệ.");
      }

      Files.deleteIfExists(destination);
    } catch (IOException exception) {
      throw new IllegalStateException(
          "Không xóa được ảnh.",
          exception);
    }
  }

  private Path courtDir(Long courtId) {
    if (courtId == null || courtId <= 0) {
      throw new IllegalArgumentException("Mã sân không hợp lệ.");
    }

    return root.resolve("courts")
        .resolve(String.valueOf(courtId))
        .normalize();
  }

  private Path paymentQrDir(Long ownerId) {
    if (ownerId == null || ownerId <= 0) {
      throw new IllegalArgumentException("Mã tài khoản không hợp lệ.");
    }

    return root.resolve("payment-qr")
        .resolve(String.valueOf(ownerId))
        .normalize();
  }

  private void validateStoredName(Path dir, String storedName) {
    // Video chỉ được phép trong thư mục bài cộng đồng; ảnh sân và QR vẫn chỉ nhận ảnh.
    String types = dir.startsWith(root.resolve("posts")) ? "jpg|png|webp|mp4|mov|webm" : "jpg|png|webp";
    if (storedName == null
        || !storedName.matches(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-"
                + "[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
                + "[0-9a-fA-F]{12}\\.(" + types + ")")) {
      throw new NotFoundException("Không tìm thấy ảnh.");
    }
  }

  /**
   * Kiểm tra một tệp của bài cộng đồng theo chữ ký đầu tệp: ảnh JPEG/PNG/WEBP tối đa 10 MB,
   * hoặc video MP4/MOV/WEBM tối đa 20 MB. Trả về tên lưu ngẫu nhiên và kiểu nội dung.
   */
  public PostMedia preparePostMedia(MultipartFile file) {
    if (file == null || file.isEmpty()) throw new IllegalArgumentException("Tệp ảnh hoặc video đang trống.");
    byte[] header;
    try (InputStream input = file.getInputStream()) {
      header = input.readNBytes(12);
    } catch (IOException exception) {
      throw new IllegalArgumentException("Không đọc được tệp.", exception);
    }
    Detected video = detectVideo(header);
    if (video != null) {
      if (file.getSize() > MAX_VIDEO_BYTES) throw new IllegalArgumentException("Video vượt quá 20 MB.");
      return new PostMedia(UUID.randomUUID() + "." + video.ext(), video.mediaType(), true);
    }
    if (file.getSize() > MAX_IMAGE_BYTES) throw new IllegalArgumentException("Ảnh vượt quá 10 MB.");
    Detected image;
    try {
      image = detect(file);
    } catch (IllegalArgumentException exception) {
      throw new IllegalArgumentException("Chỉ nhận ảnh JPEG, PNG, WEBP hoặc video MP4, MOV, WEBM.", exception);
    }
    return new PostMedia(UUID.randomUUID() + "." + image.ext(), image.mediaType(), false);
  }

  private static Detected detectVideo(byte[] h) {
    // MP4 và MOV: hộp "ftyp" ở byte 4; nhãn "qt  " là video QuickTime của iPhone.
    if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
      boolean quickTime = h[8] == 'q' && h[9] == 't';
      return quickTime ? new Detected("mov", "video/quicktime") : new Detected("mp4", "video/mp4");
    }
    // WEBM (Matroska/EBML)
    if (h.length >= 4 && h[0] == 0x1A && h[1] == 0x45 && h[2] == (byte) 0xDF && h[3] == (byte) 0xA3) {
      return new Detected("webm", "video/webm");
    }
    return null;
  }

  public void writePostMedia(Long postId, String storedName, MultipartFile file) {
    persist(postDir(postId), storedName, file);
  }

  public Path resolvePostMedia(Long postId, String storedName) {
    return resolveIn(postDir(postId), storedName);
  }

  public void deletePostMedia(Long postId, String storedName) {
    deleteIn(postDir(postId), storedName);
  }

  private Path postDir(Long postId) {
    if (postId == null || postId <= 0) throw new IllegalArgumentException("Mã bài viết không hợp lệ.");
    return root.resolve("posts").resolve(String.valueOf(postId)).normalize();
  }

  public record PostMedia(String storedName, String contentType, boolean video) {}

  private Detected detect(MultipartFile file) {
    byte[] header;

    try (InputStream input = file.getInputStream()) {
      header = input.readNBytes(12);
    } catch (IOException exception) {
      throw new IllegalArgumentException(
          "Không đọc được tệp ảnh.",
          exception);
    }

    // JPEG
    if (header.length >= 3
        && header[0] == (byte) 0xFF
        && header[1] == (byte) 0xD8
        && header[2] == (byte) 0xFF) {
      return new Detected("jpg", MediaType.IMAGE_JPEG_VALUE);
    }

    // PNG: kiểm tra đủ 8 byte chữ ký.
    if (header.length >= 8
        && header[0] == (byte) 0x89
        && header[1] == 0x50
        && header[2] == 0x4E
        && header[3] == 0x47
        && header[4] == 0x0D
        && header[5] == 0x0A
        && header[6] == 0x1A
        && header[7] == 0x0A) {
      return new Detected("png", MediaType.IMAGE_PNG_VALUE);
    }

    // WEBP
    if (header.length >= 12
        && header[0] == 'R'
        && header[1] == 'I'
        && header[2] == 'F'
        && header[3] == 'F'
        && header[8] == 'W'
        && header[9] == 'E'
        && header[10] == 'B'
        && header[11] == 'P') {
      return new Detected("webp", "image/webp");
    }

    String originalName = file.getOriginalFilename();

    String name =
        originalName == null
            ? ""
            : originalName.toLowerCase(Locale.ROOT);

    if (NAMES.stream().anyMatch(name::endsWith)) {
      throw new IllegalArgumentException(
          "Chữ ký tệp không khớp định dạng JPEG, PNG hoặc WEBP.");
    }

    throw new IllegalArgumentException(
        "Chỉ chấp nhận ảnh JPEG, PNG hoặc WEBP.");
  }

  public record StoredImage(
      String storedName,
      String contentType) {}

  private record Detected(
      String ext,
      String mediaType) {}
}

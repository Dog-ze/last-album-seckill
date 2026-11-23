package com.album.last.album.service;

import com.album.last.album.vo.CoverUploadResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;

@Service
public class AlbumCoverStorageService {

    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024;
    private static final Map<String, String> CONTENT_TYPE_EXTENSIONS = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png"
    );

    private final Path coverDirectory;

    /**
     * 构造函数，初始化封面图片存储目录。
     * @param uploadRootDir
     */
    public AlbumCoverStorageService(@Value("${album.upload.root-dir}") String uploadRootDir) {
        this.coverDirectory = Path.of(uploadRootDir, "covers").toAbsolutePath().normalize();
    }

    /**
     * 存储封面图片。
     * @param file 封面图片文件
     * @return 封面图片的访问路径和存储文件名
     */
    public CoverUploadResponse store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择需要上传的封面图片");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "封面图片不能超过 5MB");
        }

        String extension = CONTENT_TYPE_EXTENSIONS.get(file.getContentType());
        if (extension == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持 JPG、PNG 格式的图片");
        }

        String storedFileName = UUID.randomUUID() + extension;
        Path targetFile = coverDirectory.resolve(storedFileName);
        try (var input = file.getInputStream()) {
            byte[] bytes = input.readNBytes((int) MAX_FILE_SIZE + 1);
            if (bytes.length > MAX_FILE_SIZE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "封面图片不能超过5MB");
            if (!matchesImage(bytes, extension)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片内容与声明格式不符或图片已损坏");
            Files.createDirectories(coverDirectory);
            Files.write(targetFile, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
            return new CoverUploadResponse("/uploads/covers/" + storedFileName, storedFileName);
        } catch (IOException exception) {
            try { Files.deleteIfExists(targetFile); } catch (IOException cleanup) { exception.addSuppressed(cleanup); }
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "封面图片保存失败");
        }
    }
    static boolean matchesImage(byte[] b, String extension) {
        if (!java.util.Set.of(".png", ".jpg").contains(extension)) return false;
        if (".png".equals(extension) && (b.length < 8 || !java.util.Arrays.equals(java.util.Arrays.copyOf(b, 8), new byte[]{(byte)137,80,78,71,13,10,26,10}))) return false;
        if (".jpg".equals(extension) && (b.length < 3 || b[0] != (byte)255 || b[1] != (byte)216 || b[2] != (byte)255)) return false;
        try (var stream = javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(b))) {
            var readers = javax.imageio.ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                reader.setInput(stream);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                return width > 0 && height > 0 && (long)width * height <= 25_000_000 && reader.read(0) != null;
            } finally { reader.dispose(); }
        } catch (IOException | RuntimeException invalid) { return false; }
    }
}

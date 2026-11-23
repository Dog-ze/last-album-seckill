package com.album.last.album;

import com.album.last.album.service.AlbumCoverStorageService;
import com.album.last.album.vo.CoverUploadResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AlbumCoverStorageServiceTest {
    @Test void webpWithoutDecoderSupportIsRejected() {
        var service=new AlbumCoverStorageService(temporaryDirectory.toString());
        var bytes=new byte[20];
        System.arraycopy("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,bytes,0,4);
        java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(4,12);
        System.arraycopy("WEBPVP8 ".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,bytes,8,8);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->service.store(new MockMultipartFile("file","broken.webp","image/webp",bytes)));
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(temporaryDirectory.resolve("covers")));
    }

    @TempDir
    Path temporaryDirectory;

    @Test
    void pngCoverIsStoredAndGetsPublicUrl() throws Exception {
        AlbumCoverStorageService storageService =
                new AlbumCoverStorageService(temporaryDirectory.toString());

        MockMultipartFile image = new MockMultipartFile(
                "file",
                "cover.png",
                "image/png",
                png()
        );

        CoverUploadResponse response = storageService.store(image);

        assertTrue(response.getUrl().startsWith("/uploads/covers/"));
        assertTrue(Files.exists(
                temporaryDirectory.resolve("covers").resolve(response.getFileName())
        ));
    }
    private byte[] png() throws Exception {
        var bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }
    @Test void spoofedContentTypeIsRejected() {
        var service = new AlbumCoverStorageService(temporaryDirectory.toString());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> service.store(new MockMultipartFile("file", "fake.png", "image/png", new byte[]{1,2,3})));
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(temporaryDirectory.resolve("covers")));
    }
}

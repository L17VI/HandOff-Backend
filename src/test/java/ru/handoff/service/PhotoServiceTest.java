package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import ru.handoff.config.PhotoStorageProperties;
import ru.handoff.dto.UploadedPhotoDto;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.PayloadTooLargeException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.storage.LocalFilePhotoStorage;
import ru.handoff.storage.PhotoFilenameValidator;
import ru.handoff.storage.StoredPhoto;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoServiceTest {

    static final byte[] JPEG_BYTES = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
    static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    };
    static final byte[] WEBP_BYTES = new byte[]{
            'R', 'I', 'F', 'F', 0x24, 0x00, 0x00, 0x00, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '
    };

    @TempDir
    Path tempDir;

    private PhotoStorageProperties properties;
    private PhotoService photoService;

    @BeforeEach
    void setUp() {
        properties = new PhotoStorageProperties();
        properties.setLocalDir(tempDir.toString());
        properties.setMaxFileSizeBytes(1024L);
        properties.validate();
        photoService = new PhotoService(new LocalFilePhotoStorage(properties), properties);
    }

    @Test
    void shouldUploadAndLoadValidJpegPngAndWebpIgnoringOriginalFilename() {
        UploadedPhotoDto jpeg = photoService.uploadPhoto(
                new MockMultipartFile("file", "../../evil.exe", "application/octet-stream", JPEG_BYTES), 10L);
        UploadedPhotoDto png = photoService.uploadPhoto(
                new MockMultipartFile("file", "photo.svg", "image/svg+xml", PNG_BYTES), 10L);
        UploadedPhotoDto webp = photoService.uploadPhoto(
                new MockMultipartFile("file", "script.html", "text/html", WEBP_BYTES), 10L);

        assertValidUpload(jpeg, "jpg", "image/jpeg", JPEG_BYTES);
        assertValidUpload(png, "png", "image/png", PNG_BYTES);
        assertValidUpload(webp, "webp", "image/webp", WEBP_BYTES);
    }

    private void assertValidUpload(UploadedPhotoDto dto, String expectedExt, String expectedType, byte[] expectedBytes) {
        assertThat(PhotoFilenameValidator.isValid(dto.filename())).isTrue();
        assertThat(dto.filename()).endsWith("." + expectedExt);
        assertThat(dto.url()).isEqualTo("/api/v1/files/photos/" + dto.filename());
        assertThat(dto.contentType()).isEqualTo(expectedType);
        assertThat(dto.sizeBytes()).isEqualTo(expectedBytes.length);

        assertThat(PhotoUrlValidator.normalizeAndValidate(dto.url())).isEqualTo(dto.url());

        StoredPhoto loaded = photoService.getPhoto(dto.filename());
        assertThat(loaded.content()).isEqualTo(expectedBytes);
        assertThat(loaded.contentType()).isEqualTo(expectedType);
        assertThat(loaded.sizeBytes()).isEqualTo(expectedBytes.length);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<svg onload=alert(1)></svg>",
            "<html><body>xss</body></html>",
            "plain text pretending to be jpeg",
            "%PDF-1.7 document",
            "PK\u0003\u0004zipcontent",
            "RIFF1234AVI "
    })
    void shouldRejectSpoofedNonImagePayloads(String payload) {
        MockMultipartFile spoofed = new MockMultipartFile(
                "file",
                "evil.jpg",
                "image/jpeg",
                payload.getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> photoService.uploadPhoto(spoofed, 1L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("JPEG, PNG, and WebP");
    }

    @Test
    void shouldRejectNullAndEmptyFiles() {
        assertThatThrownBy(() -> photoService.uploadPhoto(null, 1L))
                .isInstanceOf(BadRequestException.class);

        MockMultipartFile empty = new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0]);
        assertThatThrownBy(() -> photoService.uploadPhoto(empty, 1L))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldRejectFileExceedingMaxFileSizeByReportedSizeAndActualStreamLength() {
        byte[] oversized = new byte[1025];
        oversized[0] = (byte) 0xFF;
        oversized[1] = (byte) 0xD8;
        oversized[2] = (byte) 0xFF;

        MockMultipartFile normalOversized = new MockMultipartFile("file", "big.jpg", "image/jpeg", oversized);
        assertThatThrownBy(() -> photoService.uploadPhoto(normalOversized, 1L))
                .isInstanceOf(PayloadTooLargeException.class);

        MultipartFile lyingSizeFile = new MockMultipartFile("file", "lying.jpg", "image/jpeg", oversized) {
            @Override
            public long getSize() {
                return 10L;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(oversized);
            }
        };
        assertThatThrownBy(() -> photoService.uploadPhoto(lyingSizeFile, 1L))
                .isInstanceOf(PayloadTooLargeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "../secret.jpg",
            "..%2fsecret.jpg",
            "not-a-uuid.jpg",
            "550e8400-e29b-41d4-a716-446655440000.svg"
    })
    void shouldRejectInvalidFilenameOnGetPhoto(String filename) {
        assertThatThrownBy(() -> photoService.getPhoto(filename))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldThrowNotFoundForMissingValidUuidPhoto() {
        String missing = UUID.randomUUID() + ".jpg";
        assertThatThrownBy(() -> photoService.getPhoto(missing))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}

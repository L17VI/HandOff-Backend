package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.UploadedPhotoDto;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.PhotoService;
import ru.handoff.storage.StoredPhoto;

import java.time.Duration;

/**
 * Endpoints for uploading and serving validated photos.
 */
@RestController
@RequestMapping("/api/v1/files/photos")
@RequiredArgsConstructor
@Tag(name = "Files", description = "Загрузка и выдача фотографий")
public class PhotoController {

    private static final CacheControl PHOTO_CACHE_CONTROL =
            CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

    private final PhotoService photoService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Загрузить фотографию",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public UploadedPhotoDto uploadPhoto(
            @RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return photoService.uploadPhoto(file, principal.id());
    }

    @GetMapping("/{filename}")
    @SecurityRequirements
    @Operation(summary = "Получить фотографию по имени файла")
    public ResponseEntity<byte[]> getPhoto(@PathVariable String filename) {
        StoredPhoto photo = photoService.getPhoto(filename);
        String contentDisposition = ContentDisposition.inline()
                .filename(photo.filename())
                .build()
                .toString();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(photo.contentType()))
                .contentLength(photo.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                .cacheControl(PHOTO_CACHE_CONTROL)
                .body(photo.content());
    }
}

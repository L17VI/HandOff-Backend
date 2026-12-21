package ru.handoff.controller;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PhotoControllerIntegrationTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String UUID_IMAGE_REGEX =
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|webp)$";
    private static final String ISO_UTC_REGEX =
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z$";

    private static final byte[] JPEG_BYTES = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46
    };
    private static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    };
    private static final byte[] WEBP_BYTES = new byte[]{
            'R', 'I', 'F', 'F', 0x24, 0x00, 0x00, 0x00, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '
    };

    @TempDir
    static Path tempPhotosDir;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private EquipmentCategoryRepository categoryRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private EntityManager entityManager;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String ephemeralSecret = Base64.getEncoder().encodeToString(keyBytes);
        registry.add("app.jwt.secret", () -> ephemeralSecret);
        registry.add("app.storage.photos.local-dir", () -> tempPhotosDir.toAbsolutePath().toString());
    }

    @Test
    void uploadShouldRequireAuthentication() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", PNG_BYTES);

        mockMvc.perform(multipart("/api/v1/files/photos").file(file))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void studentAndAdminShouldUploadValidPhotosAndAnyoneCanFetchThem() throws Exception {
        UserEntity student = persistUserWithRole(RoleCode.STUDENT);
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN);
        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        assertUploadAndPublicGet(studentToken, "ignored.jpg", "image/png", PNG_BYTES, "png", "image/png");
        assertUploadAndPublicGet(studentToken, "evil.exe", "application/octet-stream", JPEG_BYTES, "jpg", "image/jpeg");
        assertUploadAndPublicGet(adminToken, "banner.webp", "text/plain", WEBP_BYTES, "webp", "image/webp");
    }

    private void assertUploadAndPublicGet(
            String token,
            String originalFilename,
            String clientContentType,
            byte[] bytes,
            String expectedExt,
            String expectedContentType
    ) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", originalFilename, clientContentType, bytes);

        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/files/photos")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filename").value(matchesPattern(UUID_IMAGE_REGEX)))
                .andExpect(jsonPath("$.contentType").value(expectedContentType))
                .andExpect(jsonPath("$.sizeBytes").value(bytes.length))
                .andReturn();

        JsonNode uploaded = objectMapper.readTree(uploadResult.getResponse().getContentAsString());
        String filename = uploaded.get("filename").asString();
        String url = uploaded.get("url").asString();

        assertThat(filename).endsWith("." + expectedExt);
        assertThat(url).isEqualTo("/api/v1/files/photos/" + filename);

        MvcResult getResult = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(expectedContentType))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, bytes.length))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("public")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("max-age=31536000")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")))
                .andReturn();

        assertThat(getResult.getResponse().getContentAsByteArray()).isEqualTo(bytes);
    }

    @Test
    void uploadShouldRejectSpoofedSvgAndTextPayloadsAndMissingFilePart() throws Exception {
        UserEntity student = persistUserWithRole(RoleCode.STUDENT);
        entityManager.flush();
        entityManager.clear();
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        MockMultipartFile spoofedSvg = new MockMultipartFile(
                "file",
                "innocent.jpg",
                "image/jpeg",
                "<svg onload=alert(1)></svg>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/files/photos")
                        .file(spoofedSvg)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("JPEG, PNG, and WebP")));

        MockMultipartFile spoofedText = new MockMultipartFile(
                "file",
                "innocent.png",
                "image/png",
                "not really an image".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/files/photos")
                        .file(spoofedText)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(multipart("/api/v1/files/photos")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("file")));
    }

    @Test
    void uploadShouldReturn413WhenFileExceedsMaxAllowedSize() throws Exception {
        UserEntity student = persistUserWithRole(RoleCode.STUDENT);
        entityManager.flush();
        entityManager.clear();
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        byte[] oversized = new byte[5_242_881];
        oversized[0] = (byte) 0xFF;
        oversized[1] = (byte) 0xD8;
        oversized[2] = (byte) 0xFF;

        MockMultipartFile file = new MockMultipartFile("file", "huge.jpg", "image/jpeg", oversized);

        mockMvc.perform(multipart("/api/v1/files/photos")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().is(413))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.timestamp").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.path").value("/api/v1/files/photos"));
    }

    @Test
    void getShouldRejectInvalidFilenamesWith400AndMissingUuidWith404() throws Exception {
        for (String badFilename : List.of(
                "bad.txt",
                "bad.svg",
                "not-a-uuid.jpg",
                "550E8400-E29B-41D4-A716-446655440000.jpg"
        )) {
            mockMvc.perform(get("/api/v1/files/photos/{filename}", badFilename))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }

        String missingUuid = UUID.randomUUID() + ".png";
        mockMvc.perform(get("/api/v1/files/photos/{filename}", missingUuid))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void uploadedPhotoUrlShouldBeAcceptedByCreateEquipmentModel() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN);
        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        MockMultipartFile file = new MockMultipartFile("file", "camera.png", "image/png", PNG_BYTES);
        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/files/photos")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();

        String photoUrl = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .get("url")
                .asString();

        String createModelJson = objectMapper.writeValueAsString(Map.of(
                "name", "Camera With Photo " + UUID.randomUUID(),
                "categoryId", category.getId(),
                "photoUrl", photoUrl
        ));

        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createModelJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.photoUrl").value(photoUrl));
    }

    private UserEntity persistUserWithRole(RoleCode roleCode) {
        UserEntity user = new UserEntity();
        user.setEmail(roleCode.name().toLowerCase() + "-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Test " + roleCode.name());
        user.setTrusted(false);
        user.setActive(true);
        UserEntity savedUser = userRepository.saveAndFlush(user);

        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(savedUser);
        grant.setRole(role);
        grant.setValidFrom(Instant.now().minus(1, ChronoUnit.HOURS));
        userRoleRepository.saveAndFlush(grant);

        return savedUser;
    }
}

package ru.handoff.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionOperations;
import ru.handoff.controller.RequestIntegrationTestSupport;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.PasswordResetTokenEntity;
import ru.handoff.entity.RefreshTokenEntity;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.NotificationRepository;
import ru.handoff.repository.PasswordResetTokenRepository;
import ru.handoff.repository.RefreshTokenRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
class RequestLifecycleMaintenanceIntegrationTest {

    @Autowired
    private RequestLifecycleMaintenanceService maintenanceService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private EventRepository eventRepository;
    @Autowired
    private EquipmentCategoryRepository categoryRepository;
    @Autowired
    private EquipmentModelRepository equipmentModelRepository;
    @Autowired
    private EquipmentUnitRepository equipmentUnitRepository;
    @Autowired
    private StorageLocationRepository storageLocationRepository;
    @Autowired
    private RequestRepository requestRepository;
    @Autowired
    private RequestItemRepository requestItemRepository;
    @Autowired
    private RequestItemUnitRepository requestItemUnitRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;
    @Autowired
    private TransactionOperations transactionOperations;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private final List<Long> createdRequestIds = new ArrayList<>();
    private final List<Long> createdUserRoleIds = new ArrayList<>();
    private final List<Long> createdEventIds = new ArrayList<>();
    private final List<Long> createdUnitIds = new ArrayList<>();
    private final List<Long> createdModelIds = new ArrayList<>();
    private final List<Long> createdCategoryIds = new ArrayList<>();
    private final List<Long> createdStorageIds = new ArrayList<>();
    private final List<Long> createdRefreshTokenIds = new ArrayList<>();
    private final List<Long> createdPasswordResetTokenIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
        registry.add("app.mail.enabled", () -> "true");
    }

    @AfterEach
    void cleanup() {
        reset(javaMailSender);
        transactionOperations.executeWithoutResult(status -> {
            for (Long requestId : createdRequestIds) {
                List<NotificationEntity> notifications = notificationRepository.findByRequestIdOrderByIdAsc(requestId);
                notificationRepository.deleteAll(notifications);
                requestItemUnitRepository.deleteByRequestId(requestId);
                List<RequestItemEntity> items = requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(requestId));
                requestItemRepository.deleteAll(items);
                requestRepository.deleteById(requestId);
            }
            createdRequestIds.clear();

            if (!createdUserRoleIds.isEmpty()) {
                userRoleRepository.deleteAllById(createdUserRoleIds);
                createdUserRoleIds.clear();
            }
            if (!createdEventIds.isEmpty()) {
                eventRepository.deleteAllById(createdEventIds);
                createdEventIds.clear();
            }
            if (!createdUnitIds.isEmpty()) {
                equipmentUnitRepository.deleteAllById(createdUnitIds);
                createdUnitIds.clear();
            }
            if (!createdModelIds.isEmpty()) {
                equipmentModelRepository.deleteAllById(createdModelIds);
                createdModelIds.clear();
            }
            if (!createdCategoryIds.isEmpty()) {
                categoryRepository.deleteAllById(createdCategoryIds);
                createdCategoryIds.clear();
            }
            if (!createdStorageIds.isEmpty()) {
                storageLocationRepository.deleteAllById(createdStorageIds);
                createdStorageIds.clear();
            }
            if (!createdRefreshTokenIds.isEmpty()) {
                refreshTokenRepository.deleteAllById(createdRefreshTokenIds);
                createdRefreshTokenIds.clear();
            }
            if (!createdPasswordResetTokenIds.isEmpty()) {
                passwordResetTokenRepository.deleteAllById(createdPasswordResetTokenIds);
                createdPasswordResetTokenIds.clear();
            }
            if (!createdUserIds.isEmpty()) {
                userRepository.deleteAllById(createdUserIds);
                createdUserIds.clear();
            }
        });
    }

    @Test
    void shouldCreateReturnReminderInPostgresAndDeduplicateRepeatRun() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity student = persistUser(true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(Duration.ofDays(1)), null);

        RequestEntity issued = persistRequest(
                student,
                null,
                RequestStatus.ISSUED,
                now.minus(Duration.ofHours(5)),
                now.plus(Duration.ofHours(10))
        );

        int firstRun = maintenanceService.processReturnReminders();
        assertThat(firstRun).isGreaterThanOrEqualTo(1);

        List<NotificationEntity> notifications = notificationRepository.findByRequestIdOrderByIdAsc(issued.getId());
        assertThat(notifications).hasSize(1);
        assertThat(notifications.get(0).getNotificationType()).isEqualTo(NotificationType.RETURN_REMINDER);
        assertThat(notifications.get(0).getUser().getId()).isEqualTo(student.getId());
        assertThat(notifications.get(0).getTitle()).contains("24 ч");
        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));

        int secondRun = maintenanceService.processReturnReminders();
        assertThat(secondRun).isZero();
        assertThat(notificationRepository.findByRequestIdOrderByIdAsc(issued.getId())).hasSize(1);
        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldTransitionOverdueEvenWhenSmtpFailsAndNotifyOnlyEligibleRecipients() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity student = persistUser(true);
        UserEntity admin = persistUser(true);
        UserEntity curator = persistUser(true);
        UserEntity matchingEventCurator = persistUser(true);
        UserEntity otherEventCurator = persistUser(true);
        UserEntity inactiveCurator = persistUser(false);

        assignRole(student, RoleCode.STUDENT, null, now.minus(Duration.ofDays(2)), null);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(Duration.ofDays(2)), null);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(Duration.ofDays(2)), null);
        assignRole(inactiveCurator, RoleCode.CURATOR, null, now.minus(Duration.ofDays(2)), null);

        EventEntity targetEvent = persistEvent(admin.getId(), now);
        EventEntity otherEvent = persistEvent(admin.getId(), now);
        assignRole(matchingEventCurator, RoleCode.EVENT_CURATOR, targetEvent.getId(),
                now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(5)));
        assignRole(otherEventCurator, RoleCode.EVENT_CURATOR, otherEvent.getId(),
                now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(5)));

        RequestEntity overdue = persistRequest(
                student,
                targetEvent,
                RequestStatus.ISSUED,
                now.minus(Duration.ofDays(2)),
                now.minus(Duration.ofMinutes(15))
        );

        doThrow(new MailSendException("SMTP server unavailable"))
                .when(javaMailSender).send(any(SimpleMailMessage.class));

        int transitioned = maintenanceService.processOverdueRequests();
        assertThat(transitioned).isGreaterThanOrEqualTo(1);

        RequestEntity reloaded = requestRepository.findById(overdue.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(RequestStatus.OVERDUE);

        List<NotificationEntity> alerts = notificationRepository.findByRequestIdOrderByIdAsc(overdue.getId());
        List<Long> recipientIds = alerts.stream().map(n -> n.getUser().getId()).toList();
        assertThat(alerts).allSatisfy(n -> assertThat(n.getNotificationType()).isEqualTo(NotificationType.OVERDUE_ALERT));
        assertThat(recipientIds)
                .contains(student.getId(), admin.getId(), curator.getId(), matchingEventCurator.getId())
                .doesNotContain(otherEventCurator.getId(), inactiveCurator.getId());
        assertThat(recipientIds).doesNotHaveDuplicates();
    }

    @Test
    void shouldExpirePendingAndEndedApprovedRequestsAndReleaseReservedUnits() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity student = persistUser(true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(Duration.ofDays(2)), null);

        EquipmentUnitEntity unit = persistEquipmentUnit();

        RequestEntity expiredPending = persistRequest(
                student,
                null,
                RequestStatus.PENDING,
                now.minus(Duration.ofMinutes(10)),
                now.plus(Duration.ofHours(4))
        );
        RequestEntity expiredApproved = persistRequest(
                student,
                null,
                RequestStatus.APPROVED,
                now.minus(Duration.ofDays(2)),
                now.minus(Duration.ofMinutes(5))
        );
        assignUnitToRequest(expiredApproved, unit);

        RequestEntity activeApproved = persistRequest(
                student,
                null,
                RequestStatus.APPROVED,
                now.minus(Duration.ofHours(1)),
                now.plus(Duration.ofHours(5))
        );

        int expiredCount = maintenanceService.processExpiredRequests();
        assertThat(expiredCount).isGreaterThanOrEqualTo(2);

        assertThat(requestRepository.findById(expiredPending.getId()).orElseThrow().getStatus())
                .isEqualTo(RequestStatus.EXPIRED);
        assertThat(requestRepository.findById(expiredApproved.getId()).orElseThrow().getStatus())
                .isEqualTo(RequestStatus.EXPIRED);
        assertThat(requestRepository.findById(activeApproved.getId()).orElseThrow().getStatus())
                .isEqualTo(RequestStatus.APPROVED);
        assertThat(requestItemUnitRepository.findAssignedUnitsByRequestId(expiredApproved.getId())).isEmpty();
        assertThat(notificationRepository.findByRequestIdOrderByIdAsc(expiredPending.getId())).isEmpty();
        assertThat(notificationRepository.findByRequestIdOrderByIdAsc(expiredApproved.getId())).isEmpty();
    }

    @Test
    void shouldPurgeOnlyAuthTokensExpiredMoreThanSevenDaysAgo() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity user = persistUser(true);

        RefreshTokenEntity oldRefresh = persistRefreshToken(user, now.minus(Duration.ofDays(8)));
        RefreshTokenEntity recentExpiredRefresh = persistRefreshToken(user, now.minus(Duration.ofDays(3)));
        RefreshTokenEntity activeRefresh = persistRefreshToken(user, now.plus(Duration.ofDays(2)));

        PasswordResetTokenEntity oldReset = persistPasswordResetToken(user, now.minus(Duration.ofDays(8)));
        PasswordResetTokenEntity recentExpiredReset = persistPasswordResetToken(user, now.minus(Duration.ofDays(3)));
        PasswordResetTokenEntity activeReset = persistPasswordResetToken(user, now.plus(Duration.ofHours(1)));

        int deleted = maintenanceService.purgeExpiredAuthTokens();
        assertThat(deleted).isGreaterThanOrEqualTo(2);

        assertThat(refreshTokenRepository.findById(oldRefresh.getId())).isEmpty();
        assertThat(refreshTokenRepository.findById(recentExpiredRefresh.getId())).isPresent();
        assertThat(refreshTokenRepository.findById(activeRefresh.getId())).isPresent();

        assertThat(passwordResetTokenRepository.findById(oldReset.getId())).isEmpty();
        assertThat(passwordResetTokenRepository.findById(recentExpiredReset.getId())).isPresent();
        assertThat(passwordResetTokenRepository.findById(activeReset.getId())).isPresent();
    }

    private RefreshTokenEntity persistRefreshToken(UserEntity user, Instant expiresAt) {
        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setUser(user);
        entity.setTokenJti("jti-" + UUID.randomUUID());
        entity.setTokenHash(sha256LikeHex());
        entity.setExpiresAt(expiresAt);
        entity.setCreatedAt(expiresAt.minus(Duration.ofDays(1)));
        RefreshTokenEntity saved = refreshTokenRepository.saveAndFlush(entity);
        createdRefreshTokenIds.add(saved.getId());
        return saved;
    }

    private PasswordResetTokenEntity persistPasswordResetToken(UserEntity user, Instant expiresAt) {
        PasswordResetTokenEntity entity = new PasswordResetTokenEntity();
        entity.setUser(user);
        entity.setTokenHash(sha256LikeHex());
        entity.setExpiresAt(expiresAt);
        entity.setCreatedAt(expiresAt.minus(Duration.ofMinutes(30)));
        PasswordResetTokenEntity saved = passwordResetTokenRepository.saveAndFlush(entity);
        createdPasswordResetTokenIds.add(saved.getId());
        return saved;
    }

    private static String sha256LikeHex() {
        return (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "");
    }

    private UserEntity persistUser(boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("sched-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Scheduler Test " + UUID.randomUUID().toString().substring(0, 6));
        user.setTrusted(false);
        user.setActive(active);
        UserEntity saved = userRepository.saveAndFlush(user);
        createdUserIds.add(saved.getId());
        return saved;
    }

    private void assignRole(UserEntity user, RoleCode roleCode, Long eventId, Instant validFrom, Instant validUntil) {
        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        grant.setValidUntil(validUntil);
        UserRoleEntity saved = userRoleRepository.saveAndFlush(grant);
        createdUserRoleIds.add(saved.getId());
    }

    private EventEntity persistEvent(Long createdByUserId, Instant now) {
        EventEntity event = new EventEntity();
        event.setTitle("Sched Event " + UUID.randomUUID());
        event.setEventType(EventType.INTERNAL);
        event.setVenue("Корпус D");
        event.setStartDate(now.minus(Duration.ofDays(1)));
        event.setEndDate(now.plus(Duration.ofDays(10)));
        event.setCreatedByUserId(createdByUserId);
        EventEntity saved = eventRepository.saveAndFlush(event);
        createdEventIds.add(saved.getId());
        return saved;
    }

    private EquipmentUnitEntity persistEquipmentUnit() {
        EquipmentCategoryEntity category = new EquipmentCategoryEntity();
        category.setCode("SCHED_CAT_" + UUID.randomUUID().toString().substring(0, 8));
        category.setName("Sched Category " + UUID.randomUUID().toString().substring(0, 8));
        category = categoryRepository.saveAndFlush(category);
        createdCategoryIds.add(category.getId());

        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName("Sched Model " + UUID.randomUUID().toString().substring(0, 8));
        model.setCategory(category);
        model = equipmentModelRepository.saveAndFlush(model);
        createdModelIds.add(model.getId());

        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(StorageLocationType.AUDITORIUM);
        location.setBuilding("Корпус D");
        location.setRoom("D401");
        location.setSector("A");
        location = storageLocationRepository.saveAndFlush(location);
        createdStorageIds.add(location.getId());

        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber("SCHED-INV-" + UUID.randomUUID().toString().substring(0, 8));
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setStorageLocation(location);
        unit = equipmentUnitRepository.saveAndFlush(unit);
        createdUnitIds.add(unit.getId());
        return unit;
    }

    private RequestEntity persistRequest(
            UserEntity user,
            EventEntity event,
            RequestStatus status,
            Instant startDate,
            Instant endDate
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setEvent(event);
        req.setPurpose("Тест планировщика " + UUID.randomUUID());
        req.setUsageLocation("Ауд. D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setStatus(status);
        RequestEntity saved = requestRepository.saveAndFlush(req);
        createdRequestIds.add(saved.getId());
        return saved;
    }

    private void assignUnitToRequest(RequestEntity request, EquipmentUnitEntity unit) {
        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(request);
        item.setModel(unit.getModel());
        item.setQuantity(1);
        item = requestItemRepository.saveAndFlush(item);

        RequestItemUnitEntity assignment = new RequestItemUnitEntity();
        assignment.setRequestItem(item);
        assignment.setUnit(unit);
        requestItemUnitRepository.saveAndFlush(assignment);
    }
}

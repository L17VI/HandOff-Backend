package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.CreateEquipmentModelRequest;
import ru.handoff.dto.EquipmentModelDto;
import ru.handoff.dto.UpdateEquipmentModelRequest;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.SettingValueType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.TaskTypeRepository;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EquipmentModelServiceTest {

    @Mock
    private EquipmentModelRepository equipmentModelRepository;

    @Mock
    private EquipmentCategoryRepository equipmentCategoryRepository;

    @Mock
    private TaskTypeRepository taskTypeRepository;

    @Mock
    private BookingSettingRepository bookingSettingRepository;

    @Mock
    private RequestItemRepository requestItemRepository;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private EquipmentModelService service;

    @BeforeEach
    void setUp() {
        service = new EquipmentModelService(
                equipmentModelRepository,
                equipmentCategoryRepository,
                taskTypeRepository,
                bookingSettingRepository,
                requestItemRepository,
                objectMapper
        );
    }

    @Test
    void createShouldNormalizeMinimalModelAndFallbackToDefaultsWhenSettingsMissing() {
        EquipmentCategoryEntity category = category(1L, "PROJECTOR", "Проекторы");
        when(equipmentCategoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(bookingSettingRepository.findAllById(anyIterable())).thenReturn(List.of());
        when(equipmentModelRepository.saveAndFlush(any(EquipmentModelEntity.class))).thenAnswer(inv -> {
            EquipmentModelEntity entity = inv.getArgument(0);
            entity.setId(100L);
            entity.setCreatedAt(Instant.parse("2026-12-12T10:00:00Z"));
            return entity;
        });

        EquipmentModelDto dto = service.createEquipmentModel(new CreateEquipmentModelRequest(
                "  Проектор Epson EB-X41  ",
                "   ",
                " ",
                1L,
                "   ",
                null,
                null,
                null,
                null
        ));

        assertThat(dto.id()).isEqualTo(100L);
        assertThat(dto.name()).isEqualTo("Проектор Epson EB-X41");
        assertThat(dto.brand()).isNull();
        assertThat(dto.model()).isNull();
        assertThat(dto.photoUrl()).isNull();
        assertThat(dto.specs()).isEmpty();
        assertThat(dto.isBookingBlocked()).isFalse();
        assertThat(dto.blockReason()).isNull();
        assertThat(dto.maxBookingDaysOverride()).isNull();
        assertThat(dto.minAdvanceHoursOverride()).isNull();
        assertThat(dto.effectiveMaxBookingDays()).isEqualTo(14);
        assertThat(dto.effectiveMinAdvanceHours()).isEqualTo(0);
        assertThat(dto.allowedTaskTypes()).isEmpty();
        assertThat(dto.category().code()).isEqualTo("PROJECTOR");
    }

    @Test
    void createShouldUseSettingsAndOverridesAndSortAllowedTaskTypesById() {
        EquipmentCategoryEntity category = category(1L, "PROJECTOR", "Проекторы");
        TaskTypeEntity tt2 = taskType(2L, "DEFENSE", "Защита");
        TaskTypeEntity tt1 = taskType(1L, "EXHIBITION", "Выставка");

        when(equipmentCategoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(taskTypeRepository.findAllById(anyIterable())).thenReturn(List.of(tt2, tt1));
        when(bookingSettingRepository.findAllById(anyIterable())).thenReturn(List.of(
                intSetting("default_max_booking_days", "21")
        ));
        when(equipmentModelRepository.saveAndFlush(any(EquipmentModelEntity.class))).thenAnswer(inv -> {
            EquipmentModelEntity entity = inv.getArgument(0);
            entity.setId(101L);
            entity.setCreatedAt(Instant.parse("2026-12-12T10:00:00Z"));
            return entity;
        });

        Map<String, Object> specs = new LinkedHashMap<>();
        specs.put("lumens", 3600);
        specs.put("ports", List.of("HDMI", "VGA"));

        EquipmentModelDto dto = service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Проектор",
                "  Epson ",
                " EB-X41 ",
                1L,
                "  equipment/epson/main.jpg  ",
                specs,
                null,
                24,
                List.of(2L, 1L)
        ));

        assertThat(dto.brand()).isEqualTo("Epson");
        assertThat(dto.model()).isEqualTo("EB-X41");
        assertThat(dto.photoUrl()).isEqualTo("equipment/epson/main.jpg");
        assertThat(dto.effectiveMaxBookingDays()).isEqualTo(21);
        assertThat(dto.effectiveMinAdvanceHours()).isEqualTo(24);
        assertThat(dto.allowedTaskTypes()).extracting(t -> t.id()).containsExactly(1L, 2L);
    }

    @Test
    void updateShouldSupportBlockingAndClearingBlockReasonOnUnblock() {
        EquipmentCategoryEntity cat1 = category(1L, "PROJECTOR", "Проекторы");
        EquipmentCategoryEntity cat2 = category(2L, "CABLE", "Кабели");
        TaskTypeEntity tt3 = taskType(3L, "TEST", "Тестирование");

        EquipmentModelEntity existing = new EquipmentModelEntity();
        existing.setId(55L);
        existing.setName("Old Name");
        existing.setCategory(cat1);
        existing.setCreatedAt(Instant.parse("2026-12-01T00:00:00Z"));

        when(equipmentModelRepository.findWithDetailsById(55L)).thenReturn(Optional.of(existing));
        when(equipmentCategoryRepository.findById(2L)).thenReturn(Optional.of(cat2));
        when(taskTypeRepository.findAllById(anyIterable())).thenReturn(List.of(tt3));
        when(equipmentModelRepository.saveAndFlush(any(EquipmentModelEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        EquipmentModelDto blockedDto = service.updateEquipmentModel(55L, new UpdateEquipmentModelRequest(
                "  Updated Name ",
                "UGREEN",
                "HD104",
                2L,
                "https://cdn.example.com/cable.jpg",
                Map.of("length_meters", 15),
                7,
                0,
                List.of(3L),
                true,
                "  Сломан разъём  "
        ));

        assertThat(blockedDto.isBookingBlocked()).isTrue();
        assertThat(blockedDto.blockReason()).isEqualTo("Сломан разъём");
        assertThat(blockedDto.effectiveMaxBookingDays()).isEqualTo(7);
        assertThat(blockedDto.effectiveMinAdvanceHours()).isEqualTo(0);
        assertThat(blockedDto.category().id()).isEqualTo(2L);
        assertThat(blockedDto.allowedTaskTypes()).extracting(t -> t.code()).containsExactly("TEST");

        // Unblocking must clear blockReason to null even if a stale string was passed
        EquipmentModelDto unblockedDto = service.updateEquipmentModel(55L, new UpdateEquipmentModelRequest(
                "Updated Name",
                null,
                null,
                2L,
                null,
                null,
                7,
                0,
                List.of(),
                false,
                "Stale reason should be cleared"
        ));

        assertThat(unblockedDto.isBookingBlocked()).isFalse();
        assertThat(unblockedDto.blockReason()).isNull();
        assertThat(unblockedDto.allowedTaskTypes()).isEmpty();
        assertThat(unblockedDto.specs()).isEmpty();
    }

    @Test
    void shouldRejectInvalidInputsAndMissingEntities() {
        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "   ", null, null, 1L, null, null, null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", "B".repeat(101), null, 1L, null, null, null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, "M".repeat(151), 1L, null, null, null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 0L, null, null, null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, "javascript:alert(1)", null, null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, Map.of("  ", 1), null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, 0, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, -1, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, Arrays.asList(1L, null))))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, List.of(0L))))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, List.of(1L, 1L))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(equipmentModelRepository);

        // Missing category -> 404
        when(equipmentCategoryRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 999L, null, null, null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);

        // Missing taskType -> 404
        when(equipmentCategoryRepository.findById(1L)).thenReturn(Optional.of(category(1L, "PROJECTOR", "Проекторы")));
        when(taskTypeRepository.findAllById(anyIterable())).thenReturn(List.of());
        assertThatThrownBy(() -> service.createEquipmentModel(new CreateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, List.of(888L))))
                .isInstanceOf(ResourceNotFoundException.class);

        // Update validation errors -> 400
        assertThatThrownBy(() -> service.updateEquipmentModel(1L, new UpdateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, null, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.updateEquipmentModel(1L, new UpdateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, null, true, "   ")))
                .isInstanceOf(BadRequestException.class);

        // Missing model on update -> 404
        when(equipmentModelRepository.findWithDetailsById(777L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateEquipmentModel(777L, new UpdateEquipmentModelRequest(
                "Name", null, null, 1L, null, null, null, null, null, false, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void archiveAndUnarchiveShouldBeIdempotentAndBlockActiveRequests() {
        EquipmentCategoryEntity cat = category(1L, "PROJECTOR", "Проекторы");
        EquipmentModelEntity entity = new EquipmentModelEntity();
        entity.setId(55L);
        entity.setName("Projector");
        entity.setCategory(cat);
        entity.setCreatedAt(Instant.parse("2026-12-01T00:00:00Z"));

        when(equipmentModelRepository.findWithDetailsById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.archiveEquipmentModel(999L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.unarchiveEquipmentModel(999L))
                .isInstanceOf(ResourceNotFoundException.class);

        when(equipmentModelRepository.findWithDetailsById(55L)).thenReturn(Optional.of(entity));
        when(requestItemRepository.existsByModelIdAndRequestStatusIn(eq(55L), any()))
                .thenReturn(true);
        assertThatThrownBy(() -> service.archiveEquipmentModel(55L))
                .isInstanceOf(ConflictException.class);

        when(requestItemRepository.existsByModelIdAndRequestStatusIn(eq(55L), any()))
                .thenReturn(false);
        when(equipmentModelRepository.saveAndFlush(any(EquipmentModelEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        EquipmentModelDto archived = service.archiveEquipmentModel(55L);
        assertThat(archived.isArchived()).isTrue();
        assertThat(archived.archivedAt()).isNotNull();
        Instant firstArchivedAt = archived.archivedAt();

        EquipmentModelDto archivedAgain = service.archiveEquipmentModel(55L);
        assertThat(archivedAgain.isArchived()).isTrue();
        assertThat(archivedAgain.archivedAt()).isEqualTo(firstArchivedAt);

        EquipmentModelDto unarchived = service.unarchiveEquipmentModel(55L);
        assertThat(unarchived.isArchived()).isFalse();
        assertThat(unarchived.archivedAt()).isNull();

        EquipmentModelDto unarchivedAgain = service.unarchiveEquipmentModel(55L);
        assertThat(unarchivedAgain.isArchived()).isFalse();
        assertThat(unarchivedAgain.archivedAt()).isNull();
    }

    private static EquipmentCategoryEntity category(Long id, String code, String name) {
        EquipmentCategoryEntity entity = new EquipmentCategoryEntity();
        entity.setId(id);
        entity.setCode(code);
        entity.setName(name);
        return entity;
    }

    private static TaskTypeEntity taskType(Long id, String code, String name) {
        TaskTypeEntity entity = new TaskTypeEntity();
        entity.setId(id);
        entity.setCode(code);
        entity.setName(name);
        return entity;
    }

    private static BookingSettingEntity intSetting(String key, String value) {
        BookingSettingEntity entity = new BookingSettingEntity();
        entity.setSettingKey(key);
        entity.setSettingValue(value);
        entity.setValueType(SettingValueType.INT);
        return entity;
    }
}

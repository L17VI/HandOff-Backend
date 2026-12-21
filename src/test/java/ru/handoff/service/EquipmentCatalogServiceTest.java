package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.dto.EquipmentModelDetailDto;
import ru.handoff.dto.ModelAvailabilityCalendarDto;
import ru.handoff.dto.ModelRecommendationDto;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RecommendationSourceType;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.SettingValueType;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentRecommendationRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.UnitOccupancyInterval;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EquipmentCatalogServiceTest {

    @Mock
    private EquipmentModelRepository equipmentModelRepository;

    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;

    @Mock
    private EquipmentRecommendationRepository equipmentRecommendationRepository;

    @Mock
    private BookingSettingRepository bookingSettingRepository;

    @Mock
    private EquipmentUnitAvailabilityService availabilityService;

    private EquipmentCatalogService service;

    @BeforeEach
    void setUp() {
        service = new EquipmentCatalogService(
                equipmentModelRepository,
                equipmentUnitRepository,
                equipmentRecommendationRepository,
                bookingSettingRepository,
                availabilityService
        );
    }

    @Test
    void includeBlockedShouldBeForbiddenForNonAdminAndRejectNullPrincipalWith401() {
        assertThatThrownBy(() -> service.getCatalog(null, null, null, null, null, false, false, null))
                .isInstanceOf(UnauthorizedException.class);

        for (RoleCode role : List.of(RoleCode.STUDENT, RoleCode.CURATOR, RoleCode.EVENT_CURATOR)) {
            AuthenticatedUserPrincipal principal = principalWithRole(role);
            assertThatThrownBy(() -> service.getCatalog(null, null, null, null, null, true, false, principal))
                    .isInstanceOf(ForbiddenException.class);
        }

        verifyNoInteractions(equipmentModelRepository, equipmentUnitRepository, equipmentRecommendationRepository);
    }

    @Test
    void invalidFiltersAndDatesShouldThrowBadRequestBeforeRepositoryCalls() {
        AuthenticatedUserPrincipal student = principalWithRole(RoleCode.STUDENT);
        when(availabilityService.parseOptionalAvailabilityWindow("2026-12-20", null, "startDate", "endDate"))
                .thenThrow(new BadRequestException("startDate and endDate must both be provided together"));

        assertThatThrownBy(() -> service.getCatalog(0L, null, null, null, null, false, false, student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getCatalog(null, -5L, null, null, null, false, false, student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getCatalog(null, null, "2026-12-20", null, null, false, false, student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelDetails(null, null, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelDetails(0L, null, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelDetails(-1L, null, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelDetails(10L, "2026-12-20", null))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(equipmentModelRepository, equipmentUnitRepository, equipmentRecommendationRepository);
    }

    @Test
    void emptyCatalogShouldSkipBatchQueries() {
        AuthenticatedUserPrincipal admin = principalWithRole(RoleCode.ADMIN);
        when(availabilityService.parseOptionalAvailabilityWindow(null, null, "startDate", "endDate"))
                .thenReturn(Optional.empty());
        when(equipmentModelRepository.findAll(
                ArgumentMatchers.<Specification<EquipmentModelEntity>>any(), any(Sort.class)))
                .thenReturn(List.of());

        List<EquipmentModelDetailDto> result = service.getCatalog(
                null, null, null, null, "   ", true, false, admin);

        assertThat(result).isEmpty();
        verifyNoInteractions(equipmentUnitRepository, equipmentRecommendationRepository, bookingSettingRepository);
    }

    @Test
    void catalogShouldComputeAvailabilityExternalFlagsSectorsWithoutBoxNumberAndCombinedRecommendations() {
        AuthenticatedUserPrincipal student = principalWithRole(RoleCode.STUDENT);

        EquipmentCategoryEntity projCat = category(1L, "PROJECTOR", "Проекторы");
        EquipmentCategoryEntity furnCat = category(3L, "FURNITURE", "Мебель");
        EquipmentCategoryEntity cableCat = category(2L, "CABLE", "Кабели");

        TaskTypeEntity tt2 = taskType(2L, "DEFENSE", "Защита");
        TaskTypeEntity tt1 = taskType(1L, "EXHIBITION", "Выставка");

        EquipmentModelEntity projector = model(10L, "Epson EB-685W", projCat, false, null, null, 24, Set.of(tt2, tt1));
        EquipmentModelEntity cube = model(20L, "Куб 50x50", furnCat, false, null, 7, 12, Set.of());
        EquipmentModelEntity cable = model(30L, "HDMI 15м", cableCat, false, null, null, 0, Set.of());
        EquipmentModelEntity mixed = model(40L, "Смешанная модель", furnCat, false, null, 5, 0, Set.of());

        StorageLocationEntity locAud = location(1L, StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка №1");
        StorageLocationEntity locHome = location(2L, StorageLocationType.ADMIN_HOME, null, "Дом администратора", null, "Секретный ящик");
        StorageLocationEntity locExt = location(3L, StorageLocationType.EXTERNAL_VENUE, null, "Артэтаж", "Склад площадки", "Ящик-99");

        EquipmentUnitEntity projU1 = unit(101L, projector, OwnerInfo.UNIVERSITY, locAud);
        EquipmentUnitEntity projU2 = unit(102L, projector, OwnerInfo.PERSONAL_ADMIN, locHome);
        EquipmentUnitEntity projU3 = unit(103L, projector, OwnerInfo.UNIVERSITY, locAud);
        EquipmentUnitEntity cubeExt = unit(201L, cube, OwnerInfo.EXTERNAL, locExt);
        EquipmentUnitEntity mixedExt = unit(401L, mixed, OwnerInfo.EXTERNAL, locExt);
        EquipmentUnitEntity mixedUni = unit(402L, mixed, OwnerInfo.UNIVERSITY, locAud);

        EquipmentRecommendationEntity catRec = recommendation(5L, projCat, null, cable, 1, true, "Категорийная");
        EquipmentRecommendationEntity modelRec = recommendation(9L, null, projector, cube, 2, false, "Модельная");

        Instant start = Instant.parse("2026-12-20T09:00:00Z");
        Instant end = Instant.parse("2026-12-20T18:00:00Z");

        when(availabilityService.parseOptionalAvailabilityWindow("2026-12-20", "2026-12-20", "startDate", "endDate"))
                .thenReturn(Optional.of(new EquipmentUnitAvailabilityService.TimeRange(start, end)));
        when(equipmentModelRepository.findAll(
                ArgumentMatchers.<Specification<EquipmentModelEntity>>any(), any(Sort.class)))
                .thenReturn(List.of(projector, cube, mixed));
        when(bookingSettingRepository.findAllById(anyIterable()))
                .thenReturn(List.of(intSetting("default_max_booking_days", "21")));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(10L, 20L, 40L)))
                .thenReturn(List.of(projU1, projU2, projU3, cubeExt, mixedExt, mixedUni));
        when(availabilityService.findOccupiedUnitIds(start, end))
                .thenReturn(Set.of(101L));
        when(equipmentRecommendationRepository.findMatchingWithDetails(anyCollection(), anyCollection()))
                .thenReturn(List.of(catRec, modelRec));

        List<EquipmentModelDetailDto> result = service.getCatalog(
                null, null, "2026-12-20", "2026-12-20", null, false, false, student);

        assertThat(result).hasSize(3);

        EquipmentModelDetailDto projDto = result.get(0);
        assertThat(projDto.bookable()).isTrue();
        assertThat(projDto.availabilityNote()).isNull();
        assertThat(projDto.effectiveMaxBookingDays()).isEqualTo(21);
        assertThat(projDto.effectiveMinAdvanceHours()).isEqualTo(24);
        assertThat(projDto.maxBookingDaysOverride()).isNull();
        assertThat(projDto.minAdvanceHoursOverride()).isEqualTo(24);
        assertThat(projDto.allowedTaskTypes()).extracting(t -> t.id()).containsExactly(1L, 2L);
        assertThat(projDto.totalWorkingUnits()).isEqualTo(3);
        assertThat(projDto.availableUnitsCount()).isEqualTo(2);
        assertThat(projDto.storageSectors()).containsExactly("Дом администратора", "Корпус D, ауд. D734, Стеллаж A");
        assertThat(projDto.storageSectors()).noneMatch(s -> s.contains("Коробка") || s.contains("ящик"));
        assertThat(projDto.recommendations())
                .extracting(ModelRecommendationDto::sourceType)
                .containsExactly(RecommendationSourceType.MODEL, RecommendationSourceType.CATEGORY);
        assertThat(projDto.recommendations().get(0).id()).isEqualTo(9L);
        assertThat(projDto.recommendations().get(1).id()).isEqualTo(5L);

        EquipmentModelDetailDto cubeDto = result.get(1);
        assertThat(cubeDto.bookable()).isFalse();
        assertThat(cubeDto.availabilityNote()).isEqualTo("Уточнить доступность");
        assertThat(cubeDto.totalWorkingUnits()).isEqualTo(1);
        assertThat(cubeDto.availableUnitsCount()).isEqualTo(1);
        assertThat(cubeDto.storageSectors()).containsExactly("Артэтаж, Склад площадки");
        assertThat(cubeDto.storageSectors()).noneMatch(s -> s.contains("Ящик-99"));

        EquipmentModelDetailDto mixedDto = result.get(2);
        assertThat(mixedDto.bookable()).isTrue();
        assertThat(mixedDto.availabilityNote()).isNull();
        assertThat(mixedDto.totalWorkingUnits()).isEqualTo(2);
        assertThat(mixedDto.availableUnitsCount()).isEqualTo(2);
        assertThat(mixedDto.storageSectors()).containsExactly(
                "Артэтаж, Склад площадки",
                "Корпус D, ауд. D734, Стеллаж A"
        );

        verify(availabilityService).findOccupiedUnitIds(start, end);
    }

    @Test
    void modelDetailsShouldReturnBlockedModelWithZeroAvailableAndThrow404WhenMissing() {
        EquipmentCategoryEntity cat = category(1L, "PROJECTOR", "Проекторы");
        EquipmentModelEntity blocked = model(77L, "Blocked Model", cat, true, "На ремонте", 5, 12, Set.of());
        StorageLocationEntity loc = location(1L, StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        EquipmentUnitEntity workingUnit = unit(701L, blocked, OwnerInfo.UNIVERSITY, loc);

        when(availabilityService.parseOptionalAvailabilityWindow(null, null, "startDate", "endDate"))
                .thenReturn(Optional.empty());
        when(equipmentModelRepository.findWithDetailsById(77L)).thenReturn(Optional.of(blocked));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(77L)))
                .thenReturn(List.of(workingUnit));
        when(equipmentRecommendationRepository.findMatchingWithDetails(List.of(77L), Set.of(1L)))
                .thenReturn(List.of());

        EquipmentModelDetailDto dto = service.getModelDetails(77L, null, null);
        assertThat(dto.isBookingBlocked()).isTrue();
        assertThat(dto.blockReason()).isEqualTo("На ремонте");
        assertThat(dto.maxBookingDaysOverride()).isEqualTo(5);
        assertThat(dto.minAdvanceHoursOverride()).isEqualTo(12);
        assertThat(dto.bookable()).isFalse();
        assertThat(dto.availabilityNote()).isNull();
        assertThat(dto.totalWorkingUnits()).isEqualTo(1);
        assertThat(dto.availableUnitsCount()).isZero();
        assertThat(dto.storageSectors()).containsExactly("Корпус D, ауд. D734, Стеллаж A");

        when(equipmentModelRepository.findWithDetailsById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getModelDetails(999L, null, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void formatStorageSectorShouldIgnoreBoxNumberAndNotes() {
        StorageLocationEntity fullAud = location(1L, StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        fullAud.setNotes("Секретная заметка");
        assertThat(EquipmentCatalogService.formatStorageSector(fullAud))
                .isEqualTo("Корпус D, ауд. D734, Стеллаж A");

        StorageLocationEntity adminHome = location(2L, StorageLocationType.ADMIN_HOME, null, "Дом администратора", null, "Коробка 2");
        assertThat(EquipmentCatalogService.formatStorageSector(adminHome))
                .isEqualTo("Дом администратора");

        StorageLocationEntity external = location(3L, StorageLocationType.EXTERNAL_VENUE, null, "Артэтаж", "Склад площадки", "Коробка 3");
        assertThat(EquipmentCatalogService.formatStorageSector(external))
                .isEqualTo("Артэтаж, Склад площадки");
    }

    private static AuthenticatedUserPrincipal principalWithRole(RoleCode roleCode) {
        return new AuthenticatedUserPrincipal(
                1L,
                roleCode.name().toLowerCase() + "@handoff.local",
                "Test User",
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, null, Instant.now().minusSeconds(60), null))
        );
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

    private static EquipmentModelEntity model(
            Long id,
            String name,
            EquipmentCategoryEntity category,
            boolean blocked,
            String blockReason,
            Integer maxDays,
            Integer minHours,
            Set<TaskTypeEntity> taskTypes
    ) {
        EquipmentModelEntity entity = new EquipmentModelEntity();
        entity.setId(id);
        entity.setName(name);
        entity.setCategory(category);
        entity.setSpecs(Map.of("k", "v"));
        entity.setBookingBlocked(blocked);
        entity.setBlockReason(blockReason);
        entity.setMaxBookingDaysOverride(maxDays);
        entity.setMinAdvanceHoursOverride(minHours);
        entity.setAllowedTaskTypes(taskTypes);
        return entity;
    }

    private static StorageLocationEntity location(
            Long id,
            StorageLocationType type,
            String building,
            String room,
            String sector,
            String boxNumber
    ) {
        StorageLocationEntity entity = new StorageLocationEntity();
        entity.setId(id);
        entity.setLocationType(type);
        entity.setBuilding(building);
        entity.setRoom(room);
        entity.setSector(sector);
        entity.setBoxNumber(boxNumber);
        return entity;
    }

    private static EquipmentUnitEntity unit(
            Long id,
            EquipmentModelEntity model,
            OwnerInfo ownerInfo,
            StorageLocationEntity location
    ) {
        EquipmentUnitEntity entity = new EquipmentUnitEntity();
        entity.setId(id);
        entity.setModel(model);
        entity.setOwnerInfo(ownerInfo);
        entity.setConditionStatus(ConditionStatus.WORKING);
        entity.setStorageLocation(location);
        entity.setBookingBlocked(false);
        return entity;
    }

    private static EquipmentRecommendationEntity recommendation(
            Long id,
            EquipmentCategoryEntity sourceCategory,
            EquipmentModelEntity sourceModel,
            EquipmentModelEntity recommendedModel,
            int quantity,
            boolean mandatoryHint,
            String note
    ) {
        EquipmentRecommendationEntity entity = new EquipmentRecommendationEntity();
        entity.setId(id);
        entity.setSourceCategory(sourceCategory);
        entity.setSourceModel(sourceModel);
        entity.setRecommendedModel(recommendedModel);
        entity.setRecommendedQuantity(quantity);
        entity.setMandatoryHint(mandatoryHint);
        entity.setNote(note);
        return entity;
    }

    private static BookingSettingEntity intSetting(String key, String value) {
        BookingSettingEntity entity = new BookingSettingEntity();
        entity.setSettingKey(key);
        entity.setSettingValue(value);
        entity.setValueType(SettingValueType.INT);
        return entity;
    }

    @Test
    void getModelAvailabilityShouldValidateInputEnforce90DayCapAndComputeDailyCounts() {
        assertThatThrownBy(() -> service.getModelAvailability(0L, "2026-12-01", "2026-12-02"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelAvailability(1L, "", "2026-12-02"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelAvailability(1L, "not-a-date", "2026-12-02"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelAvailability(1L, "2026-12-05", "2026-12-02"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getModelAvailability(1L, "2026-01-01", "2026-04-01"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("90 days");

        when(equipmentModelRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getModelAvailability(999L, "2026-12-01", "2026-12-03"))
                .isInstanceOf(ResourceNotFoundException.class);

        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setId(10L);
        model.setName("Projector");
        model.setBookingBlocked(false);
        model.setArchived(false);

        StorageLocationEntity loc = location(1L, StorageLocationType.AUDITORIUM, "D", "D734", null, "Box 1");
        EquipmentUnitEntity u1 = unit(101L, model, OwnerInfo.UNIVERSITY, loc);
        EquipmentUnitEntity u2 = unit(102L, model, OwnerInfo.UNIVERSITY, loc);

        when(equipmentModelRepository.findById(10L)).thenReturn(Optional.of(model));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(10L)))
                .thenReturn(List.of(u1, u2));
        when(equipmentUnitRepository.findOccupiedUnitIntervals(
                eq(List.of(101L, 102L)),
                eq(List.of(RequestStatus.APPROVED, RequestStatus.ISSUED, RequestStatus.OVERDUE, RequestStatus.DISPUTE)),
                eq(Instant.parse("2026-12-01T00:00:00Z")),
                eq(Instant.parse("2026-12-04T00:00:00Z"))
        )).thenReturn(List.of(
                new UnitOccupancyInterval(101L, Instant.parse("2026-12-01T09:00:00Z"), Instant.parse("2026-12-02T18:00:00Z")),
                new UnitOccupancyInterval(101L, Instant.parse("2026-12-02T08:00:00Z"), Instant.parse("2026-12-02T20:00:00Z")),
                new UnitOccupancyInterval(102L, Instant.parse("2026-12-02T00:00:00Z"), Instant.parse("2026-12-03T00:00:00Z"))
        ));

        ModelAvailabilityCalendarDto calendar =
                service.getModelAvailability(10L, "2026-12-01", "2026-12-03");
        assertThat(calendar.modelId()).isEqualTo(10L);
        assertThat(calendar.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(calendar.to()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(calendar.totalWorkingUnits()).isEqualTo(2);
        assertThat(calendar.isBookingBlocked()).isFalse();
        assertThat(calendar.isArchived()).isFalse();
        assertThat(calendar.days()).hasSize(3);
        assertThat(calendar.days().get(0).occupiedUnits()).isEqualTo(1);
        assertThat(calendar.days().get(0).availableUnits()).isEqualTo(1);
        assertThat(calendar.days().get(1).occupiedUnits()).isEqualTo(2);
        assertThat(calendar.days().get(1).availableUnits()).isEqualTo(0);
        assertThat(calendar.days().get(2).occupiedUnits()).isEqualTo(0);
        assertThat(calendar.days().get(2).availableUnits()).isEqualTo(2);
    }

    @Test
    void getModelAvailabilityShouldReturnZeroAvailableForBlockedOrArchivedModel() {
        EquipmentModelEntity blocked = new EquipmentModelEntity();
        blocked.setId(11L);
        blocked.setBookingBlocked(true);
        blocked.setArchived(false);

        StorageLocationEntity loc = location(1L, StorageLocationType.AUDITORIUM, "D", "D734", null, "Box 1");
        when(equipmentModelRepository.findById(11L)).thenReturn(Optional.of(blocked));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(11L)))
                .thenReturn(List.of(unit(101L, blocked, OwnerInfo.UNIVERSITY, loc)));

        ModelAvailabilityCalendarDto dto =
                service.getModelAvailability(11L, "2026-12-01", "2026-12-02");
        assertThat(dto.isBookingBlocked()).isTrue();
        assertThat(dto.isArchived()).isFalse();
        assertThat(dto.days()).allSatisfy(day -> {
            assertThat(day.totalUnits()).isEqualTo(1);
            assertThat(day.occupiedUnits()).isZero();
            assertThat(day.availableUnits()).isZero();
        });
    }
}

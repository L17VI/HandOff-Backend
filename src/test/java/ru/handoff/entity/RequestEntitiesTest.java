package ru.handoff.entity;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

class RequestEntitiesTest {

    @Test
    void requestEntityContractShouldFollowIdEqualityAndAvoidLazyRelationsInToString() {
        UserEntity lazyUser = Mockito.mock(UserEntity.class);
        EventEntity lazyEvent = Mockito.mock(EventEntity.class);
        TaskTypeEntity lazyTaskType = Mockito.mock(TaskTypeEntity.class);

        RequestEntity first = new RequestEntity();
        first.setId(10L);
        first.setUser(lazyUser);
        first.setEvent(lazyEvent);
        first.setTaskType(lazyTaskType);
        first.setPurpose("Защита диплома");
        first.setUsageLocation("D412");
        first.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        first.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        first.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));
        first.setStatus(RequestStatus.PENDING);

        RequestEntity second = new RequestEntity();
        second.setId(10L);
        second.setStatus(RequestStatus.APPROVED);

        RequestEntity different = new RequestEntity();
        different.setId(11L);

        RequestEntity transientEntity = new RequestEntity();
        transientEntity.onCreate();
        assertThat(transientEntity.getCreatedAt()).isNotNull();
        assertThat(transientEntity.getUsageLocationType()).isEqualTo(UsageLocationType.OTHER);
        assertThat(transientEntity.getStatus()).isEqualTo(RequestStatus.PENDING);

        assertEqualityContract(first, second, different, transientEntity);
        assertThat(first.toString())
                .contains("id=10")
                .contains("status=PENDING")
                .doesNotContain("user=")
                .doesNotContain("event=")
                .doesNotContain("taskType=")
                .doesNotContain("Защита диплома");

        verifyNoInteractions(lazyUser, lazyEvent, lazyTaskType);
    }

    @Test
    void requestItemEntityContractShouldFollowIdEqualityAndAvoidLazyRelationsInToString() {
        RequestEntity lazyRequest = Mockito.mock(RequestEntity.class);
        EquipmentModelEntity lazyModel = Mockito.mock(EquipmentModelEntity.class);

        RequestItemEntity first = new RequestItemEntity();
        first.setId(20L);
        first.setRequest(lazyRequest);
        first.setModel(lazyModel);
        first.setQuantity(3);

        RequestItemEntity second = new RequestItemEntity();
        second.setId(20L);
        second.setQuantity(5);

        RequestItemEntity different = new RequestItemEntity();
        different.setId(21L);

        assertEqualityContract(first, second, different, new RequestItemEntity());
        assertThat(first.toString())
                .contains("id=20")
                .contains("quantity=3")
                .doesNotContain("request=")
                .doesNotContain("model=");

        verifyNoInteractions(lazyRequest, lazyModel);
    }

    @Test
    void requestItemUnitEntityContractShouldFollowIdEqualityAndAvoidLazyRelationsInToString() {
        RequestItemEntity lazyItem = Mockito.mock(RequestItemEntity.class);
        EquipmentUnitEntity lazyUnit = Mockito.mock(EquipmentUnitEntity.class);

        RequestItemUnitEntity first = new RequestItemUnitEntity();
        first.setId(30L);
        first.setRequestItem(lazyItem);
        first.setUnit(lazyUnit);

        RequestItemUnitEntity second = new RequestItemUnitEntity();
        second.setId(30L);

        RequestItemUnitEntity different = new RequestItemUnitEntity();
        different.setId(31L);

        assertEqualityContract(first, second, different, new RequestItemUnitEntity());
        assertThat(first.toString())
                .contains("id=30")
                .doesNotContain("requestItem=")
                .doesNotContain("unit=");

        verifyNoInteractions(lazyItem, lazyUnit);
    }

    @Test
    void requestExtensionEntityContractShouldFollowIdEqualityAndAvoidLazyRelationsInToString() {
        RequestEntity lazyRequest = Mockito.mock(RequestEntity.class);
        UserEntity lazyUser = Mockito.mock(UserEntity.class);

        RequestExtensionEntity first = new RequestExtensionEntity();
        first.setId(40L);
        first.setRequest(lazyRequest);
        first.setRequestedByUser(lazyUser);
        first.setOldEndDate(Instant.parse("2026-12-20T18:00:00Z"));
        first.setNewEndDate(Instant.parse("2026-12-21T18:00:00Z"));
        first.setReason("Нужно больше времени");
        first.setStatus(RequestExtensionStatus.PENDING);

        RequestExtensionEntity second = new RequestExtensionEntity();
        second.setId(40L);
        second.setStatus(RequestExtensionStatus.APPROVED);

        RequestExtensionEntity different = new RequestExtensionEntity();
        different.setId(41L);

        RequestExtensionEntity transientEntity = new RequestExtensionEntity();
        transientEntity.onCreate();
        assertThat(transientEntity.getCreatedAt()).isNotNull();
        assertThat(transientEntity.getStatus()).isEqualTo(RequestExtensionStatus.PENDING);

        assertEqualityContract(first, second, different, transientEntity);
        assertThat(first.toString())
                .contains("id=40")
                .contains("status=PENDING")
                .doesNotContain("request=")
                .doesNotContain("requestedByUser=");

        verifyNoInteractions(lazyRequest, lazyUser);
    }

    @Test
    void returnIssueEntityContractShouldFollowIdEqualityAndAvoidLazyRelationsInToString() {
        RequestEntity lazyRequest = Mockito.mock(RequestEntity.class);
        EquipmentUnitEntity lazyUnit = Mockito.mock(EquipmentUnitEntity.class);
        UserEntity lazyReporter = Mockito.mock(UserEntity.class);

        ReturnIssueEntity first = new ReturnIssueEntity();
        first.setId(50L);
        first.setRequest(lazyRequest);
        first.setUnit(lazyUnit);
        first.setReportedByUser(lazyReporter);
        first.setIssueType(ReturnIssueType.DAMAGE);
        first.setDescription("Царапина на корпусе");
        first.setPhotoUrls(List.of("issues/50/1.jpg"));
        first.setResolved(true);

        ReturnIssueEntity second = new ReturnIssueEntity();
        second.setId(50L);
        second.setIssueType(ReturnIssueType.OTHER);

        ReturnIssueEntity different = new ReturnIssueEntity();
        different.setId(51L);

        ReturnIssueEntity transientEntity = new ReturnIssueEntity();
        assertThat(transientEntity.getPhotoUrls()).isEmpty();
        transientEntity.setPhotoUrls(null);
        transientEntity.onCreate();
        assertThat(transientEntity.getCreatedAt()).isNotNull();
        assertThat(transientEntity.getPhotoUrls()).isEmpty();

        assertEqualityContract(first, second, different, transientEntity);
        assertThat(first.toString())
                .contains("id=50")
                .contains("issueType=DAMAGE")
                .contains("isResolved=true")
                .doesNotContain("request=")
                .doesNotContain("unit=")
                .doesNotContain("reportedByUser=");

        verifyNoInteractions(lazyRequest, lazyUnit, lazyReporter);
    }

    @Test
    void notificationEntityContractShouldFollowIdEqualityAndAvoidLazyRelationsInToString() {
        UserEntity lazyUser = Mockito.mock(UserEntity.class);
        RequestEntity lazyRequest = Mockito.mock(RequestEntity.class);

        NotificationEntity first = new NotificationEntity();
        first.setId(60L);
        first.setUser(lazyUser);
        first.setRequest(lazyRequest);
        first.setNotificationType(NotificationType.NEW_REQUEST);
        first.setTitle("Новая заявка #10");
        first.setMessage("Текст уведомления");
        first.setRead(false);

        NotificationEntity second = new NotificationEntity();
        second.setId(60L);
        second.setRead(true);

        NotificationEntity different = new NotificationEntity();
        different.setId(61L);

        NotificationEntity transientEntity = new NotificationEntity();
        transientEntity.onCreate();
        assertThat(transientEntity.getCreatedAt()).isNotNull();

        assertEqualityContract(first, second, different, transientEntity);
        assertThat(first.toString())
                .contains("id=60")
                .contains("notificationType=NEW_REQUEST")
                .contains("isRead=false")
                .doesNotContain("user=")
                .doesNotContain("request=");

        verifyNoInteractions(lazyUser, lazyRequest);
    }

    private static <T> void assertEqualityContract(T first, T second, T different, T transientEntity) {
        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first).isNotEqualTo(transientEntity);
        assertThat(transientEntity).isNotEqualTo(first);
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("not-an-entity");
    }
}

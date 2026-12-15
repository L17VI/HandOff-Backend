package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.ReturnIssueType;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Equipment return issue payload embedded in {@link RequestDetailDto}.
 */
public record ReturnIssueDto(
        Long id,
        Long unitId,
        Long reportedByUserId,
        ReturnIssueType issueType,
        String description,
        List<String> photoUrls,
        @JsonProperty("isResolved")
        boolean isResolved,
        String resolutionNotes,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt
) {

    public ReturnIssueDto {
        photoUrls = photoUrls == null
                ? List.of()
                : photoUrls.stream().filter(Objects::nonNull).toList();
    }

    public static ReturnIssueDto from(ReturnIssueEntity entity) {
        Objects.requireNonNull(entity, "returnIssue must not be null");
        return new ReturnIssueDto(
                entity.getId(),
                Objects.requireNonNull(entity.getUnit(), "returnIssue unit must not be null").getId(),
                Objects.requireNonNull(entity.getReportedByUser(), "reportedByUser must not be null").getId(),
                entity.getIssueType(),
                entity.getDescription(),
                entity.getPhotoUrls(),
                entity.isResolved(),
                entity.getResolutionNotes(),
                entity.getCreatedAt()
        );
    }
}

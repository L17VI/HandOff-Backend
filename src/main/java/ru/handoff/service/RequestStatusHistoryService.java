package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RequestStatusHistoryEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.UserRepository;

import java.time.Instant;
import java.util.Objects;

/**
 * Records audit trail entries for booking request status transitions.
 */
@Service
@RequiredArgsConstructor
public class RequestStatusHistoryService {

    private final RequestStatusHistoryRepository requestStatusHistoryRepository;
    private final UserRepository userRepository;

    public RequestStatusHistoryEntity recordTransition(
            RequestEntity request,
            RequestStatus fromStatus,
            RequestStatus toStatus,
            Long changedByUserId,
            String comment,
            Instant changedAt
    ) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(toStatus, "toStatus must not be null");

        UserEntity changedByUser = changedByUserId != null
                ? userRepository.findById(changedByUserId).orElse(null)
                : null;

        RequestStatusHistoryEntity entity = new RequestStatusHistoryEntity();
        entity.setRequest(request);
        entity.setFromStatus(fromStatus);
        entity.setToStatus(toStatus);
        entity.setChangedByUser(changedByUser);
        entity.setComment(comment);
        entity.setChangedAt(changedAt != null ? changedAt : Instant.now());

        return requestStatusHistoryRepository.saveAndFlush(entity);
    }
}

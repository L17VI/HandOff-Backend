package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.EventDto;
import ru.handoff.dto.EventRequest;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;
import ru.handoff.entity.RoleCode;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.EventSpecifications;
import ru.handoff.repository.RequestRepository;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Service managing calendar events, strict ISO 8601 / workday date parsing, and filtered listing.
 */
@Service
@RequiredArgsConstructor
public class EventService {

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_VENUE_LENGTH = 255;
    private static final Sort ORDER_BY_START_DATE_AND_ID_ASC = Sort.by(
            Sort.Order.asc("startDate"),
            Sort.Order.asc("id")
    );

    private final EventRepository eventRepository;
    private final RequestRepository requestRepository;

    @Transactional(readOnly = true)
    public List<EventDto> getEvents(
            String rawDateFrom,
            String rawDateTo,
            EventType eventType,
            boolean includeArchived,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Instant dateFrom = DateTimeInputParser.parseOptionalRangeStart(rawDateFrom, "dateFrom");
        Instant dateTo = DateTimeInputParser.parseOptionalRangeEnd(rawDateTo, "dateTo");
        if (dateFrom != null && dateTo != null && dateTo.isBefore(dateFrom)) {
            throw new BadRequestException("dateTo must not be before dateFrom");
        }
        boolean effectiveIncludeArchived = includeArchived
                && (principal.hasRole(RoleCode.ADMIN) || principal.hasRole(RoleCode.CURATOR));
        Specification<EventEntity> spec = EventSpecifications.withFilters(
                dateFrom, dateTo, eventType, effectiveIncludeArchived);
        return eventRepository.findAll(spec, ORDER_BY_START_DATE_AND_ID_ASC).stream()
                .map(EventDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public EventDto getEventById(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        return eventRepository.findById(id)
                .map(EventDto::from)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id " + id + " was not found"));
    }

    @Transactional
    public EventDto createEvent(EventRequest request, Long createdByUserId) {
        if (createdByUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Objects.requireNonNull(request, "request must not be null");

        EventEntity entity = new EventEntity();
        applyRequest(entity, request);
        entity.setCreatedByUserId(createdByUserId);
        return EventDto.from(eventRepository.save(entity));
    }

    @Transactional
    public EventDto updateEvent(Long id, EventRequest request) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        EventEntity entity = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id " + id + " was not found"));
        applyRequest(entity, request);
        return EventDto.from(eventRepository.save(entity));
    }

    @Transactional
    public EventDto archiveEvent(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        EventEntity entity = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id " + id + " was not found"));
        if (entity.isArchived()) {
            return EventDto.from(entity);
        }
        entity.setArchived(true);
        entity.setArchivedAt(Instant.now());
        return EventDto.from(eventRepository.saveAndFlush(entity));
    }

    @Transactional
    public EventDto unarchiveEvent(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        EventEntity entity = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id " + id + " was not found"));
        if (!entity.isArchived()) {
            return EventDto.from(entity);
        }
        entity.setArchived(false);
        entity.setArchivedAt(null);
        return EventDto.from(eventRepository.saveAndFlush(entity));
    }

    @Transactional
    public void deleteEvent(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        EventEntity entity = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id " + id + " was not found"));
        if (requestRepository.existsByEventId(id)) {
            throw new ConflictException(
                    "Event with id " + id + " is referenced by requests and cannot be deleted; archive it instead");
        }
        try {
            eventRepository.delete(entity);
            eventRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    "Event with id " + id + " is referenced by other records and cannot be deleted; archive it instead");
        }
    }

    private static void applyRequest(EventEntity entity, EventRequest request) {
        String title = TextNormalizer.requireNonBlankBounded(request.title(), MAX_TITLE_LENGTH, "Title");
        if (request.eventType() == null) {
            throw new BadRequestException("Event type must not be null");
        }
        String venue = TextNormalizer.normalizeOptionalBounded(request.venue(), MAX_VENUE_LENGTH, "Venue");
        String description = TextNormalizer.normalizeOptional(request.description());

        Instant startDate = DateTimeInputParser.parseRequiredStartDate(request.startDate(), "startDate");
        Instant endDate = DateTimeInputParser.parseRequiredEndDate(request.endDate(), "endDate");
        if (!endDate.isAfter(startDate)) {
            throw new BadRequestException("End date must be after start date");
        }

        entity.setTitle(title);
        entity.setEventType(request.eventType());
        entity.setVenue(venue);
        entity.setDescription(description);
        entity.setStartDate(startDate);
        entity.setEndDate(endDate);
    }
}

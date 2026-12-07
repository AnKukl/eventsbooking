package com.example.eventsbooking.event;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EventRepository extends JpaRepository<Event, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<Event> {

    /** The public catalog: only published events, never places. */
    Page<Event> findByStatusAndKind(EventStatus status, EventKind kind, Pageable pageable);

    boolean existsByIdAndStatusAndKind(long id, EventStatus status, EventKind kind);

    /**
     * The event with its row locked until the transaction ends (SELECT ... FOR UPDATE). Bookings of one event take their
     * turn on this lock instead of racing on the version and running out of retries (docs/decisions.md, 020).
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Event e WHERE e.id = :id")
    java.util.Optional<Event> findByIdForUpdate(@Param("id") long id);

    /** Seeded places, to update them instead of adding them again. */
    java.util.List<Event> findBySourceRefIn(java.util.Collection<String> sourceRefs);

    // ---- the organizer's own events ----

    Page<Event> findByOrganizerId(long organizerId, Pageable pageable);

    Page<Event> findByOrganizerIdAndStatus(long organizerId, EventStatus status, Pageable pageable);

    @Query("SELECT e FROM Event e WHERE e.organizerId = :organizerId AND e.status = com.example.eventsbooking.event.EventStatus.PUBLISHED "
            + "AND e.bookedCount < e.capacity")
    Page<Event> findPublishedWithFreeSeats(@Param("organizerId") long organizerId, Pageable pageable);

    @Query("SELECT e FROM Event e WHERE e.organizerId = :organizerId AND e.status = com.example.eventsbooking.event.EventStatus.PUBLISHED "
            + "AND e.bookedCount >= e.capacity")
    Page<Event> findSoldOut(@Param("organizerId") long organizerId, Pageable pageable);
}

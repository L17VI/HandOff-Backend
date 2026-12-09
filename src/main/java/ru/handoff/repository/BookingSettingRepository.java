package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.BookingSettingEntity;

import java.util.List;

/**
 * Spring Data repository for {@link BookingSettingEntity}.
 */
public interface BookingSettingRepository extends JpaRepository<BookingSettingEntity, String> {

    List<BookingSettingEntity> findAllByOrderBySettingKeyAsc();
}

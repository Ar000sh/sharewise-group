package de.hsh.favs.sharewise.group.persistence;

import de.hsh.favs.sharewise.group.domain.RejectedBooking;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RejectedBookingRepository extends JpaRepository<RejectedBooking, UUID> {

}

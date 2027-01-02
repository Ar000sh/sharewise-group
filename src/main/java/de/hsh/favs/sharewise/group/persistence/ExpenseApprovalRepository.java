package de.hsh.favs.sharewise.group.persistence;

import de.hsh.favs.sharewise.group.domain.ExpenseApproval;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExpenseApprovalRepository extends JpaRepository<ExpenseApproval, UUID> {

	@Query("select a.bookingReference from ExpenseApproval a where a.groupId = :groupId")
	List<UUID> findReferences(@Param("groupId") UUID groupId);

	/** The open approvals this person pays for or takes part in. */
	@Query("""
			select a.bookingReference from ExpenseApproval a
			where a.groupId = :groupId and array_contains(a.people, :person)""")
	List<UUID> findReferencesInvolving(@Param("groupId") UUID groupId, @Param("person") UUID person);

}

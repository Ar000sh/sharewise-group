package de.hsh.favs.sharewise.group.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Refuses a leave, a removal or an archive that settlement has not answered in time, so
 * nobody stays LEAVING while settlement is down. Each group has its own transaction.
 */
@Component
class MembershipChangeScheduler {

	private final MembershipChangeService changes;

	MembershipChangeScheduler(MembershipChangeService changes) {
		this.changes = changes;
	}

	@Scheduled(fixedDelayString = "${sharewise.membership-changes.deadline-check-interval:PT5S}")
	void refuseOverdueChanges() {
		changes.findGroupsWithOverdueChanges().forEach(changes::refuseOverdueChanges);
	}

}

package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.group.domain.UserId;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Keeps a member's balance flag as settlement's ledger reports it (R11). Transitional
 * (design 2027-01-01-move-group, D3): it goes with the flag when leaving, removing and
 * archiving ask settlement directly. A message older than the one applied last is ignored
 * ({@code Membership.updateBalanceStatus}).
 */
@Component
class MemberBalanceStatusChangedHandler implements MessageHandler {

	private final GroupService groups;

	MemberBalanceStatusChangedHandler(GroupService groups) {
		this.groups = groups;
	}

	@Override
	public String type() {
		return "settlement.member-balance-status-changed";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		groups.updateBalanceStatus(new GroupId(body.groupId()), new UserId(body.userId()), body.hasZeroBalance(),
				message.occurredAt());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId, UUID userId, boolean hasZeroBalance) {
	}

}

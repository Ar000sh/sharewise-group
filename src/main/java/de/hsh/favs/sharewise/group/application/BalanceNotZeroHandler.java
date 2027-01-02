package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * settlement's answer to {@code settlement.confirm-zero-balance} (messages.md): a balance
 * is not 0: the change is refused. The correlation id names the change.
 */
@Component
class BalanceNotZeroHandler implements MessageHandler {

	private final MembershipChangeService changes;

	BalanceNotZeroHandler(MembershipChangeService changes) {
		this.changes = changes;
	}

	@Override
	public String type() {
		return "group.balance-not-zero";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		changes.balanceNotZero(new GroupId(body.groupId()), UUID.fromString(message.correlationId()));
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId) {
	}

}

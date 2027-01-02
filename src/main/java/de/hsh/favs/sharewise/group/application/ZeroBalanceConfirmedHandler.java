package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * settlement's answer to {@code settlement.confirm-zero-balance} (messages.md): every
 * balance is 0: the change happens. The correlation id names the change.
 */
@Component
class ZeroBalanceConfirmedHandler implements MessageHandler {

	private final MembershipChangeService changes;

	ZeroBalanceConfirmedHandler(MembershipChangeService changes) {
		this.changes = changes;
	}

	@Override
	public String type() {
		return "group.zero-balance-confirmed";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		changes.confirmed(new GroupId(body.groupId()), UUID.fromString(message.correlationId()));
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId) {
	}

}

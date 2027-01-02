package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import org.springframework.stereotype.Component;

/**
 * Accepts settlement's transitional balance report and does nothing with it: leaving,
 * removing and archiving ask settlement directly now. It stays until settlement stops
 * sending the message; without a handler each one would end in the dead-letter queue
 * (design 2027-01-01-move-group, D3).
 */
@Component
class MemberBalanceStatusChangedHandler implements MessageHandler {

	@Override
	public String type() {
		return "settlement.member-balance-status-changed";
	}

	@Override
	public void handle(IncomingMessage message) {
	}

}

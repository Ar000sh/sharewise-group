package de.hsh.favs.sharewise.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Sends messages to the service the way another service does: through RabbitMQ, with the
 * body as JSON text exactly as messages.md of the sharewise repository describes it, and
 * waits until the service has processed them.
 */
public class Messages {

	private final RabbitTemplate rabbit;

	private final JdbcTemplate jdbc;

	public Messages(RabbitTemplate rabbit, JdbcTemplate jdbc) {
		this.rabbit = rabbit;
		this.jdbc = jdbc;
	}

	/** Sends an event that happened at {@code occurredAt} and waits for it. */
	public void event(String type, String json, Instant occurredAt) {
		send("sharewise.events", type, type, json, occurredAt, null);
	}

	/** Sends a command or a reply to group and waits for it. */
	public void command(String type, String json, String correlationId) {
		send("sharewise.commands", "group", type, json, Instant.now(), correlationId);
	}

	/** The one message of this type the service wrote with this correlation id. */
	public Map<String, Object> reply(String type, String correlationId) {
		return jdbc.queryForMap(
				"SELECT exchange, routing_key, payload::text AS payload FROM outbox WHERE type = ? AND correlation_id = ?",
				type, correlationId);
	}

	private void send(String exchange, String routingKey, String type, String json, Instant occurredAt,
			String correlationId) {
		UUID id = UUID.randomUUID();
		var message = MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
			.setContentType(MessageProperties.CONTENT_TYPE_JSON)
			.setHeader("message-id", id.toString())
			.setHeader("message-type", type)
			.setHeader("message-version", 1)
			.setHeader("occurred-at", occurredAt.toString());
		if (correlationId != null) {
			message.setHeader("correlation-id", correlationId);
		}
		rabbit.send(exchange, routingKey, message.build());
		await().atMost(Duration.ofSeconds(15))
			.untilAsserted(
					() -> assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE message_id = ?",
							Integer.class, id))
						.isEqualTo(1));
	}

}

package de.hsh.favs.sharewise.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.group.AccountFixture;
import de.hsh.favs.sharewise.group.Messages;
import de.hsh.favs.sharewise.group.MutableClock;
import de.hsh.favs.sharewise.group.OutboxMessages;
import de.hsh.favs.sharewise.group.ServiceIntegrationTest;
import de.hsh.favs.sharewise.group.SettlementAnswers;
import de.hsh.favs.sharewise.group.web.GroupRequests;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.messaging.MessagingProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The saga with settlement, through the broker with the bodies of messages.md: the
 * question, the three answers, no answer at all, and the approval list.
 */
@ServiceIntegrationTest
class MembershipChangeTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RabbitTemplate rabbit;

	@Autowired
	MutableClock clock;

	@Autowired
	List<MessageHandler> handlers;

	@Autowired
	MessagingProperties messaging;

	Messages messages;

	OutboxMessages outbox;

	SettlementAnswers settlement;

	GroupRequests groups;

	AccountFixture alice = AccountFixture.signUp("Alice");

	AccountFixture bob = AccountFixture.signUp("Bob");

	AccountFixture carol = AccountFixture.signUp("Carol");

	UUID group;

	@BeforeEach
	void setUp() throws Exception {
		clock.reset();
		messages = new Messages(rabbit, jdbc);
		outbox = new OutboxMessages(jdbc, json);
		settlement = new SettlementAnswers(messages, jdbc);
		groups = new GroupRequests(mvc, json);
		group = groups.groupWith(alice, "Mallorca 2027", bob, carol);
	}

	@AfterEach
	void tearDown() {
		clock.reset();
	}

	@Test
	void leavingAsksSettlementAboutThePersonAndTheirOpenBookingsOnly() throws Exception {
		// given one expense Bob takes part in, one he paid, and one without him
		UUID shared = approve(alice, alice, bob);
		UUID paid = approve(bob, carol);
		approve(alice, alice, carol);

		// when
		groups.leave(group, bob)
			.andExpect(status().isAccepted())
			.andExpect(content -> assertThat(content.getResponse().getContentAsString()).isEmpty());

		// then
		JsonNode question = outbox.only("settlement.confirm-zero-balance", group, "groupId", "members",
				"bookingReferences");
		assertThat(strings(question.get("members"))).containsExactly(bob.idString());
		assertThat(strings(question.get("bookingReferences"))).containsExactlyInAnyOrder(shared.toString(),
				paid.toString());
		assertThat(jdbc.queryForMap("SELECT exchange, routing_key FROM outbox WHERE correlation_id = ?",
				settlement.lastQuestion(group)))
			.containsEntry("exchange", "sharewise.commands")
			.containsEntry("routing_key", "settlement");
		assertThat(outbox.of("group.member-left", group)).isEmpty();
	}

	@Test
	void whoIsLeavingStillSeesTheGroupButCountsAsInactiveInAnExpenseCheck() throws Exception {
		// when
		groups.leave(group, bob).andExpect(status().isAccepted());

		// then
		groups.detail(group, bob)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberCount").value(3))
			.andExpect(jsonPath("$.members[?(@.userId=='" + bob.idString() + "')].status").value("LEAVING"));
		groups.list(bob).andExpect(jsonPath("$[0].id").value(group.toString()));
		UUID late = approve(alice, alice, bob);
		JsonNode facts = json.readTree((String) messages.reply("expense.group-facts", late.toString()).get("payload"));
		assertThat(strings(facts.get("activeMembers"))).containsExactly(alice.idString());
		groups.leave(group, bob)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MEMBERSHIP_CHANGE_PENDING"));
	}

	@Test
	void aBalanceThatIsNotZeroRefusesTheLeaveAndTellsWhoAsked() throws Exception {
		// given
		approve(alice, alice, bob);
		groups.leave(group, bob).andExpect(status().isAccepted());

		// when
		settlement.saysNotZero(group, bob);

		// then
		isRefused(bob, "LEAVE", "BALANCE_NOT_ZERO");
		assertThat(statusOf(bob)).isEqualTo("ACTIVE");
		assertThat(approvals()).as("settlement has booked what it was asked about").isEmpty();
	}

	@Test
	void notYetRefusesTheRemovalAndKeepsOnlyWhatIsNotBooked() throws Exception {
		// given
		UUID booked = approve(alice, alice, bob);
		UUID onItsWay = approve(alice, alice, bob);
		groups.remove(group, alice, bob).andExpect(status().isAccepted());

		// when settlement also waits for a payment, which is no booking of expense
		settlement.saysNotYet(group, onItsWay, UUID.randomUUID());

		// then
		isRefused(alice, "REMOVE", "TRY_AGAIN");
		assertThat(approvals()).containsExactly(onItsWay).doesNotContain(booked);
	}

	@Test
	void anArchiveAsksAboutEverybodyAndBlocksReopeningUntilItIsAnswered() throws Exception {
		// given
		UUID booking = approve(alice, bob, carol);
		groups.close(group, alice).andExpect(status().isOk());

		// when
		groups.archive(group, alice).andExpect(status().isAccepted());

		// then
		JsonNode question = outbox.only("settlement.confirm-zero-balance", group, "groupId", "members",
				"bookingReferences");
		assertThat(strings(question.get("members"))).containsExactlyInAnyOrder(alice.idString(), bob.idString(),
				carol.idString());
		assertThat(strings(question.get("bookingReferences"))).containsExactly(booking.toString());
		groups.detail(group, alice)
			.andExpect(jsonPath("$.archiving").value(true))
			.andExpect(jsonPath("$.status").value("CLOSED_FOR_SETTLEMENT"));
		groups.reopen(group, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MEMBERSHIP_CHANGE_PENDING"));
		settlement.confirms(group);
		groups.detail(group, alice)
			.andExpect(jsonPath("$.archiving").value(false))
			.andExpect(jsonPath("$.status").value("ARCHIVED"));
	}

	@Test
	void withoutAnAnswerTheChangeIsRefusedAfterThirtySecondsAndALateAnswerIsIgnored() throws Exception {
		// given
		groups.leave(group, bob).andExpect(status().isAccepted());
		String question = settlement.lastQuestion(group);

		// when
		clock.advance(Duration.ofSeconds(31));

		// then the deadline job ends it
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(statusOf(bob)).isEqualTo("ACTIVE"));
		isRefused(bob, "LEAVE", "TRY_AGAIN");
		settlement.confirms(group, question);
		assertThat(statusOf(bob)).isEqualTo("ACTIVE");
		assertThat(outbox.of("group.member-left", group)).isEmpty();
	}

	@Test
	void anOldAnswerDoesNotEndTheNextAttempt() throws Exception {
		// given a first attempt that was refused, and a second one
		groups.leave(group, bob).andExpect(status().isAccepted());
		String first = settlement.lastQuestion(group);
		settlement.saysNotZero(group, bob);
		groups.leave(group, bob).andExpect(status().isAccepted());

		// when
		settlement.confirms(group, first);

		// then
		assertThat(statusOf(bob)).isEqualTo("LEAVING");
	}

	@Test
	void aRejectedExpenseLeavesTheApprovalList() throws Exception {
		// given
		UUID booking = approve(alice, alice, bob);

		// when
		reject(booking);

		// then
		assertThat(approvals()).isEmpty();
	}

	@Test
	void aCheckThatArrivesAfterItsRejectionIsAnsweredButNotApproved() throws Exception {
		// given expense gave up waiting before the check arrived here
		UUID booking = UUID.randomUUID();
		reject(booking);

		// when
		check(booking, alice, alice, bob);

		// then
		assertThat(messages.reply("expense.group-facts", booking.toString())).isNotEmpty();
		assertThat(approvals()).isEmpty();
	}

	@Test
	void everyReceivedEventHasOneHandlerAndTheCommandsNeedNoEntry() {
		// a type in consumes without a handler fills the dead-letter queue, a handler
		// whose event is missing there is never called; commands need no entry
		assertThat(handlers).extracting(MessageHandler::type)
			.containsExactlyInAnyOrderElementsOf(Stream
				.concat(messaging.consumes().stream(), Stream.of("group.check-expense", "group.check-payment",
						"group.zero-balance-confirmed", "group.balance-not-zero", "group.not-yet"))
				.toList());
	}

	/** Lets group answer the check of an expense, and returns its booking reference. */
	private UUID approve(AccountFixture paidBy, AccountFixture... participants) {
		UUID booking = UUID.randomUUID();
		check(booking, paidBy, participants);
		return booking;
	}

	private void check(UUID booking, AccountFixture paidBy, AccountFixture... participants) {
		messages.command("group.check-expense",
				"""
						{"groupId": "%s", "bookingReference": "%s", "change": "RECORD", "actor": "%s", "paidBy": "%s", "participants": [%s]}"""
					.formatted(group, booking, alice.id(), paidBy.id(),
							Stream.of(participants).map(p -> "\"" + p.id() + "\"").collect(Collectors.joining(", "))),
				booking.toString());
	}

	private void reject(UUID booking) {
		messages.event("expense.rejected",
				"""
						{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "title": "Dinner", "bookingReference": "%s", "change": "RECORD", "actor": "%s", "reason": "CHECK_TIMED_OUT"}"""
					.formatted(booking, group, booking, alice.id()),
				Instant.now());
	}

	private void isRefused(AccountFixture whoAsked, String change, String reason) {
		JsonNode refused = outbox.only("group.membership-change-refused", group, "groupId", "groupName", "userId",
				"change", "reason");
		assertThat(refused.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(refused.get("userId").asString()).isEqualTo(whoAsked.idString());
		assertThat(refused.get("change").asString()).isEqualTo(change);
		assertThat(refused.get("reason").asString()).isEqualTo(reason);
	}

	private List<UUID> approvals() {
		return jdbc.queryForList("SELECT booking_reference FROM expense_approvals WHERE group_id = ?", UUID.class,
				group);
	}

	private String statusOf(AccountFixture person) {
		return jdbc.queryForObject("SELECT status FROM memberships WHERE group_id = ? AND user_id = ?", String.class,
				group, person.id());
	}

	private static List<String> strings(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

}

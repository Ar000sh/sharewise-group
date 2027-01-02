package de.hsh.favs.sharewise.group.web;

import de.hsh.favs.sharewise.group.Messages;
import de.hsh.favs.sharewise.group.ServiceIntegrationTest;
import de.hsh.favs.sharewise.group.SettlementAnswers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.group.AccountFixture;
import de.hsh.favs.sharewise.group.OutboxMessages;
import de.hsh.favs.sharewise.group.domain.GroupId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** API contract of the group endpoints through the whole stack down to Postgres. */
@ServiceIntegrationTest
class GroupControllerTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RabbitTemplate rabbit;

	OutboxMessages outbox;

	SettlementAnswers settlement;

	@Autowired
	JsonMapper json;

	GroupRequests groups;

	AccountFixture alice;

	AccountFixture bob;

	AccountFixture carol;

	@BeforeEach
	void setUp() throws Exception {
		alice = AccountFixture.signUp("Alice");
		bob = AccountFixture.signUp("Bob");
		carol = AccountFixture.signUp("Carol");
		groups = new GroupRequests(mvc, json);
		outbox = new OutboxMessages(jdbc, json);
		settlement = new SettlementAnswers(new Messages(rabbit, jdbc), jdbc);
	}

	@Test
	void postCreatesTheGroupWithTheCallerAsAdminAndPublishesBothEvents() throws Exception {
		// when
		String body = groups.body(groups.create(alice, "Mallorca 2027")
			.andExpect(status().isCreated())
			.andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
			.andExpect(jsonPath("$.name").value("Mallorca 2027"))
			.andExpect(jsonPath("$.status").value("OPEN"))
			.andExpect(jsonPath("$.memberCount").value(1)));

		// then
		GroupId id = new GroupId(UUID.fromString(json.readTree(body).get("id").asString()));
		assertThat(outbox.of("group.created", id.value())).singleElement()
			.satisfies(e -> assertThat(e.get("creator").asString()).isEqualTo(alice.idString()));
		assertThat(outbox.of("group.member-joined", id.value())).singleElement().satisfies(e -> {
			assertThat(e.get("userId").asString()).isEqualTo(alice.idString());
			assertThat(e.get("role").asString()).isEqualTo("ADMIN");
			assertThat(e.get("invitedBy").isNull()).isTrue();
		});
		groups.detail(id.value(), alice)
			.andExpect(jsonPath("$.members[0].userId").value(alice.idString()))
			.andExpect(jsonPath("$.members[0].role").value("ADMIN"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "{not json" })
	void postWithBlankNameOrBrokenJsonIs400(String name) throws Exception {
		// "{not json" is sent as the raw body, the others as the name
		var request = post("/groups").header("Authorization", alice.bearer()).contentType(APPLICATION_JSON);
		request = name.startsWith("{") ? request.content(name) : request.content("{\"name\":\"" + name + "\"}");

		mvc.perform(request)
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void postWithMissingNameOrNameOver100CharactersIs400() throws Exception {
		mvc.perform(post("/groups").header("Authorization", alice.bearer()).contentType(APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		groups.create(alice, "x".repeat(101)).andExpect(status().isBadRequest());
		groups.create(alice, "x".repeat(100)).andExpect(status().isCreated());
	}

	@Test
	void getListsOnlyTheGroupsTheCallerIsMemberOf() throws Exception {
		// given
		String joined = "Joined " + UUID.randomUUID();
		String foreign = "Foreign " + UUID.randomUUID();
		groups.groupWith(alice, joined, bob);
		groups.createGroup(carol, foreign);

		// when / then
		groups.list(bob)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.name=='" + joined + "')].memberCount").value(2))
			.andExpect(jsonPath("$[?(@.name=='" + foreign + "')]", hasSize(0)));
	}

	@Test
	void getDetailListsMembersWithRoles() throws Exception {
		// given
		UUID id = groups.groupWith(alice, "Trip", bob);

		// when / then
		groups.detail(id, bob)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberCount").value(2))
			.andExpect(jsonPath("$.members[?(@.userId=='" + alice.idString() + "')].role").value("ADMIN"))
			.andExpect(jsonPath("$.members[?(@.userId=='" + bob.idString() + "')].role").value("MEMBER"));
	}

	/**
	 * Exactly the fields of docs/api/openapi.yaml (sharewise repository). The modulith's
	 * MallorcaSliceTest checked this until the group module left it.
	 */
	@Test
	void responsesCarryExactlyTheFieldsOfTheContract() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Shape", bob);
		groups.leave(group, bob).andExpect(status().isAccepted());
		settlement.confirms(group);

		// when
		JsonNode created = json.readTree(groups.body(groups.create(alice, "Shape")));
		JsonNode detail = json.readTree(groups.body(groups.detail(group, alice)));
		JsonNode invitation = json.readTree(groups.body(groups.createInvitation(group, alice, carol.id())));
		JsonNode pending = json.readTree(groups.body(groups.pending(carol))).get(0);

		// then
		assertThat(created.propertyNames()).containsExactlyInAnyOrder("id", "name", "status", "memberCount");
		assertThat(detail.propertyNames()).containsExactlyInAnyOrder("id", "name", "status", "memberCount", "members",
				"formerMembers", "archiving");
		assertThat(detail.get("members").get(0).propertyNames()).containsExactlyInAnyOrder("userId", "role", "status");
		assertThat(detail.get("formerMembers").get(0).propertyNames()).containsExactlyInAnyOrder("userId", "role");
		assertThat(invitation.propertyNames()).containsExactlyInAnyOrder("invitationId", "inviteeId", "expiresAt");
		assertThat(pending.propertyNames()).containsExactlyInAnyOrder("invitationId", "group", "invitedBy", "role",
				"expiresAt");
		assertThat(pending.get("group").propertyNames()).containsExactlyInAnyOrder("id", "name");
	}

	@Test
	void getDetailAsNonMemberIs403() throws Exception {
		UUID id = groups.createGroup(alice, "Private");

		groups.detail(id, bob).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
	}

	@Test
	void getDetailOfAnUnknownGroupIs404() throws Exception {
		groups.detail(UUID.randomUUID(), alice)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_FOUND"));
	}

	@Test
	void promoteMakesTheMemberAnAdminAndPublishesMemberPromoted() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Promotion", bob);

		// when
		groups.promote(group, alice, bob)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.userId").value(bob.idString()))
			.andExpect(jsonPath("$.role").value("ADMIN"));

		// then
		groups.detail(group, bob)
			.andExpect(jsonPath("$.members[?(@.userId=='" + bob.idString() + "')].role").value("ADMIN"));
		assertThat(outbox.of("group.member-promoted", group)).singleElement().satisfies(e -> {
			assertThat(e.get("userId").asString()).isEqualTo(bob.idString());
			assertThat(e.get("promotedBy").asString()).isEqualTo(alice.idString());
		});
	}

	@Test
	void promoteAsAMemberWhoIsNotAdminIs403NotAnAdminAndChangesNothing() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Only admins promote", bob, carol);

		// when / then
		groups.promote(group, bob, carol)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_AN_ADMIN"));
		groups.detail(group, alice)
			.andExpect(jsonPath("$.members[?(@.userId=='" + carol.idString() + "')].role").value("MEMBER"));
		assertThat(outbox.of("group.member-promoted", group)).isEmpty();
	}

	@Test
	void afterLeavingMemberLeftIsPublishedAndTheGroupListsThePersonAsFormerMember() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Leave me", bob);

		// when
		groups.leave(group, bob).andExpect(status().isAccepted());
		settlement.confirms(group);

		// then Bob is no longer in the group, but its detail still names him (R13)
		groups.detail(group, alice)
			.andExpect(jsonPath("$.memberCount").value(1))
			.andExpect(jsonPath("$.members[*].userId").value(contains(alice.idString())))
			.andExpect(jsonPath("$.formerMembers[0].userId").value(bob.idString()));
		groups.detail(group, bob).andExpect(status().isForbidden());
		assertThat(outbox.of("group.member-left", group)).singleElement()
			.satisfies(e -> assertThat(e.get("userId").asString()).isEqualTo(bob.idString()));
	}

	@Test
	void theLastAdminLeavingIs409LastAdminAndNothingChanges() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Who stays in charge", bob);

		// when / then
		groups.leave(group, alice).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAST_ADMIN"));
		groups.detail(group, alice).andExpect(jsonPath("$.memberCount").value(2));
		assertThat(outbox.of("group.member-left", group)).isEmpty();
	}

	@Test
	void afterAnAdminRemovedAMemberMemberRemovedIsPublished() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Remove one", bob);

		// when
		groups.remove(group, alice, bob).andExpect(status().isAccepted());
		settlement.confirms(group);

		// then
		groups.detail(group, alice).andExpect(jsonPath("$.formerMembers[0].userId").value(bob.idString()));
		assertThat(outbox.of("group.member-removed", group)).singleElement().satisfies(e -> {
			assertThat(e.get("userId").asString()).isEqualTo(bob.idString());
			assertThat(e.get("removedBy").asString()).isEqualTo(alice.idString());
		});
	}

	@Test
	void removingAsAMemberWhoIsNotAdminIs403AndRemovingYourselfIs422() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Who may remove", bob, carol);

		// when / then
		groups.remove(group, bob, carol)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_AN_ADMIN"));
		groups.remove(group, alice, alice)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("CANNOT_REMOVE_YOURSELF"));
		groups.detail(group, alice).andExpect(jsonPath("$.memberCount").value(3));
		assertThat(outbox.of("group.member-removed", group)).isEmpty();
	}

	@Test
	void aRemovedPersonWhoIsInvitedAgainAndAcceptsIsAMemberAgain() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Come back", bob);
		groups.remove(group, alice, bob).andExpect(status().isAccepted());
		settlement.confirms(group);

		// when
		groups.accept(groups.invite(group, alice, bob), bob).andExpect(status().isOk());

		// then
		groups.detail(group, bob)
			.andExpect(jsonPath("$.memberCount").value(2))
			.andExpect(jsonPath("$.formerMembers").isEmpty());
	}

	@Test
	void closingIs200ClosedPublishesTheEventAndNobodyCanBeInvitedAnyMore() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Close me", bob);

		// when
		groups.close(group, alice)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CLOSED_FOR_SETTLEMENT"));

		// then
		groups.createInvitation(group, alice, carol.id())
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_OPEN"));
		assertThat(outbox.of("group.closed-for-settlement", group)).singleElement()
			.satisfies(e -> assertThat(e.get("closedBy").asString()).isEqualTo(alice.idString()));
	}

	@Test
	void closingAsAMemberWhoIsNotAdminIs403AndTheGroupStaysOpen() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Only admins close", bob);

		// when / then
		groups.close(group, bob).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_AN_ADMIN"));
		groups.detail(group, alice).andExpect(jsonPath("$.status").value("OPEN"));
	}

	@Test
	void reopeningAClosedGroupIs200OpenAndReopeningAnOpenOneIs409() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Reopen me", bob);
		groups.close(group, alice).andExpect(status().isOk());

		// when / then
		groups.reopen(group, alice).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
		groups.reopen(group, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_CLOSED"));
		assertThat(outbox.of("group.reopened", group)).hasSize(1);
	}

	@Test
	void afterArchivingAClosedGroupEveryChangeIs409GroupArchived() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Archive me", bob);
		groups.close(group, alice).andExpect(status().isOk());

		// when
		groups.archive(group, alice).andExpect(status().isAccepted());
		settlement.confirms(group);

		// then
		groups.reopen(group, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("GROUP_ARCHIVED"));
		groups.leave(group, bob).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GROUP_ARCHIVED"));
		assertThat(outbox.of("group.archived", group)).singleElement()
			.satisfies(e -> assertThat(e.get("archivedBy").asString()).isEqualTo(alice.idString()));
	}

	@Test
	void archivingAnOpenGroupIs409GroupNotClosed() throws Exception {
		// given
		UUID group = groups.createGroup(alice, "Still open");

		// when / then
		groups.archive(group, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_CLOSED"));
	}

	@Test
	void promoteAsANonMemberIs403NotAMember() throws Exception {
		UUID group = groups.createGroup(alice, "Closed circle");

		groups.promote(group, bob, alice)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
	}

	@Test
	void promoteSomebodyWhoIsNotInTheGroupIs404MemberNotFound() throws Exception {
		UUID group = groups.createGroup(alice, "Outsider");

		groups.promote(group, alice, bob)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
	}

	@Test
	void promoteAnAdminIs409AlreadyAdmin() throws Exception {
		UUID group = groups.groupWith(alice, "Twice", bob);
		groups.promote(group, alice, bob).andExpect(status().isOk());

		groups.promote(group, alice, bob)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_ADMIN"));
		groups.promote(group, alice, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_ADMIN"));
	}

	@Test
	void promoteInAnUnknownGroupIs404() throws Exception {
		groups.promote(UUID.randomUUID(), alice, bob)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_FOUND"));
	}

	@Test
	void getDetailWithAMalformedIdIs400() throws Exception {
		mvc.perform(get("/groups/not-a-uuid").header("Authorization", alice.bearer()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void everyGroupEndpointNeedsAKnownUser() throws Exception {
		mvc.perform(get("/groups"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		mvc.perform(post("/groups").contentType(APPLICATION_JSON).content("{\"name\":\"x\"}"))
			.andExpect(status().isUnauthorized());
		mvc.perform(get("/groups/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
	}

}

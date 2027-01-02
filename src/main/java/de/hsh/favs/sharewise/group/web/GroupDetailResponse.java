package de.hsh.favs.sharewise.group.web;

import de.hsh.favs.sharewise.group.api.GroupRole;
import de.hsh.favs.sharewise.group.api.GroupStatus;
import de.hsh.favs.sharewise.group.application.GroupService.GroupView;
import de.hsh.favs.sharewise.group.application.GroupService.MembershipView;
import de.hsh.favs.sharewise.group.domain.MembershipStatus;
import java.util.List;
import java.util.UUID;

record GroupDetailResponse(UUID id, String name, GroupStatus status, int memberCount, boolean archiving,
		List<MemberResponse> members, List<FormerMemberResponse> formerMembers) {

	/**
	 * One member as the API shows it; LEAVING while their leave or removal is checked.
	 */
	record MemberResponse(UUID userId, GroupRole role, MembershipStatus status) {

		static MemberResponse of(MembershipView membership) {
			return new MemberResponse(membership.userId().value(), membership.role(), membership.status());
		}

	}

	/** Somebody who left or was removed, with the role they had (R13). */
	record FormerMemberResponse(UUID userId, GroupRole role) {

	}

	static GroupDetailResponse of(GroupView group) {
		return new GroupDetailResponse(group.id().value(), group.name().value(), group.status(), group.memberCount(),
				group.archiving(), group.memberships().stream().map(MemberResponse::of).toList(),
				group.formerMemberships()
					.stream()
					.map(m -> new FormerMemberResponse(m.userId().value(), m.role()))
					.toList());
	}

}

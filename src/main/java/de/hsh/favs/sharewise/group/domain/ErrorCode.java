package de.hsh.favs.sharewise.group.domain;

/**
 * The stable error codes of the contract (docs/api/openapi.yaml of the sharewise
 * repository) that this service answers with, and their HTTP status.
 */
public enum ErrorCode {

	BAD_REQUEST(400), NOT_A_MEMBER(403), NOT_AN_ADMIN(403), GROUP_NOT_FOUND(404), INVITATION_NOT_FOUND(404),
	MEMBER_NOT_FOUND(404), ALREADY_MEMBER(409), ALREADY_INVITED(409), ALREADY_ADMIN(409),
	MEMBERSHIP_CHANGE_PENDING(409), LAST_ADMIN(409), GROUP_NOT_CLOSED(409), GROUP_ARCHIVED(409),
	INVITATION_EXPIRED(410), GROUP_NOT_OPEN(422), CANNOT_REMOVE_YOURSELF(422), CANNOT_REMOVE_ADMIN(422);

	private final int status;

	ErrorCode(int status) {
		this.status = status;
	}

	public int status() {
		return status;
	}

}

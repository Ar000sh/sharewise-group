package de.hsh.favs.sharewise.group.api;

/**
 * Why a leave, a removal or an archive did not happen: a balance is not 0, or something
 * is still on its way and trying again later may work.
 */
public enum RefusalReason {

	BALANCE_NOT_ZERO, TRY_AGAIN

}

package org.lucoenergia.conluz.domain.admin.supply.status;

/**
 * The effective date of a status change, or of its correction, is after today in the community's time zone (SUP-014).
 */
public class SupplyStatusDateInFutureException extends RuntimeException {
}

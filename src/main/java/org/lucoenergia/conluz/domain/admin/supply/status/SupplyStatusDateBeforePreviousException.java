package org.lucoenergia.conluz.domain.admin.supply.status;

/**
 * The effective date of a status change, or of its correction, is before the effective date of the supply's previous change (SUP-014).
 */
public class SupplyStatusDateBeforePreviousException extends RuntimeException {
}

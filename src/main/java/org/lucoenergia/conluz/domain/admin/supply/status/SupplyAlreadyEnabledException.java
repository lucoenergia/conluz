package org.lucoenergia.conluz.domain.admin.supply.status;

/**
 * The supply is already enabled, so enabling it again would be ambiguous (SUP-013).
 */
public class SupplyAlreadyEnabledException extends RuntimeException {
}

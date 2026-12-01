package org.lucoenergia.conluz.domain.admin.supply.status;

/**
 * The supply is already disabled, so disabling it again would be ambiguous (SUP-013).
 */
public class SupplyAlreadyDisabledException extends RuntimeException {
}

package org.lucoenergia.conluz.domain.admin.supply.status;

/**
 * Records a status change of a supply (SUP-013). Changes are deleted only with their supply.
 */
public interface CreateSupplyStatusChangeRepository {

    SupplyStatusChange create(SupplyStatusChange change);
}

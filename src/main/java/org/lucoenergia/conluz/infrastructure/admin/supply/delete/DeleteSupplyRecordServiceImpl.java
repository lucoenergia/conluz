package org.lucoenergia.conluz.infrastructure.admin.supply.delete;

import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRecordService;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyHasPartitionCoefficientsException;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyHasPlantsException;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.GetSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@Service
public class DeleteSupplyRecordServiceImpl implements DeleteSupplyRecordService {

    private final DeleteSupplyRepository repository;
    private final LockSupplyRepository lockSupplyRepository;
    private final GetPlantRepository getPlantRepository;
    private final GetSupplyPartitionCoefficientRepository getSupplyPartitionCoefficientRepository;
    private final GetSupplyRepository getSupplyRepository;

    public DeleteSupplyRecordServiceImpl(DeleteSupplyRepository repository,
                                   LockSupplyRepository lockSupplyRepository,
                                   GetPlantRepository getPlantRepository,
                                   GetSupplyPartitionCoefficientRepository getSupplyPartitionCoefficientRepository,
                                   GetSupplyRepository getSupplyRepository) {
        this.repository = repository;
        this.lockSupplyRepository = lockSupplyRepository;
        this.getPlantRepository = getPlantRepository;
        this.getSupplyPartitionCoefficientRepository = getSupplyPartitionCoefficientRepository;
        this.getSupplyRepository = getSupplyRepository;
    }

    /**
     * The supply row is locked first, exclusively: a plant or coefficient being inserted for it is waited for and
     * then seen by the checks, so the deletion is refused rather than failing on a foreign key. The series keys are
     * read under the lock, so they are the ones of the row that is deleted.
     */
    @Override
    public SupplySeriesKeys delete(SupplyId id) {
        if (!lockSupplyRepository.lock(id)) {
            throw new SupplyNotFoundException(id);
        }
        if (getPlantRepository.existsBySupply(id)) {
            throw new SupplyHasPlantsException(id);
        }
        if (getSupplyPartitionCoefficientRepository.existsBySupply(id)) {
            throw new SupplyHasPartitionCoefficientsException(id);
        }
        Supply supply = getSupplyRepository.findById(id).orElseThrow(() -> new SupplyNotFoundException(id));
        String prefix = supply.getShelly() == null ? null : supply.getShelly().getMqttPrefix();
        repository.delete(id);
        return new SupplySeriesKeys(id, supply.getCode(), prefix);
    }
}

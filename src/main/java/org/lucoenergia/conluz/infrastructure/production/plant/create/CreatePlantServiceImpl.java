package org.lucoenergia.conluz.infrastructure.production.plant.create;


import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.SupplyDisabledException;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantService;
import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

@Transactional
@Service
public class CreatePlantServiceImpl implements CreatePlantService {

    private final CreatePlantRepository repository;
    private final GetSupplyRepository getSupplyRepository;
    private final LockSupplyRepository lockSupplyRepository;
    private final GetSupplyStatusChangeRepository getStatusChangeRepository;

    public CreatePlantServiceImpl(CreatePlantRepository repository, GetSupplyRepository getSupplyRepository,
                                  LockSupplyRepository lockSupplyRepository,
                                  GetSupplyStatusChangeRepository getStatusChangeRepository) {
        this.repository = repository;
        this.getSupplyRepository = getSupplyRepository;
        this.lockSupplyRepository = lockSupplyRepository;
        this.getStatusChangeRepository = getStatusChangeRepository;
    }

    /**
     * The CIL is normalised before anything is read (PLT-004). The supply is locked against deletion before the plant
     * is written (SUP-001): a deletion in progress is waited for, and then the supply is not found, instead of the
     * plant failing on its foreign key. The lock also waits for a status action on the supply (SUP-021), so the
     * supply's status is read after it, and a supply disabled today is refused (PLT-006).
     */
    public Plant create(Plant plant, SupplyId id) {
        plant.normaliseCil();
        return createLocked(plant, id, () -> new SupplyNotFoundException(id));
    }

    public Plant create(Plant plant, SupplyCode code) {
        plant.normaliseCil();
        Optional<Supply> supply = getSupplyRepository.findByCode(code);
        if (supply.isEmpty()) {
            throw new SupplyNotFoundException(code);
        }
        return createLocked(plant, SupplyId.of(supply.get().getId()), () -> new SupplyNotFoundException(code));
    }

    private Plant createLocked(Plant plant, SupplyId id, Supplier<SupplyNotFoundException> notFound) {
        if (!lockSupplyRepository.lockAsReferenced(id)) {
            throw notFound.get();
        }
        SupplyStatusHistory history = getStatusChangeRepository.findHistories(Set.of(id)).get(id);
        if (history == null) {
            throw notFound.get();
        }
        if (!history.enabled()) {
            throw new SupplyDisabledException(id);
        }
        plant.initializeUuid();
        return repository.create(plant, id);
    }
}

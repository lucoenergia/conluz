package org.lucoenergia.conluz.infrastructure.production.plant.update;


import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantNotFoundException;
import org.lucoenergia.conluz.domain.production.plant.SupplyDisabledException;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.production.plant.update.UpdatePlantRepository;
import org.lucoenergia.conluz.domain.production.plant.update.UpdatePlantService;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Transactional
@Service
public class UpdatePlantServiceImpl implements UpdatePlantService {

    private final UpdatePlantRepository repository;
    private final GetPlantRepository getPlantRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final LockSupplyRepository lockSupplyRepository;
    private final GetSupplyStatusChangeRepository getStatusChangeRepository;

    public UpdatePlantServiceImpl(UpdatePlantRepository repository, GetPlantRepository getPlantRepository,
                                  GetSupplyRepository getSupplyRepository, LockSupplyRepository lockSupplyRepository,
                                  GetSupplyStatusChangeRepository getStatusChangeRepository) {
        this.repository = repository;
        this.getPlantRepository = getPlantRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.lockSupplyRepository = lockSupplyRepository;
        this.getStatusChangeRepository = getStatusChangeRepository;
    }

    /**
     * A plant moved to another supply locks that supply against deletion before it is written (SUP-001): a deletion
     * in progress is waited for, and then the supply is not found, instead of the plant failing on its foreign key.
     * The plant is checked first, as the update checks it before the supply. The CIL is normalised before anything
     * is read (PLT-004). The lock also waits for a status action on the supply (SUP-021), so the supply's status is
     * read after it, and a supply disabled today is refused (PLT-006).
     */
    public Plant update(Plant plant) {
        plant.normaliseCil();
        PlantId plantId = PlantId.of(plant.getId());
        Plant current = getPlantRepository.findById(plantId).orElseThrow(() -> new PlantNotFoundException(plantId));
        String supplyCode = plant.getSupply().getCode();
        if (!current.getSupply().getCode().equals(supplyCode)) {
            Supply supply = getSupplyRepository.findByCode(SupplyCode.of(supplyCode))
                    .orElseThrow(() -> new SupplyNotFoundException(SupplyCode.of(supplyCode)));
            SupplyId supplyId = SupplyId.of(supply.getId());
            if (!lockSupplyRepository.lockAsReferenced(supplyId)) {
                throw new SupplyNotFoundException(SupplyCode.of(supplyCode));
            }
            // Read after the lock, never from the supply loaded before it
            SupplyStatusHistory history = getStatusChangeRepository.findHistories(Set.of(supplyId)).get(supplyId);
            if (history == null) {
                throw new SupplyNotFoundException(SupplyCode.of(supplyCode));
            }
            if (!history.enabled()) {
                throw new SupplyDisabledException(supplyId);
            }
        }
        return repository.update(plant);
    }
}

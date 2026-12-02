package org.lucoenergia.conluz.infrastructure.shared;

import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.production.huawei.config.DeleteHuaweiConfigRepository;
import org.lucoenergia.conluz.domain.production.plant.delete.DeletePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.delete.DeleteSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.UUID;

/**
 * Deletes what a test committed in communities of its own: their sharing agreements (with their coefficients and
 * files), plants, supplies and Datadis configuration, in foreign-key order, through the domain delete ports. The
 * communities, their members and the members' accounts are left in place, as AGENTS.md allows.
 *
 * <p>Meant for the {@code @AfterEach} of a test that is not {@code @Transactional}; {@link CommittedDataGuard} fails a
 * class that leaves any of these rows behind. Never pass the default community: other tests' rows live there.</p>
 */
@Profile("test")
@Component
public class CommunityTestDataCleanup {

    private final JdbcTemplate jdbcTemplate;
    private final DeleteSharingAgreementRepository deleteSharingAgreementRepository;
    private final DeleteHuaweiConfigRepository deleteHuaweiConfigRepository;
    private final DeletePlantRepository deletePlantRepository;
    private final DeleteSupplyRepository deleteSupplyRepository;

    public CommunityTestDataCleanup(JdbcTemplate jdbcTemplate,
                                    DeleteSharingAgreementRepository deleteSharingAgreementRepository,
                                    DeleteHuaweiConfigRepository deleteHuaweiConfigRepository,
                                    DeletePlantRepository deletePlantRepository,
                                    DeleteSupplyRepository deleteSupplyRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.deleteSharingAgreementRepository = deleteSharingAgreementRepository;
        this.deleteHuaweiConfigRepository = deleteHuaweiConfigRepository;
        this.deletePlantRepository = deletePlantRepository;
        this.deleteSupplyRepository = deleteSupplyRepository;
    }

    public void deleteWhatTheyHold(Collection<UUID> communityIds) {
        communityIds.forEach(this::deleteWhatItHolds);
    }

    /**
     * The ids are read with SQL: no port lists a community's agreements, plants and supplies regardless of their
     * status, which is what a cleanup needs.
     */
    public void deleteWhatItHolds(UUID communityId) {
        if (CommunityMother.DEFAULT_COMMUNITY_ID.equals(communityId)) {
            throw new IllegalArgumentException("The default community holds other tests' rows");
        }
        jdbcTemplate.query("SELECT a.plant_id, a.id FROM sharing_agreement a JOIN plants p ON p.id = a.plant_id "
                        + "JOIN supplies s ON s.id = p.supply_id WHERE s.community_id = ?",
                row -> {
                    deleteSharingAgreementRepository.delete(row.getObject(1, UUID.class), row.getObject(2, UUID.class));
                }, communityId);
        jdbcTemplate.queryForList("SELECT p.id FROM plants p JOIN supplies s ON s.id = p.supply_id "
                        + "WHERE s.community_id = ?", UUID.class, communityId)
                .forEach(plant -> {
                    deleteHuaweiConfigRepository.deleteByPlant(PlantId.of(plant));
                    deletePlantRepository.delete(PlantId.of(plant));
                });
        jdbcTemplate.queryForList("SELECT id FROM supplies WHERE community_id = ?", UUID.class, communityId)
                .forEach(supply -> deleteSupplyRepository.delete(SupplyId.of(supply)));
        // No port deletes a Datadis configuration: production only enables or disables it
        jdbcTemplate.update("DELETE FROM datadis_config WHERE community_id = ?", communityId);
    }
}

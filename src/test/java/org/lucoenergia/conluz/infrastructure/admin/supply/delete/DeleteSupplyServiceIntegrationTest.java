package org.lucoenergia.conluz.infrastructure.admin.supply.delete;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge.SupplyTimeSeriesInfluxFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

/**
 * The purge runs only after the deletion has committed (SUP-022). Not transactional: what the tests delete or keep
 * must be committed to be seen, and every test removes what it created.
 */
class DeleteSupplyServiceIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private DeleteSupplyService deleteSupplyService;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyService createSupplyService;
    @Autowired
    private GetSupplyRepository getSupplyRepository;
    @Autowired
    private SupplyTimeSeriesInfluxFixture series;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<Supply> supplies = new ArrayList<>();

    @AfterEach
    void removeWhatTheTestCommitted() {
        reset(deleteSupplyRepositorySpy);
        supplies.forEach(supply -> deleteSupplyRepositorySpy.delete(SupplyId.of(supply.getId())));
        series.clearAll();
    }

    @Test
    @DisplayName("SUP-022 a deletion whose transaction rolls back after the supply row was deleted purges nothing")
    void aDeletionRolledBackAfterTheRowWasDeletedPurgesNothing() {
        Supply supply = newSupplyWithSeries();
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("The deletion's transaction fails after the row was deleted");
        }).when(deleteSupplyRepositorySpy).delete(any());

        assertThrows(RuntimeException.class, () -> deleteSupplyService.delete(SupplyId.of(supply.getId())));

        assertTrue(getSupplyRepository.findById(SupplyId.of(supply.getId())).isPresent());
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-022 a deletion inside a surrounding transaction is refused before anything is deleted or "
            + "purged, since that transaction could still roll back")
    void aDeletionInsideASurroundingTransactionIsRefused() {
        Supply supply = newSupplyWithSeries();

        assertThrows(IllegalTransactionStateException.class, () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {
                    deleteSupplyService.delete(SupplyId.of(supply.getId()));
                    status.setRollbackOnly();
                }));

        assertTrue(getSupplyRepository.findById(SupplyId.of(supply.getId())).isPresent());
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-022 a deletion that commits purges the supply's series")
    void aCommittedDeletionPurges() {
        Supply supply = newSupplyWithSeries();
        supplies.remove(supply);

        deleteSupplyService.delete(SupplyId.of(supply.getId()));

        assertTrue(getSupplyRepository.findById(SupplyId.of(supply.getId())).isEmpty());
        series.datadisMeasurements().forEach(m -> assertTrue(!series.cupsValues(m).contains(supply.getCode()), m));
    }

    private Supply newSupplyWithSeries() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User owner = UserMother.randomUser();
        owner.enable();
        createUserRepository.create(owner);
        createMembershipRepository.create(community.getId(), owner.getId(), CommunityRole.COMMUNITY_MEMBER);
        Supply supply = createSupplyService.create(SupplyMother.random(owner).build(),
                UserPersonalId.of(owner.getPersonalId()), community.getId());
        supplies.add(supply);
        series.writeCupsEverywhere(supply.getCode());
        series.writePrefixEverywhere(supply.getShelly().getMqttPrefix());
        return supply;
    }

    private void assertEverySeriesRemains(Supply supply) {
        series.datadisMeasurements().forEach(m ->
                assertEquals(true, series.cupsValues(m).contains(supply.getCode()), m));
        series.shellyMeasurements().forEach(m ->
                assertEquals(true, series.prefixValues(m).contains(supply.getShelly().getMqttPrefix()), m));
    }
}

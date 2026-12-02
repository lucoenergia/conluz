package org.lucoenergia.conluz.infrastructure.admin.supply.delete;

import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRecordService;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.delete.MeasurementPurge;
import org.lucoenergia.conluz.domain.admin.supply.delete.PurgeSupplyTimeSeriesRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyDeletion;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeysInUse;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesPurge;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Runs outside any transaction ({@link Propagation#NEVER}): the deletion runs in the transaction of
 * {@link DeleteSupplyRecordService}, which has committed when it returns, so the purge never runs for a deletion that
 * could still roll back. A caller inside a transaction is refused before anything is deleted.
 */
@Transactional(propagation = Propagation.NEVER)
@Service
public class DeleteSupplyServiceImpl implements DeleteSupplyService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeleteSupplyServiceImpl.class);

    private final DeleteSupplyRecordService deleteSupplyRecordService;
    private final GetSupplyRepository getSupplyRepository;
    private final PurgeSupplyTimeSeriesRepository purgeSupplyTimeSeriesRepository;

    public DeleteSupplyServiceImpl(DeleteSupplyRecordService deleteSupplyRecordService,
                                   GetSupplyRepository getSupplyRepository,
                                   PurgeSupplyTimeSeriesRepository purgeSupplyTimeSeriesRepository) {
        this.deleteSupplyRecordService = deleteSupplyRecordService;
        this.getSupplyRepository = getSupplyRepository;
        this.purgeSupplyTimeSeriesRepository = purgeSupplyTimeSeriesRepository;
    }

    @Override
    public SupplyDeletion delete(SupplyId id) {
        SupplySeriesKeys keys = deleteSupplyRecordService.delete(id);
        return new SupplyDeletion(purge(keys));
    }

    /**
     * Never throws: the deletion has committed, and what could not be purged is reported instead. No log line carries
     * the CUPS or the prefix, nor an exception, whose message may quote them.
     */
    private SupplyTimeSeriesPurge purge(SupplySeriesKeys keys) {
        Set<SupplyTimeSeriesSource> due;
        try {
            due = dueSources(keys, getSupplyRepository.findSeriesKeysInUse(keys));
        } catch (RuntimeException e) {
            Set<SupplyTimeSeriesSource> unchecked = dueSources(keys, new SupplySeriesKeysInUse(false, false));
            LOGGER.error("Could not check which time series of deleted supply {} are still in use, so none was "
                    + "purged ({})", keys.supplyId().getId(), e.getClass().getSimpleName());
            return SupplyTimeSeriesPurge.of(unchecked, unchecked);
        }
        if (due.isEmpty()) {
            return SupplyTimeSeriesPurge.of(due, Set.of());
        }

        List<MeasurementPurge> purges;
        try {
            purges = purgeSupplyTimeSeriesRepository.purge(keys, due);
        } catch (RuntimeException e) {
            LOGGER.error("Could not purge the time series of deleted supply {} ({})", keys.supplyId().getId(),
                    e.getClass().getSimpleName());
            return SupplyTimeSeriesPurge.of(due, due);
        }
        Set<SupplyTimeSeriesSource> failed = EnumSet.noneOf(SupplyTimeSeriesSource.class);
        for (MeasurementPurge purge : purges) {
            if (purge.isFailed()) {
                LOGGER.error("Could not purge measurement {} of deleted supply {} ({})", purge.measurement(),
                        keys.supplyId().getId(), purge.failureType());
                failed.add(purge.source());
            }
        }
        return SupplyTimeSeriesPurge.of(due, failed);
    }

    private static Set<SupplyTimeSeriesSource> dueSources(SupplySeriesKeys keys, SupplySeriesKeysInUse inUse) {
        Set<SupplyTimeSeriesSource> due = EnumSet.noneOf(SupplyTimeSeriesSource.class);
        if (!inUse.cups()) {
            due.add(SupplyTimeSeriesSource.DATADIS_CONSUMPTION);
            due.add(SupplyTimeSeriesSource.DATADIS_PRODUCTION);
        }
        if (keys.hasPrefix() && !inUse.prefix()) {
            due.add(SupplyTimeSeriesSource.SHELLY);
        }
        return due;
    }
}

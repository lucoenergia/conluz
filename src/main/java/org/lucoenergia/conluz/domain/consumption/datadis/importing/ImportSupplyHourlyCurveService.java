package org.lucoenergia.conluz.domain.consumption.datadis.importing;

import org.lucoenergia.conluz.domain.shared.SupplyId;

/**
 * Imports a distributor's hourly curve file into a supply's hourly consumption (HCU-001), for hours Datadis does not
 * serve.
 */
public interface ImportSupplyHourlyCurveService {

    /**
     * Validates the whole file against {@code format} and stores nothing if any of it is invalid (HCU-002). Otherwise
     * stores every hour, and the production derived from it for a plant's own supply, then recomputes the monthly and
     * yearly pre-aggregates of every month and year the file touches (HCU-003). A failure to recompute them does not
     * fail the import (HCU-005).
     *
     * @throws HourlyCurveFileEmptyException         if the file holds no hour
     * @throws HourlyCurveFileHeaderInvalidException if the file's header is not the one of {@code format}
     * @throws HourlyCurveFileValidationException    if any row or day of the file is invalid
     * @throws HourlyCurveWriteException             if storing the hours failed part way
     */
    SupplyHourlyCurveImport importFile(SupplyId supplyId, HourlyCurveFileFormat format, byte[] content);
}

package org.lucoenergia.conluz.domain.consumption.datadis.importing;

import java.util.Map;
import java.util.Objects;

/**
 * One refused row or day of an hourly curve file. Carries only domain data: mapping it to a REST error is left to the
 * web layer. The parameters never carry the CUPS.
 *
 * @param line   the line of the file it refers to, 1-based, the header being line 1
 * @param params the parameters its code lists, {@code line} included, in invariant formatting
 */
public record HourlyCurveFileError(HourlyCurveFileErrorCode code, int line, Map<String, String> params) {

    public HourlyCurveFileError {
        Objects.requireNonNull(code);
        params = Map.copyOf(params);
    }
}

package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileError;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileErrorCode;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestErrorCode;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestErrorDetail;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Maps a domain {@link HourlyCurveFileError} to the typed {@link RestErrorDetail} contract. An explicit
 * {@link EnumMap} pairing, as {@code DistributorFileErrorMapper} does, so a drift between
 * {@link HourlyCurveFileErrorCode} and {@link RestErrorCode} fails to compile instead of failing at runtime.
 */
@Component
public class HourlyCurveFileErrorMapper {

    private static final Map<HourlyCurveFileErrorCode, RestErrorCode> CODES = new EnumMap<>(HourlyCurveFileErrorCode.class);
    private static final Map<HourlyCurveFileErrorCode, List<String>> PARAM_KEYS = new EnumMap<>(HourlyCurveFileErrorCode.class);
    private static final Map<HourlyCurveFileErrorCode, String> MESSAGE_KEYS = new EnumMap<>(HourlyCurveFileErrorCode.class);

    static {
        register(HourlyCurveFileErrorCode.ROW_MALFORMED, RestErrorCode.HOURLY_CURVE_FILE_ROW_MALFORMED,
                "error.hourly.curve.file.row.malformed", "line");
        register(HourlyCurveFileErrorCode.CUPS_MISMATCH, RestErrorCode.HOURLY_CURVE_FILE_CUPS_MISMATCH,
                "error.hourly.curve.file.cups.mismatch", "line");
        register(HourlyCurveFileErrorCode.DATE_INVALID, RestErrorCode.HOURLY_CURVE_FILE_DATE_INVALID,
                "error.hourly.curve.file.date.invalid", "line", "value");
        register(HourlyCurveFileErrorCode.HOUR_INVALID, RestErrorCode.HOURLY_CURVE_FILE_HOUR_INVALID,
                "error.hourly.curve.file.hour.invalid", "line", "value");
        register(HourlyCurveFileErrorCode.VALUE_INVALID, RestErrorCode.HOURLY_CURVE_FILE_VALUE_INVALID,
                "error.hourly.curve.file.value.invalid", "line", "column", "value");
        register(HourlyCurveFileErrorCode.OBTAIN_METHOD_INVALID, RestErrorCode.HOURLY_CURVE_FILE_OBTAIN_METHOD_INVALID,
                "error.hourly.curve.file.obtain.method.invalid", "line", "value");
        register(HourlyCurveFileErrorCode.DAY_HOURS_INVALID, RestErrorCode.HOURLY_CURVE_FILE_DAY_HOURS_INVALID,
                "error.hourly.curve.file.day.hours.invalid", "line", "date", "found", "expected");
        register(HourlyCurveFileErrorCode.DAY_NOT_ENDED, RestErrorCode.HOURLY_CURVE_FILE_DAY_NOT_ENDED,
                "error.hourly.curve.file.day.not.ended", "line", "date");
    }

    private static void register(HourlyCurveFileErrorCode code, RestErrorCode restErrorCode, String messageKey,
                                 String... paramKeys) {
        CODES.put(code, restErrorCode);
        MESSAGE_KEYS.put(code, messageKey);
        PARAM_KEYS.put(code, List.of(paramKeys));
    }

    private final MessageSource messageSource;

    public HourlyCurveFileErrorMapper(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    public RestErrorDetail toRestErrorDetail(HourlyCurveFileError error, Locale locale) {
        HourlyCurveFileErrorCode code = error.code();
        Object[] args = PARAM_KEYS.get(code).stream().map(key -> error.params().get(key)).toArray();

        String message = messageSource.getMessage(MESSAGE_KEYS.get(code), args, locale);

        return new RestErrorDetail(message, CODES.get(code), error.params());
    }
}

package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileEmptyException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileHeaderInvalidException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileValidationException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveWriteException;
import org.lucoenergia.conluz.infrastructure.shared.error.ErrorBuilder;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestError;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestErrorCode;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestErrorDetail;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Answers the refusals and failures of an hourly curve import. No response carries the CUPS, nor the detail of a
 * storage failure.
 */
@RestControllerAdvice
public class HourlyCurveImportExceptionHandler {

    /**
     * The header the {@code EDISTRIBUCION} format requires, as the refusal of another one names it.
     */
    private static final String EDISTRIBUCION_HEADER = "CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO";

    private final MessageSource messageSource;
    private final ErrorBuilder errorBuilder;
    private final HourlyCurveFileErrorMapper errorMapper;

    public HourlyCurveImportExceptionHandler(MessageSource messageSource, ErrorBuilder errorBuilder,
                                             HourlyCurveFileErrorMapper errorMapper) {
        this.messageSource = messageSource;
        this.errorBuilder = errorBuilder;
        this.errorMapper = errorMapper;
    }

    /**
     * One entry per listed row or day, under a summary that counts them all and says when only the first are listed.
     */
    @ExceptionHandler(HourlyCurveFileValidationException.class)
    public ResponseEntity<RestError> handleException(HourlyCurveFileValidationException e) {
        Locale locale = LocaleContextHolder.getLocale();
        List<RestErrorDetail> details = e.getErrors().stream()
                .map(error -> errorMapper.toRestErrorDetail(error, locale))
                .toList();
        String summary = e.getTotalErrors() > details.size()
                ? messageSource.getMessage("error.hourly.curve.file.invalid.truncated",
                        new Object[]{String.valueOf(e.getTotalErrors()), String.valueOf(details.size())}, locale)
                : messageSource.getMessage("error.hourly.curve.file.invalid",
                        new Object[]{String.valueOf(e.getTotalErrors())}, locale);
        return errorBuilder.build(summary, details, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(HourlyCurveFileEmptyException.class)
    public ResponseEntity<RestError> handleException(HourlyCurveFileEmptyException e) {
        String message = messageSource.getMessage("error.hourly.curve.file.empty", null,
                LocaleContextHolder.getLocale());
        return errorBuilder.build(message, RestErrorCode.HOURLY_CURVE_FILE_EMPTY, null, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(HourlyCurveFileHeaderInvalidException.class)
    public ResponseEntity<RestError> handleException(HourlyCurveFileHeaderInvalidException e) {
        String message = messageSource.getMessage("error.hourly.curve.file.header.invalid",
                new Object[]{EDISTRIBUCION_HEADER}, LocaleContextHolder.getLocale());
        return errorBuilder.build(message, RestErrorCode.HOURLY_CURVE_FILE_HEADER_INVALID,
                Map.of("format", e.getFormat().name()), HttpStatus.BAD_REQUEST);
    }

    /**
     * A 500: the file was valid, and storing it failed part way (HCU-AE-2). The message says storing it again is safe.
     * The failure itself was logged where it happened.
     */
    @ExceptionHandler(HourlyCurveWriteException.class)
    public ResponseEntity<RestError> handleException(HourlyCurveWriteException e) {
        String message = messageSource.getMessage("error.hourly.curve.write.failed", null,
                LocaleContextHolder.getLocale());
        return errorBuilder.build(message, RestErrorCode.HOURLY_CURVE_WRITE_FAILED, null,
                HttpStatus.INTERNAL_SERVER_ERROR);
    }
}

package org.lucoenergia.conluz.infrastructure.datadis;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.slf4j.event.Level;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How a line about one supply's consumption read from Datadis is logged (DHI-009).
 *
 * <p>A disabled supply keeps being synced (ADR-0007 §5), and once it has left its community its authorisation is
 * usually revoked: every read of it then fails or comes back empty, every night. Such a line is expected, so it is
 * logged at DEBUG, where it would otherwise hide the real failures of the enabled supplies. A line names the supply by
 * its id and its community, never by its CUPS.
 */
public final class DatadisSupplyLog {

    /** What stands for the supply's CUPS in text read from Datadis. */
    static final String REDACTED_CODE = "<cups>";

    private DatadisSupplyLog() {
    }

    /**
     * {@code level} for a supply enabled today, DEBUG for one disabled today.
     */
    public static Level level(Supply supply, Level level) {
        return Boolean.FALSE.equals(supply.getEnabled()) ? Level.DEBUG : level;
    }

    /**
     * The id of the supply's community, or null when it has none.
     */
    public static UUID communityId(Supply supply) {
        return supply.getCommunity() != null ? supply.getCommunity().getId() : null;
    }

    /**
     * {@code text} with every occurrence of the supply's CUPS replaced, whatever its case, so that text Datadis
     * wrote, such as the body of an error response, can be logged.
     */
    public static String withoutCode(Supply supply, String text) {
        if (text == null || supply.getCode() == null || supply.getCode().isEmpty()) {
            return text;
        }
        // Matched whatever its case: a CUPS is a code, and Datadis need not echo it as it was sent.
        return Pattern.compile(Pattern.quote(supply.getCode()), Pattern.CASE_INSENSITIVE).matcher(text)
                .replaceAll(Matcher.quoteReplacement(REDACTED_CODE));
    }
}

package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.time.LocalTime;
import java.util.regex.Pattern;

/**
 * The typed copy of the announced time (ADR-001): strict {@code HH:mm} only. The value as sent is
 * kept in the content whatever it is; nothing is trimmed or normalised.
 */
public final class AnnouncedTimes {

    private static final Pattern HH_MM = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

    private AnnouncedTimes() {
    }

    /**
     * Parses the announced time.
     *
     * @param announcedTime the value as sent, or {@code null}
     * @return the time for a strict {@code HH:mm} value, otherwise {@code null}
     */
    public static LocalTime parse(final String announcedTime) {
        return announcedTime != null && HH_MM.matcher(announcedTime).matches()
                ? LocalTime.parse(announcedTime)
                : null;
    }
}

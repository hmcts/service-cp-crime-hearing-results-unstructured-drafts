package uk.gov.hmcts.cp.unstructureddrafts.util;

import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.PreconditionRequiredException;

/**
 * The draft's entity tag: the draft version as a strong, quoted ETag, and the {@code If-Match}
 * value a save sends back (ADR-008, design 8.3).
 *
 * <p>{@code If-Match} is read as follows: blank is the same as missing (428); {@code "N"} or a
 * bare {@code N} of 1 to 9 ASCII digits is version N; anything else ({@code W/"N"}, {@code *}, a
 * list, letters, 10 or more digits) is a tag that never matches, so the save gets 409. A weak tag
 * cannot match because {@code If-Match} uses strong comparison (RFC 9110), and {@code *} would make
 * the save unconditional, which the API does not offer.</p>
 */
public final class EntityTags {

    /** A strong quoted tag or bare digits; at most 9 digits, so the value always fits an int. */
    private static final Pattern VERSION = Pattern.compile("\"([0-9]{1,9})\"|([0-9]{1,9})");

    private EntityTags() {
    }

    /**
     * Reads the version an {@code If-Match} value names.
     *
     * @param ifMatch the header value as received
     * @return the version, or empty for a value that never matches any version
     * @throws PreconditionRequiredException when the value is null or blank
     */
    public static OptionalInt parseIfMatch(final String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException();
        }
        final Matcher matcher = VERSION.matcher(ifMatch.trim());
        return matcher.matches() ? OptionalInt.of(versionOf(matcher)) : OptionalInt.empty();
    }

    private static int versionOf(final Matcher matcher) {
        final String quoted = matcher.group(1);
        return Integer.parseInt(quoted == null ? matcher.group(2) : quoted);
    }

    /**
     * Formats a draft version as the strong ETag the responses carry.
     *
     * @param version the draft version
     * @return the version in double quotes, for example {@code "3"}
     */
    public static String format(final int version) {
        return "\"" + version + "\"";
    }
}

package uk.gov.hmcts.cp.unstructureddrafts.util;

import java.util.List;

/**
 * List helpers shared by the mappers, validators and the hearing check: the hearing's answer, the
 * request and the stored content may all leave a list out.
 */
public final class Lists {

    private Lists() {
    }

    /**
     * The list, or an empty one when it is absent.
     *
     * @param list the list, or {@code null}
     * @param <T> the item type
     * @return the list itself, or an empty immutable list
     */
    public static <T> List<T> orEmpty(final List<T> list) {
        return list == null ? List.of() : list;
    }
}

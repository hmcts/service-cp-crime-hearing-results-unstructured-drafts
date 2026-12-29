package uk.gov.hmcts.cp.unstructureddrafts.controllers;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.SubmissionApi;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionState;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionService;
import uk.gov.hmcts.cp.unstructureddrafts.util.EntityTags;

/**
 * Serves the {@link SubmissionApi} operations of the API contract: the day's draft and submission (get, save,
 * discard changes, get by ID).
 *
 * <p>{@code getSubmission} (CRA-499) and {@code saveDraft} (CRA-501, CRA-502) are implemented; the operations not overridden yet answer with the
 * contract's default 501 Not Implemented once the authorisation filter admits them.</p>
 */
@RestController
public class SubmissionController implements SubmissionApi {

    private final SubmissionService submissionService;

    /**
     * Creates the controller.
     *
     * @param submissionService the operations
     */
    public SubmissionController(final SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    /**
     * Loads the day's state; the ETag is the draft version.
     */
    @Override
    public ResponseEntity<SubmissionState> getSubmission(final UUID cjscppuid, final UUID hearingId,
                                                         final LocalDate hearingDay, final String correlationId) {
        final SubmissionState state = submissionService.load(hearingId, hearingDay, cjscppuid);
        return ResponseEntity.ok().eTag(EntityTags.format(state.getDraft().getDraftVersion())).body(state);
    }

    /**
     * Saves the day's draft; the ETag is the new draft version. A missing {@code If-Match} is 428
     * before this runs (binding).
     */
    @Override
    public ResponseEntity<SubmissionState> saveDraft(final UUID cjscppuid, final String ifMatch, final UUID hearingId,
                                                     final LocalDate hearingDay, final DraftContent draftContent,
                                                     final String correlationId) {
        final SubmissionState state = submissionService.save(hearingId, hearingDay, cjscppuid, ifMatch, draftContent);
        return ResponseEntity.ok().eTag(EntityTags.format(state.getDraft().getDraftVersion())).body(state);
    }
}

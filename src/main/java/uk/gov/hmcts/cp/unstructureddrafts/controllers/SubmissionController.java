package uk.gov.hmcts.cp.unstructureddrafts.controllers;

import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.SubmissionApi;

/**
 * Serves the {@link SubmissionApi} operations of the API contract: the day's draft and submission (get, save, discard changes, get by ID).
 *
 * <p>Stub (CRA-475): no method is overridden yet, so every operation answers with the contract's
 * default 501 Not Implemented once the authorisation filter admits it.</p>
 */
@RestController
public class SubmissionController implements SubmissionApi {
}

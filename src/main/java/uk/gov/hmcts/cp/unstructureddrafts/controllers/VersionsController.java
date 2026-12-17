package uk.gov.hmcts.cp.unstructureddrafts.controllers;

import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.VersionsApi;

/**
 * Serves the {@link VersionsApi} operations of the API contract: submitted versions (submit, list, get one).
 *
 * <p>Stub (CRA-475): no method is overridden yet, so every operation answers with the contract's
 * default 501 Not Implemented once the authorisation filter admits it.</p>
 */
@RestController
public class VersionsController implements VersionsApi {
}

package uk.gov.hmcts.cp.unstructureddrafts.controllers.accesscontrol;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PermissionConstantsTest {

    @Test
    void accessToUdsPermissions_should_be_the_sdp_loaded_permission_as_usersgroups_json() {
        assertThat(PermissionConstants.accessToUdsPermissions())
                .containsExactly("{\"object\":\"results to admin (CPR)\",\"action\":\"Send\"}");
    }

}

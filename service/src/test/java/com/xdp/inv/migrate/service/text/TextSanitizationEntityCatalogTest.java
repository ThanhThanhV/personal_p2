package com.xdp.inv.migrate.service.text;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.EntityType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextSanitizationEntityCatalogTest {

    @Test
    void preservesLegacyBusinessValues() {
        assertThat(EntityType.lot.getValue()).isEqualTo("lot");
        assertThat(EntityType.lot.getTableName()).isEqualTo("lot_master");
        assertThat(EntityType.inv_request_header.getValue()).isEqualTo("wms_request_header");
    }
}

package com.xdp.inv.report.shift_handover;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRow;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class ShiftHandoverReportRowJsonTest {
    @Test
    void allCodeNameColumnsAndSourceReferenceRemainPresentWithGlobalNonNullPolicy() throws Exception {
        var mapper = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
        var row = ShiftHandoverReportRow.builder().refHeaderCode("AUD-1").build();
        var json = mapper.readTree(mapper.writeValueAsString(row));
        for (var kind : List.of("site", "warehouse", "item", "zone", "rack", "cell")) {
            for (var suffix : List.of("Code", "Name")) {
                var field = kind + suffix;
                assertThat(json.has(field)).as(field + " must remain a report column").isTrue();
                assertThat(json.get(field).isNull()).as(field + " must not invent missing master data").isTrue();
            }
        }
        assertThat(json.get("refHeaderCode").asText()).isEqualTo("AUD-1");
        row.setRefHeaderCode(null);
        var withoutReference = mapper.readTree(mapper.writeValueAsString(row));
        assertThat(withoutReference.has("refHeaderCode")).isTrue();
        assertThat(withoutReference.get("refHeaderCode").isNull()).isTrue();
    }
}

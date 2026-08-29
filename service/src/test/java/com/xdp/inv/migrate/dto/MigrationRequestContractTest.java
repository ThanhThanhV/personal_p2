package com.xdp.inv.migrate.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.gi.GiRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoAdjustRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.transfer.TransferRollbackRequest;
import com.xdp.inv.migrate.dto.transfer.TransferSyncRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationRequestContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void inheritedCommonFieldsKeepExistingJsonContract() throws Exception {
        GiRollbackRequest request = objectMapper.readValue("""
                {
                  "code": "GI-001",
                  "key": "vip.hieuboy",
                  "check": true,
                  "keepDocument": false
                }
                """, GiRollbackRequest.class);

        assertThat(request.getCode()).isEqualTo("GI-001");
        assertThat(request.getKey()).isEqualTo("vip.hieuboy");
        assertThat(request.getCheck()).isTrue();
        assertThat(request.getKeepDocument()).isFalse();
    }

    @Test
    void rollbackDefaultsRemainDomainSpecific() {
        assertThat(GiRollbackRequest.builder().build().getKeepDocument()).isTrue();
        assertThat(TransferRollbackRequest.builder().build().getKeepDocument()).isTrue();
        assertThat(GrPoRollbackRequest.builder().build().getKeepDocument()).isFalse();
    }

    @Test
    void listCodeAndKeyRemainTopLevelJsonFields() throws Exception {
        TransferRollbackRequest request = TransferRollbackRequest.builder()
                .codes(java.util.List.of("TRF-001"))
                .key("zimji")
                .build();

        String json = objectMapper.writeValueAsString(request);
        assertThat(json).contains("\"codes\":[\"TRF-001\"]");
        assertThat(json).contains("\"key\":\"zimji\"");
    }

    @Test
    void transferSyncKeepsCodesKeyAndDryRunContract() throws Exception {
        TransferSyncRequest request = objectMapper.readValue("""
                {
                  "codes": ["TRF-001", "TRF-002"],
                  "key": "zimji",
                  "check": true
                }
                """, TransferSyncRequest.class);

        assertThat(request.getCodes()).containsExactly("TRF-001", "TRF-002");
        assertThat(request.getKey()).isEqualTo("zimji");
        assertThat(request.getCheck()).isTrue();
        assertThat(TransferSyncRequest.builder().build().getCheck()).isFalse();
    }

    @Test
    void grPoAdjustDtoIsIndependentFromGrAdjustDto() throws Exception {
        GrPoAdjustRequest request = objectMapper.readValue("""
                {
                  "code": "GR-PO-001",
                  "key": "vip.hieuboy",
                  "items": [{
                    "transactionId": 10,
                    "sourceTransactionId": 20,
                    "itemId": 30,
                    "warehouseId": 40,
                    "newQuantity": 5,
                    "newUnitCost": 1200,
                    "delete": false
                  }]
                }
                """, GrPoAdjustRequest.class);

        assertThat(GrAdjustRequest.class.isAssignableFrom(GrPoAdjustRequest.class)).isFalse();
        assertThat(request.getCode()).isEqualTo("GR-PO-001");
        assertThat(request.getItems()).singleElement().satisfies(item -> {
            assertThat(item.getTransactionId()).isEqualTo(10L);
            assertThat(item.getSourceTransactionId()).isEqualTo(20L);
            assertThat(item.getNewQuantity()).isEqualByComparingTo("5");
        });
    }

    @Test
    void adjustmentDecimalFieldsPreserveJsonPrecisionWithoutDoubleConversion() throws Exception {
        GrPoAdjustRequest request = objectMapper.readValue("""
                {
                  "code": "GR-PO-PRECISION",
                  "key": "zimji",
                  "items": [{
                    "transactionId": 10,
                    "newQuantity": 12345678901234567890.123456789012345678,
                    "newUnitCost": 98765432109876543210.987654321098765432
                  }]
                }
                """, GrPoAdjustRequest.class);

        assertThat(request.getItems()).singleElement().satisfies(item -> {
            assertThat(item.getNewQuantity())
                    .isEqualByComparingTo("12345678901234567890.123456789012345678");
            assertThat(item.getNewUnitCost())
                    .isEqualByComparingTo("98765432109876543210.987654321098765432");
        });
    }
}

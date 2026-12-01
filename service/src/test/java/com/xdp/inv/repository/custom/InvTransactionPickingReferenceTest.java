package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.response.InvTransactionResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class InvTransactionPickingReferenceTest {

    private final InvTransactionCustomRepo repository = new InvTransactionCustomRepo() {
        @Override
        public String getDBSchema() {
            return "scm_inv_service";
        }
    };

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {694494440468992L, Long.MAX_VALUE})
    void bindsNullableExecutionColumnWithoutChangingOtherMetadata(Long executionId) throws Exception {
        RequestContext context = RequestContext.of(137L, "tester");
        Instant manufacturedAt = Instant.parse("2026-10-01T00:00:00Z");
        Instant expiredAt = Instant.parse("2026-10-31T17:00:00Z");
        BigDecimal receiptOrderQuantity = executionId == null ? null : new BigDecimal("123.45678901");
        Map<String, Object> metadata = Map.of(
                "expiryPolicy", Map.of("managed", true),
                "serialPolicy", Map.of("required", true));
        InvTransactionDTO input = InvTransactionDTO.builder()
                .id(101L)
                .refId(11L)
                .refCode("REQ-LINE-11")
                .refHeaderCode("TSK-PICKING-01")
                .pickingExecutionId(executionId)
                .receiptOrderQuantity(receiptOrderQuantity)
                .manufacturedAt(manufacturedAt)
                .expiredAt(expiredAt)
                .data(metadata)
                .build();
        InvTransactionDTO created = InvTransactionDTO.create(context, "GI", input);
        InvTransactionDTO updated = InvTransactionDTO.builder().id(101L).build();
        updated.update(context, "GI", input);
        // Kiểm tra độc lập picking, lượng lệnh nhập và discount để tránh bind lệch cột sau merge.
        created.setIsDiscountItem(true);
        updated.setIsDiscountItem(true);
        PreparedStatement insert = mock(PreparedStatement.class);
        PreparedStatement update = mock(PreparedStatement.class);

        repository.insertPrePared(insert, context, created);
        repository.updatePrePared(update, context, updated);

        String insertSql = repository.getInsertSql().toString();
        String updateSql = repository.getUpdateSql().toString();
        List<String> columns = Arrays.stream(insertSql.substring(
                        insertSql.indexOf('(') + 1, insertSql.indexOf(')')).split(","))
                .map(String::trim)
                .toList();
        int insertParameters = parameterCount(insertSql);
        int updateParameters = parameterCount(updateSql);
        assertThat(insertParameters).isEqualTo(columns.size());
        verify(insert).setObject(columns.indexOf("picking_execution_id") + 1, executionId);
        verify(insert).setObject(columns.indexOf("manufactured_at") + 1, Timestamp.from(manufacturedAt));
        verify(insert).setObject(columns.indexOf("expired_at") + 1, Timestamp.from(expiredAt));
        verify(insert).setObject(columns.indexOf("data") + 1, repository.toJson(metadata));
        assertThat(columns.getLast()).isEqualTo("is_discount_item");
        verify(insert).setObject(insertParameters, created.getIsDiscountItem());
        verify(insert).setObject(columns.indexOf("receipt_order_quantity") + 1, receiptOrderQuantity);
        verify(update).setObject(updateParameters - 7, Timestamp.from(manufacturedAt));
        verify(update).setObject(updateParameters - 6, Timestamp.from(expiredAt));
        verify(update).setObject(updateParameters - 5, repository.toJson(metadata));
        verify(update).setObject(updateParameters - 4, executionId);
        verify(update).setObject(updateParameters - 3, receiptOrderQuantity);
        verify(update).setObject(updateParameters - 2, updated.getIsDiscountItem());
        verify(update).setObject(updateParameters - 1, 137L);
        verify(update).setObject(updateParameters, 101L);
        assertThat(updateSql).contains("picking_execution_id = COALESCE(?, picking_execution_id)")
                .contains("receipt_order_quantity = COALESCE(?, receipt_order_quantity), is_discount_item = ?")
                .contains("manufactured_at = ?, expired_at = ?, data = COALESCE(?, data)");
        assertThat(created.getPickingExecutionId()).isEqualTo(executionId);
        assertThat(updated.getPickingExecutionId()).isEqualTo(executionId);
        assertThat(created.getReceiptOrderQuantity()).isEqualTo(receiptOrderQuantity);
        assertThat(updated.getReceiptOrderQuantity()).isEqualTo(receiptOrderQuantity);
        assertThat(created.getIsDiscountItem()).isTrue();
        assertThat(updated.getIsDiscountItem()).isTrue();
        if (executionId != null) {
            assertThat(updated.getRefId()).isEqualTo(input.getRefId());
            assertThat(updated.getRefCode()).isEqualTo(input.getRefCode());
            assertThat(updated.getRefHeaderCode()).isEqualTo(input.getRefHeaderCode());
        }
    }

    @Test
    void mapsColumnToResponseAndPreservesSnapshotsWhenEntityUpdateOmitsMetadata() {
        Map<String, Object> metadata = Map.of(
                "pickingExecutionId", 29L,
                "expiryPolicy", Map.of("managed", true),
                "serialPolicy", Map.of("required", true));
        InvTransaction entity = InvTransaction.builder()
                .pickingExecutionId(30L)
                .data(metadata)
                .build();

        InvTransactionResponse response = InvTransactionResponse.of(
                entity, null, null, null, null, List.of(), List.of());
        assertThat(response.getPickingExecutionId()).isEqualTo(30L);

        entity.update(RequestContext.of(137L, "tester"),
                InvTransactionDTO.builder().pickingExecutionId(31L).build());

        assertThat(entity.getPickingExecutionId()).isEqualTo(31L);
        assertThat(entity.getData()).isEqualTo(metadata);

        entity.update(RequestContext.of(137L, "tester"), InvTransactionDTO.builder().build());

        assertThat(entity.getPickingExecutionId()).isEqualTo(31L);
        assertThat(entity.getData()).isEqualTo(metadata);

        entity.update(RequestContext.of(137L, "tester"), InvTransactionDTO.builder().data(null).build());

        assertThat(entity.getPickingExecutionId()).isEqualTo(31L);
        assertThat(entity.getData()).isEqualTo(metadata);
    }

    @Test
    void updatesExpirySnapshotWithoutLosingPickingSelection() {
        Instant manufacturedAt = Instant.parse("2026-10-01T00:00:00Z");
        Instant expiredAt = Instant.parse("2026-10-31T17:00:00Z");
        Map<String, Object> metadata = Map.of(
                "expiryPolicy", Map.of("managed", true),
                "serialPolicy", Map.of("required", true));
        InvTransaction entity = InvTransaction.builder().pickingExecutionId(30L).build();

        entity.update(RequestContext.of(137L, "tester"), InvTransactionDTO.builder()
                .manufacturedAt(manufacturedAt).expiredAt(expiredAt).data(metadata).build());

        assertThat(entity.getPickingExecutionId()).isEqualTo(30L);
        assertThat(entity.getManufacturedAt()).isEqualTo(manufacturedAt);
        assertThat(entity.getExpiredAt()).isEqualTo(expiredAt);
        assertThat(entity.getData()).isEqualTo(metadata);
    }

    @Test
    void transactionWithoutPickingHasNullReferenceAndKeepsLegacyRequestFields() {
        InvTransaction legacy = InvTransaction.builder().build();
        assertThat(InvTransactionResponse.of(
                legacy, null, null, null, null, List.of(), List.of()).getPickingExecutionId())
                .isNull();
        InvTransactionDTO dto = InvTransactionDTO.builder()
                .refId(11L).refCode("REQ-LINE-11").refHeaderCode("REQ-GI-01").build();

        dto.update(RequestContext.of(137L, "tester"), "GI", InvTransactionDTO.builder().build());

        assertThat(dto.getPickingExecutionId()).isNull();
        assertThat(dto.getRefId()).isEqualTo(11L);
        assertThat(dto.getRefCode()).isEqualTo("REQ-LINE-11");
        assertThat(dto.getRefHeaderCode()).isEqualTo("REQ-GI-01");
    }

    private int parameterCount(String sql) {
        return (int) sql.chars().filter(character -> character == '?').count();
    }
}

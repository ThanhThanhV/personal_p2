package com.xdp.inv.handler.sync_calculation.gr;

import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.repository.custom.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class GrPoApprovalStatusTest {
    @ParameterizedTest
    @CsvSource({"true,2", "true,5", "false,2", "false,5", "false,1"})
    void ghiSoTuDongVaDuyetNhapCungLuuDongDaDuyet(boolean insert, int previous) throws Exception {
        GRCalculationHandler handler = new GRCalculationHandler(mock(GrPoRefService.class));
        InvTransactionCustomRepo transactions = spy(new InvTransactionCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_service_h2";
            }
        });
        ReflectionTestUtils.setField(handler, "invTransactionCustomRepo", transactions);
        ReflectionTestUtils.setField(handler, "itemWarehouseCustomRepo", mock(ItemWarehouseCustomRepo.class));
        ReflectionTestUtils.setField(handler, "lotTransactionCustomRepo", mock(LotTransactionCustomRepo.class));
        ReflectionTestUtils.setField(handler, "invAccountingCustomRepo", mock(InvAccountingCustomRepo.class));
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transaction("GR")
                .transType("GR-PO").status(1).build();
        InvTransactionDTO line = InvTransactionDTO.builder().id(200L).status(previous)
                .isNew(insert).pricingMethod("MOVING_AVERAGE").receiptOrderQuantity(new BigDecimal("40")).build();
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        RequestContext context = RequestContext.of(137L, "tester");
        handler.saveBatchOptionAll(connection, context, header,
                CalculationResult.builder().invTransactions(List.of(line)).build(), insert);
        assertThat(line.getStatus()).isEqualTo(1);
        if (insert) {
            verify(transactions).processSaveAll(connection, context, List.of(line), 1);
        } else {
            verify(transactions).processUpdateByLot(connection, context, List.of(line), 1);
        }
        verify(statement).setObject(insert ? 5 : 4, 1);
        verify(statement).addBatch();
        verify(statement).setObject(anyInt(), eq(new BigDecimal("40")));
    }
}

package com.xdp.inv.service;
import com.xdp.inv.repository.LogSyncDataRepo;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Kiem tra loi API khong bi doi thanh loi tham chieu sai; khong mo DB. */
class GrPoRefServiceErrorTest {

    @Test
    void validateGiuNguyenLoiHeaderPOVaKhongGhiUsage() {
        RequestContext context = RequestContext.of(137L, "tester");
        SharedGrHeaderAPI headers = mock(SharedGrHeaderAPI.class);
        SharedGrTransactionAPI transactions = mock(SharedGrTransactionAPI.class);
        SharedRefUsagePoAPI usages = mock(SharedRefUsagePoAPI.class);
        GrPoRefService service = new GrPoRefService(headers, transactions, usages,
                mock(InvTransactionCustomRepo.class), mock(DataSource.class), mock(LogSyncDataService.class), mock(LogSyncDataRepo.class));
        InvHeader receipt = InvHeader.builder().transType("GR-PO").build();
        InvTransactionDTO line = InvTransactionDTO.builder().refId(10L).refHeaderCode("GR-1")
                .quantity(BigDecimal.ONE).build();
        BusinessException expected = new BusinessException("PO-5700", "[SCM-PO] Missing sync column");
        when(transactions.inventoryLines(context, Set.of("GR-1")))
                .thenReturn(List.of(GrTransactionDTO.builder().id(10L).build()));
        when(headers.getByCodes(context, Set.of("GR-1"), true)).thenThrow(expected);

        assertThatThrownBy(() -> service.validate(mock(Connection.class), context, receipt, List.of(line)))
                .isSameAs(expected);
        verifyNoInteractions(usages);
    }
}

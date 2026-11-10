package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnwrittenHeaderPostingReadTest {
    @Test void posDocChiTietTruocInsertVaGanDungThongTinHeaderTuSnapshot() {
        var handler = mock(AbstractCalculationHandler.class, CALLS_REAL_METHODS);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.readStockTransactions(any(), any(), eq(true))).thenAnswer(call -> {
            try (Stream<InvTransactionDTO> source = call.getArgument(1)) { return source.toList(); }
        });
        ReflectionTestUtils.setField(handler, "mdCatalog", catalog);
        InvTransactionRepo rows = mock(InvTransactionRepo.class);
        ReflectionTestUtils.setField(handler, "invTransactionRepo", rows);
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).transaction("GI").transCode("IN018")
                .transType("GI-MATERIAL").type("INV-08").status(1).build();
        header.setNew(true);
        InvTransactionDTO row = InvTransactionDTO.builder().id(11L).invHeaderId(10L).build();
        when(rows.findWithUnwrittenHeaders(137L, Set.of(10L))).thenReturn(Stream.of(row));
        assertThat(handler.loadPostingTransactions(context, header)).containsExactly(row);
        assertThat(row.getTransCode()).isEqualTo("IN018");
        assertThat(row.getTransaction()).isEqualTo("GI");
        assertThat(row.getTransType()).isEqualTo("GI-MATERIAL");
        assertThat(row.getType()).isEqualTo("INV-08");
        assertThat(row.getHeaderStatus()).isEqualTo(1);
        verify(rows, never()).findStockCandidatesByHeaderId(137L, 10L);
    }
}

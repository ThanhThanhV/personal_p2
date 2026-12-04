package com.xdp.inv.mcp;

import com.xdp.inv.mcp.dto.InvChatDocument.Detail;
import com.xdp.inv.mcp.repository.InvDocumentLineRepository;
import com.xdp.inv.mcp.service.InvDocumentReader;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvDocumentReaderTest {
    private final InvHeaderRepo headers = mock(InvHeaderRepo.class);
    private final InvDocumentLineRepository lines = mock(InvDocumentLineRepository.class);
    private final InvDocumentReader reader = new InvDocumentReader(headers, lines);
    private final RequestContext context = RequestContext.of(137L, "user");
    private final PageRequest page = PageRequest.of(0, 20);

    @Test
    void unauthorizedSiteOnAnyLineBlocksTheWholeDocumentBeforeLoadingPage() {
        prepareHeader();
        when(lines.countOutsideSites(137L, 1L, Set.of(2L))).thenReturn(1L);
        assertThatThrownBy(() -> reader.read(context, "GR_001", Set.of(2L), page))
                .isInstanceOf(InvToolProblem.class);
        verify(lines, never()).findLines(any(), any(), any());
    }

    @Test
    void mapsOnlyQuantityAndDimensionsWithoutLeakingCostsOrAudit() {
        prepareHeader();
        InvTransaction transaction = new InvTransaction();
        transaction.setId(3L);
        transaction.setItemId(4L);
        transaction.setSiteId(2L);
        transaction.setToSiteId(5L);
        transaction.setQuantity(new BigDecimal("2.123456"));
        transaction.setUnit("KG");
        transaction.setUnitCost(new BigDecimal("999999"));
        transaction.setCreateBy("private-user");
        transaction.setRefType("PO");
        transaction.setRefHeaderCode("GR-1");
        transaction.setRefCode("LINE-1");
        when(lines.findLines(137L, 1L, page)).thenReturn(new PageImpl<>(List.of(transaction), page, 30));
        Detail result = reader.read(context, "GR_001", Set.of(2L, 5L), page);
        assertThat(result.lines().content().getFirst().getQuantity()).isEqualByComparingTo("2.123456");
        assertThat(result.lines().content().getFirst().getCreateBy()).isNull();
        assertThat(result.lines().content().getFirst().getToSiteId()).isEqualTo(5L);
        assertThat(result.lines().hasMore()).isTrue();
        assertThat(result.lines().content().getFirst().getReference().documentCode()).isEqualTo("GR-1");
        assertThat(result.lines().content().getFirst().getReference().lineCode()).isEqualTo("LINE-1");
    }

    @Test
    void headerWithoutLinesCannotInferSitePermission() {
        prepareHeader();
        when(lines.findLines(137L, 1L, page)).thenReturn(new PageImpl<>(List.of(), page, 0));
        assertThatThrownBy(() -> reader.read(context, "GR_001", Set.of(2L), page))
                .isInstanceOf(InvToolProblem.class);
    }

    private void prepareHeader() {
        InvHeader header = new InvHeader();
        header.setId(1L);
        header.setCode("GR_001");
        header.setCompanyId(137L);
        when(headers.findByCompanyIdAndCode(137L, "GR_001")).thenReturn(Optional.of(header));
    }
}

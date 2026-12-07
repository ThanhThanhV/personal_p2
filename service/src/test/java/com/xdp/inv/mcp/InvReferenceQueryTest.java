package com.xdp.inv.mcp;

import com.xdp.inv.mcp.dto.InvChatDocument.PostingState;
import com.xdp.inv.mcp.dto.InvChatReference;
import com.xdp.inv.mcp.repository.InvReferenceQueryRepository;
import com.xdp.inv.mcp.service.InvReferenceQueryService;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.mcp.support.InvMfeLinkBuilder;
import com.xdp.inv.mcp.utils.InvDocumentUtils;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvReferenceQueryTest {
    @Test
    void referencesKeepPageAndTenantWithoutLeakingSourceDataOrHeaderCosts() {
        InvQueryScope scopes = mock(InvQueryScope.class);
        InvReferenceQueryRepository repository = mock(InvReferenceQueryRepository.class);
        InvReferenceQueryService service =
                new InvReferenceQueryService(scopes, repository, mock(InvMfeLinkBuilder.class));
        RequestContext context = RequestContext.of(137L, "user");
        when(scopes.resolve(context, Set.of("SITE"), null)).thenReturn(new InvQueryScope.Scope(
                Set.of(1L), Set.of(), Set.of("SITE"), Set.of()));
        InvHeader header = new InvHeader();
        header.setCode("INV-1");
        header.setTransaction("GR");
        header.setStatus(1);
        header.setTotalAmount(new BigDecimal("999999"));
        header.setData(Map.of("private", "hidden"));
        PageRequest page = PageRequest.of(0, 1);
        when(repository.receipts(137L, "GR-1", Set.of(1L), Set.of(0L), true, page))
                .thenReturn(new PageImpl<>(List.of(header), page, 3));
        InvChatReference result = service.receipts(context, Set.of("SITE"), null, "GR-1", 0, 1);
        assertThat(result.receipts().totalElements()).isEqualTo(3);
        assertThat(result.receipts().hasMore()).isTrue();
        assertThat(result.receipts().content().getFirst().execution().postingState())
                .isEqualTo(PostingState.NOT_CONFIRMED);
        assertThat(new ObjectMapper().writeValueAsString(result))
                .doesNotContain("999999", "private", "hidden", "totalAmount");
        when(scopes.resolve(any(), any(), any())).thenThrow(InvToolProblem.denied());
        InvReferenceQueryRepository deniedRepository = mock(InvReferenceQueryRepository.class);
        assertThatThrownBy(() -> new InvReferenceQueryService(scopes, deniedRepository, mock(InvMfeLinkBuilder.class))
                .receipts(context, Set.of("SITE"), null, "GR-1", 0, 1)).isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(deniedRepository);
    }

    @Test
    void approvedIsNotProofOfPostingAndMarkersRemainIndependentFromCancellation() {
        InvHeader header = new InvHeader();
        header.setTransaction("GI");
        header.setStatus(1);
        assertThat(InvDocumentUtils.postingState(header)).isEqualTo(PostingState.NOT_CONFIRMED);
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        assertThat(InvDocumentUtils.postingState(header)).isEqualTo(PostingState.AWAITING_EXECUTION);
        header.markWmsGiExecutionState(InvHeader.WMS_GI_POSTED);
        header.setCanceled(true);
        assertThat(InvDocumentUtils.postingState(header)).isEqualTo(PostingState.POSTED);
        header.setTransaction("TRANSFER");
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_CANCELLED);
        assertThat(InvDocumentUtils.postingState(header)).isEqualTo(PostingState.CANCELLED_BEFORE_POSTING);
    }
}

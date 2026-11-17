package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.repository.CancellationDependencyRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CancellationDownstreamGuardTest {

    @Test
    void allowsGiWhenNoTransferOrAdjustmentWasWrittenAfterSource() {
        CancellationDependencyRepo repo = mock(CancellationDependencyRepo.class);
        when(repo.findUnsafeGiDownstreamMovements(137L, Set.of("GI-001")))
                .thenReturn(List.of());

        assertThatCode(() -> new CancellationDownstreamGuard(repo, mock(MdInventoryCatalog.class)).validateGi(
                RequestContext.of(137L, "test"), source("GI-001", null)))
                .doesNotThrowAnyException();
    }

    @Test
    void blocksGiWhenTransferTouchesSameItemSiteAfterSource() {
        CancellationDependencyRepo repo = mock(CancellationDependencyRepo.class);
        CancellationBlockingMovement blocking = mock(CancellationBlockingMovement.class);
        when(blocking.getHeaderCode()).thenReturn("TRF-002");
        when(blocking.getTransactionType()).thenReturn("TRANSFER");
        when(blocking.getTransDate()).thenReturn(Instant.parse("2026-08-28T00:00:00Z"));
        when(repo.findUnsafeGiDownstreamMovements(137L, Set.of("GI-001")))
                .thenReturn(List.of(blocking));

        assertThatThrownBy(() -> new CancellationDownstreamGuard(repo, mock(MdInventoryCatalog.class)).validateGi(
                RequestContext.of(137L, "test"), source("GI-001", null)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void approvingCancellationResolvesTheOriginalGiCodeAndChecksAgain() {
        CancellationDependencyRepo repo = mock(CancellationDependencyRepo.class);
        when(repo.findUnsafeGiDownstreamMovements(137L, Set.of("GI-ORIGINAL")))
                .thenReturn(List.of());

        new CancellationDownstreamGuard(repo, mock(MdInventoryCatalog.class)).validateGi(RequestContext.of(137L, "test"),
                source("GI-CANCEL-001", "GI-ORIGINAL"));

        verify(repo).findUnsafeGiDownstreamMovements(137L, Set.of("GI-ORIGINAL"));
    }

    @Test
    void dependencyQueryUsesWriteOrderAndCoversTransferAndBothAdjustments() throws Exception {
        String sql = CancellationDependencyRepo.class.getMethod(
                        "findUnsafeGiDownstreamMovements", Long.class, Set.class)
                .getAnnotation(Query.class).value();

        assertThat(sql)
                .contains("history.create_date > source_item_sites.source_create_date")
                .contains("blocking_header.transaction IN ('TRANSFER', 'ADJ-IN', 'ADJ-OUT')")
                .contains("COALESCE(blocking_header.ref_type, '') <> 'DOCUMENT-CANCEL'")
                .contains("blocking_header.status = 1", "item_site.item_id AS \"itemId\"", "item_site.site_id AS \"siteId\"")
                .doesNotContain("JOIN scm_inv_service.item item", "JOIN scm_inv_service.site site");
    }

    private CancellationSourceData source(String code, String refCode) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(1L);
        header.setCode(code);
        header.setRefCode(refCode);
        if (refCode != null) header.setRefType("DOCUMENT-CANCEL");
        return new CancellationSourceData(Map.of(1L, header), Map.of(), Map.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), false);
    }
}

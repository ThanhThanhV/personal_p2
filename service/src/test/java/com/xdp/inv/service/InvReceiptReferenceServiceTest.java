package com.xdp.inv.service;

import com.xdp.inv.dto.projection.InvReceiptDetailProjection;
import com.xdp.inv.dto.request.InvReceiptForInvoiceSearch;
import com.xdp.inv.dto.response.InvReceiptForInvoiceDTO;
import com.xdp.inv.dto.response.InvReceiptTransactionDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvReceiptReferenceServiceTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invoiceLinesKeepExactAmountsAndResolveOnlyRetainedItemsInOneMdBatch(boolean issue) {
        InvHeaderRepo headers = mock(InvHeaderRepo.class);
        InvTransactionRepo transactions = mock(InvTransactionRepo.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        InvReceiptReferenceService service = new InvReceiptReferenceService(headers, transactions, mock(RefUsageRepo.class), catalog);
        RequestContext context = RequestContext.of(137L, "tester");
        List<InvHeader> approved = List.of(InvHeader.builder().id(1L).code("INV-1").build(),
                InvHeader.builder().id(2L).code("INV-2").build());
        if (issue) {
            when(headers.findApprovedIssuesForInvoice(eq(137L), any(), any(), anyBoolean(), anySet(), anyBoolean(), anyString()))
                    .thenReturn(approved);
        } else {
            when(headers.findApprovedReceiptsForInvoice(eq(137L), any(), any(), anyBoolean(), anySet(), anyBoolean(), anyString()))
                    .thenReturn(approved);
        }
        List<InvReceiptDetailProjection> lines = List.of(
                line(11L, 1L, 100L, "3.123456789012", "1.000000000001"),
                line(12L, 2L, 100L, "2", "0"), line(13L, 2L, 101L, "1", "2"));
        if (issue) {
            when(transactions.findIssueDetailsForInvoice(137L, List.of(1L, 2L))).thenReturn(lines);
        } else {
            when(transactions.findReceiptDetailsForInvoice(137L, List.of(1L, 2L))).thenReturn(lines);
        }
        when(items.findMapByIds(137L, "tester", Set.of(100L))).thenReturn(Map.of(100L,
                ItemDTO.builder().id(100L).code("MD-100").name("MD name").unit("EA").build()));

        List<InvReceiptForInvoiceDTO> result = issue
                ? service.searchIssueForInvoice(context, new InvReceiptForInvoiceSearch())
                : service.searchForInvoice(context, new InvReceiptForInvoiceSearch());

        assertThat(result).hasSize(2);
        InvReceiptTransactionDTO first = result.getFirst().getTransactions().getFirst();
        assertThat(first.getItemCode()).isEqualTo("MD-100");
        assertThat(first.getItemName()).isEqualTo("MD name");
        assertThat(first.getUnit()).isEqualTo("BOX");
        assertThat(first.getQuantity()).isEqualByComparingTo("3.123456789012");
        assertThat(first.getRemainQuantity()).isEqualByComparingTo("2.123456789011");
        assertThat(first.getUnitCost()).isEqualByComparingTo("12.123456789012");
        assertThat(result.get(1).getTransactions()).hasSize(1);
        verify(items).findMapByIds(137L, "tester", Set.of(100L));
        verifyNoInteractions(sites, warehouses, locations);
    }

    @Test
    void issueInvoiceQueryReadsTransactionIdsAndAmountsWithoutJoiningLocalItem() throws Exception {
        String query = InvTransactionRepo.class.getMethod("findIssueDetailsForInvoice", Long.class,
                Collection.class).getAnnotation(Query.class).value();

        assertThat(query).contains("t.companyId = :companyId", "t.invHeaderId IN :headerIds",
                        "u.targetType IN ('INVOICE_AR', 'INVOICE_AR_EXPORT')", "t.itemId AS itemId", "t.unitCost AS unitCost")
                .doesNotContain("JOIN Item", "item.code", "item.name");
    }

    private InvReceiptDetailProjection line(Long id, Long headerId, Long itemId, String quantity, String used) {
        InvReceiptDetailProjection line = mock(InvReceiptDetailProjection.class);
        when(line.getId()).thenReturn(id);
        when(line.getHeaderId()).thenReturn(headerId);
        when(line.getItemId()).thenReturn(itemId);
        when(line.getUnit()).thenReturn("BOX");
        when(line.getQuantity()).thenReturn(new BigDecimal(quantity));
        when(line.getInvoiceUsedQuantity()).thenReturn(new BigDecimal(used));
        when(line.getUnitCost()).thenReturn(new BigDecimal("12.123456789012"));
        return line;
    }
}

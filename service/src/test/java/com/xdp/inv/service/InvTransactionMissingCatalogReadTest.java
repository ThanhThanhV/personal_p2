package com.xdp.inv.service;

import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvTransactionMissingCatalogReadTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void listAndSearchKeepAllTwelveStoredLinesWhenMdOnlyResolvesTwo(boolean paged) {
        assertRead(paged, false, "#", 1, 12);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void completelyMissingMdCatalogStillReturnsStoredLines(boolean paged) {
        assertRead(paged, true, "#", -1, 12);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void explicitFiltersApplyToResolvedItemsWithoutHidingUnresolvedLines(boolean paged) {
        assertRead(paged, false, "NO-MATCH", 1, 10);
    }

    private void assertRead(boolean paged, boolean missingAll, String keyword, int status, int expected) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvTransactionRepo repository = mock(InvTransactionRepo.class);
        InvHeaderRepo headers = mock(InvHeaderRepo.class);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        InvTransactionService service = new InvTransactionService(mock(WmsPutAwayProgressService.class), headers,
                mock(ReceiptExpiryService.class), mock(PoItemUsageClient.class), mock(InvHeaderWriter.class),
                mock(TransactionTemplate.class));
        ReflectionTestUtils.setField(service, "invTransactionRepo", repository);
        ReflectionTestUtils.setField(service, "mdCatalog", catalog);
        ReflectionTestUtils.setField(service, "unitSharedService", mock(UnitSharedService.class));
        Set<Long> storedIds = LongStream.rangeClosed(1, 12).boxed().collect(Collectors.toSet());
        List<ItemTransactionResponse> storedRows = storedIds.stream().sorted()
                .map(id -> (ItemTransactionResponse) ItemTransactionResponseDTO.builder().id(id + 100)
                        .invHeaderId(50L).itemId(id).quantity(new BigDecimal("1000000"))
                        .unit("CAI").unitCost(BigDecimal.TEN).description("Stored snapshot").build()).toList();
        Map<Long, ItemDTO> items = missingAll ? Map.of() : Map.of(
                1L, ItemDTO.builder().id(1L).code("MD-1").name("First").unit("EA").status(1).build(),
                2L, ItemDTO.builder().id(2L).code("MD-2").name("Second").unit("EA").status(1).build());
        when(repository.findItemIdsByHeader(137L, 50L)).thenReturn(storedIds);
        when(catalog.itemsWithExchangesByIds(context, storedIds)).thenReturn(items);
        doCallRealMethod().when(catalog).enrichCatalogRows(any(), any(), any());
        when(headers.findByIds(137L, Set.of(50L))).thenAnswer(call -> Stream.empty());
        PageRequest pageable = PageRequest.of(0, 50);
        when(repository.findByCompanyIdAndInvHeader(eq(137L), eq(50L), anySet())).thenAnswer(call -> {
            Set<Long> selected = call.getArgument(2);
            return storedRows.stream().filter(row -> selected.contains(row.getItemId()));
        });
        when(repository.findByCompanyIdAndInvHeader(eq(137L), eq(50L), anySet(), eq(pageable)))
                .thenAnswer(call -> {
                    Set<Long> selected = call.getArgument(2);
                    List<ItemTransactionResponse> rows = storedRows.stream()
                            .filter(row -> selected.contains(row.getItemId())).toList();
                    return new PageImpl<>(rows, pageable, rows.size());
                });
        BasicSearch search = BasicSearch.builder().keyword(keyword).status(status).build();
        List<ItemTransactionResponseDTO> result;
        if (paged) {
            Page<ItemTransactionResponseDTO> page = service.getInvHeaderBySearch(context, 50L, search, pageable);
            assertThat(page.getTotalElements()).isEqualTo(expected);
            result = page.getContent();
        } else {
            result = service.getInvHeaderByList(context, 50L, search);
        }
        assertThat(result).hasSize(expected);
        assertThat(result).filteredOn(row -> row.getItemId() > 2).hasSize(10).allSatisfy(row -> {
            assertThat(row.getItemCode()).isNull();
            assertThat(row.getItemName()).isNull();
            assertThat(row.getItemId()).isNotNull();
            assertThat(row.getQuantity()).isEqualByComparingTo("1000000");
            assertThat(row.getUnit()).isEqualTo("CAI");
            assertThat(row.getUnitCost()).isEqualByComparingTo("10");
            assertThat(row.getDescription()).isEqualTo("Stored snapshot");
        });
        verify(catalog).itemsWithExchangesByIds(context, storedIds);
    }
}

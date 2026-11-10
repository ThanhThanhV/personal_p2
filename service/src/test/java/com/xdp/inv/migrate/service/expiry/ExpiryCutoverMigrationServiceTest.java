package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverResponse;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaIssue;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ReceiptRow;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.record.ItemRecords;
import com.xdp.md.sdk.dto.request.ItemRequests;
import com.xdp.md.sdk.shared.ItemExpiryMigrationSharedService;
import java.util.Map;
import java.util.Set;
import org.mockito.ArgumentCaptor;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExpiryCutoverMigrationServiceTest {

    @Test
    void missingSchemaReturnsDiagnosticsBeforeAnyDataReadOrWrite() {
        ExpiryCutoverRepository repository = mock(ExpiryCutoverRepository.class);
        ExpiryCutoverSchemaService schema = mock(ExpiryCutoverSchemaService.class);
        when(schema.inspect()).thenReturn(List.of(new ExpiryCutoverSchemaIssue("item", "expiry_days",
                "MISSING_COLUMN", true, "Thiếu cột")));
        ExpiryCutoverResponse result = new ExpiryCutoverMigrationService(repository, schema, mock(MdInventoryCatalog.class), mock(ItemExpiryMigrationSharedService.class))
                .sync(RequestContext.of(137L, "test"), new ExpiryCutoverRequest());
        assertThat(result.isSchemaReady()).isFalse();
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.isCompleted()).isFalse();
        assertThat(result.getScannedItems() + result.getScannedTransactions()).isZero();
        assertThat(result.getSchemaIssues()).hasSize(1);
        verifyNoInteractions(repository);
        verify(schema, never()).acquireForBackfill();
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void invalidInputNeverTouchesTheDatabase(Consumer<ExpiryCutoverRequest> invalid) {
        ExpiryCutoverRepository repository = mock(ExpiryCutoverRepository.class);
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        invalid.accept(request);
        assertThatThrownBy(() -> new ExpiryCutoverMigrationService(repository, mock(ExpiryCutoverSchemaService.class), mock(MdInventoryCatalog.class), mock(ItemExpiryMigrationSharedService.class)).sync(RequestContext.of(137L, "test"), request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    static Stream<Consumer<ExpiryCutoverRequest>> invalidRequests() {
        return Stream.of(request -> request.setBatchSize(0), request -> request.setBatchSize(5001),
                request -> request.setBatchSize(null), request -> request.setIssueLimit(0),
                request -> request.setIssueLimit(501), request -> request.setIssueLimit(null),
                request -> request.setItemAfterId(-1L), request -> request.setTransactionAfterId(-1L),
                request -> request.setItemAfterId(null), request -> request.setTransactionAfterId(null),
                request -> request.setItemAfterId(1L), request -> request.setTransactionAfterId(1L),
                request -> request.setCheck(false), request -> request.setItemThroughId(-1L),
                request -> request.setTransactionThroughId(-1L));
    }

    @Test
    void nullRequestAndInvalidCompanyFailBeforeIo() {
        ExpiryCutoverRepository repository = mock(ExpiryCutoverRepository.class);
        ExpiryCutoverMigrationService service = new ExpiryCutoverMigrationService(repository, mock(ExpiryCutoverSchemaService.class), mock(MdInventoryCatalog.class), mock(ItemExpiryMigrationSharedService.class));
        assertThatThrownBy(() -> service.sync(null, new ExpiryCutoverRequest())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.sync(RequestContext.of(0L, "test"), new ExpiryCutoverRequest()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.sync(RequestContext.of(137L, "test"), null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 1000})
    void databaseReadAndWriteCallCountsStayConstantAsTheBatchGrows(int size) {
        ExpiryCutoverRepository repository = mock(ExpiryCutoverRepository.class);
        when(repository.acquire(137L)).thenReturn(true);
        ItemExpiryMigrationSharedService metadata = mock(ItemExpiryMigrationSharedService.class);
        List<ItemRecords.ExpiryItemRecord> items = LongStream.rangeClosed(1, size)
                .mapToObj(id -> new ItemRecords.ExpiryItemRecord(id, 0L,
                        new ItemRecords.ExpiryPolicyRecord(null, null, null, null))).toList();
        when(metadata.page(eq(137L), eq("test"), any())).thenReturn(
                new ItemRecords.ExpiryPageRecord(size, items, Map.of(), Set.of()));
        when(metadata.apply(eq(137L), eq("test"), any())).thenReturn(
                new ItemRecords.ExpiryApplyRecord(size, size, size, size));
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        request.setCheck(false);
        request.setWritesPausedConfirmed(true);
        request.setItemThroughId((long) size);
        request.setTransactionThroughId(0L);
        ExpiryCutoverResponse result = new ExpiryCutoverMigrationService(repository, mock(ExpiryCutoverSchemaService.class), mock(MdInventoryCatalog.class), metadata)
                .sync(RequestContext.of(137L, "test"), request);
        assertThat(result.getUpdatedItems()).isEqualTo(size);
        assertThat(result.getInsertedHistories()).isEqualTo(size);
        verify(metadata, times(1)).page(eq(137L), eq("test"), any());
        ArgumentCaptor<ItemRequests.ExpiryApplyRequest> changes = ArgumentCaptor.forClass(ItemRequests.ExpiryApplyRequest.class);
        verify(metadata, times(1)).apply(eq(137L), eq("test"), changes.capture());
        assertThat(changes.getValue().rows()).hasSize(size);
        assertThat(changes.getValue().rows()).allMatch(row -> row.before().revision().equals(0L));
        verify(repository, never()).transactionHighWater(137L);
    }
    @Test
    void failedInventoryWriteRetriesSameCheckpointAfterMdHasCommittedWithoutDuplicateApply() {
        ExpiryCutoverRepository repository = mock(ExpiryCutoverRepository.class);
        ItemExpiryMigrationSharedService metadata = mock(ItemExpiryMigrationSharedService.class);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(repository.acquire(137L)).thenReturn(true);
        ItemRecords.ExpiryPolicyRecord before = new ItemRecords.ExpiryPolicyRecord(null, null, null, null);
        ItemRecords.ExpiryPolicyRecord target = new ItemRecords.ExpiryPolicyRecord(false, null, null, 1L);
        when(metadata.page(eq(137L), eq("test"), any())).thenReturn(
                new ItemRecords.ExpiryPageRecord(10L, List.of(new ItemRecords.ExpiryItemRecord(10L, 0L, before)), Map.of(), Set.of()),
                new ItemRecords.ExpiryPageRecord(10L, List.of(new ItemRecords.ExpiryItemRecord(10L, 1L, target)), Map.of(10L, target), Set.of(10L)));
        when(repository.transactionIds(any())).thenReturn(List.of(100L));
        when(repository.receipts(137L, List.of(100L))).thenReturn(List.of(
                new ReceiptRow(100L, 10L, 20L, false, "GR", 2, null, null, null, null, null)));
        when(catalog.itemsByIds(any(), eq(Set.of(10L)))).thenReturn(Map.of(10L, ItemDTO.builder().id(10L).build()));
        when(metadata.apply(eq(137L), eq("test"), any())).thenReturn(new ItemRecords.ExpiryApplyRecord(1, 1, 1, 1));
        when(repository.updateSnapshots(eq(137L), anyString())).thenReturn(0, 1);
        ExpiryCutoverMigrationService service = new ExpiryCutoverMigrationService(repository,
                mock(ExpiryCutoverSchemaService.class), catalog, metadata);
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        request.setKey("hieuboy");
        request.setCheck(false);
        request.setWritesPausedConfirmed(true);
        request.setItemThroughId(10L);
        request.setTransactionThroughId(100L);
        assertThatThrownBy(() -> service.sync(RequestContext.of(137L, "test"), request)).isInstanceOf(BusinessException.class);
        assertThat(request.getItemAfterId()).isZero();
        assertThat(request.getTransactionAfterId()).isZero();
        ExpiryCutoverResponse retry = service.sync(RequestContext.of(137L, "test"), request);
        assertThat(retry.isCompleted()).isTrue();
        assertThat(retry.getUpdatedItems()).isZero();
        assertThat(retry.getInsertedHistories()).isZero();
        assertThat(retry.getUpdatedSnapshots()).isEqualTo(1);
        assertThat(retry.getNextItemAfterId()).isEqualTo(10L);
        assertThat(retry.getNextTransactionAfterId()).isEqualTo(100L);
        verify(metadata, times(1)).apply(eq(137L), eq("test"), any());
        verify(catalog, times(2)).itemsByIds(any(), eq(Set.of(10L)));
    }

    @Test
    void missingMdItemBlocksPendingReceiptButDoesNotLookUpApprovedItems() {
        ExpiryCutoverRepository repository = mock(ExpiryCutoverRepository.class);
        ItemExpiryMigrationSharedService metadata = mock(ItemExpiryMigrationSharedService.class);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(metadata.page(any(), anyString(), any())).thenReturn(new ItemRecords.ExpiryPageRecord(0L, List.of(), Map.of(), Set.of()));
        when(repository.transactionHighWater(137L)).thenReturn(102L);
        when(repository.transactionIds(any())).thenReturn(List.of(100L, 101L, 102L));
        when(repository.receipts(137L, List.of(100L, 101L, 102L))).thenReturn(List.of(
                new ReceiptRow(100L, 10L, 20L, false, "GR", 2, null, null, null, null, null),
                new ReceiptRow(101L, 11L, 21L, false, "GR", 1, null, null, null, null, null),
                new ReceiptRow(102L, null, 22L, false, "GR", 2, null, null, null, null, null)));
        ExpiryCutoverResponse result = new ExpiryCutoverMigrationService(repository,
                mock(ExpiryCutoverSchemaService.class), catalog, metadata)
                .sync(RequestContext.of(137L, "test"), new ExpiryCutoverRequest());
        assertThat(result.getActions()).containsEntry("GR:BLOCK_MISSING_ITEM", 2).containsEntry("GR:SKIP_OUT_OF_SCOPE", 1);
        verify(catalog).itemsByIds(any(), eq(Set.of(10L)));
        verify(metadata, never()).apply(any(), anyString(), any());
        verify(repository, never()).updateSnapshots(any(Long.class), anyString());
    }

}

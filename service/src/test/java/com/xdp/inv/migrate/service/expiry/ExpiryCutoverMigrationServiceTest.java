package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverResponse;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaIssue;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ItemRow;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.Policy;
import com.xdp.lib.dto.RequestContext;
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
        ExpiryCutoverResponse result = new ExpiryCutoverMigrationService(repository, schema)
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
        assertThatThrownBy(() -> new ExpiryCutoverMigrationService(repository, mock(ExpiryCutoverSchemaService.class)).sync(RequestContext.of(137L, "test"), request))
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
        ExpiryCutoverMigrationService service = new ExpiryCutoverMigrationService(repository, mock(ExpiryCutoverSchemaService.class));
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
        List<ItemRow> items = LongStream.rangeClosed(1, size)
                .mapToObj(id -> new ItemRow(id, new Policy(null, null, null, null))).toList();
        when(repository.items(any(), eq(true))).thenReturn(items);
        when(repository.updateItems(eq(137L), anyString())).thenReturn(size);
        when(repository.insertHistories(eq(137L), anyString(), eq("test"))).thenReturn(size);
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        request.setCheck(false);
        request.setWritesPausedConfirmed(true);
        request.setItemThroughId((long) size);
        request.setTransactionThroughId(0L);
        ExpiryCutoverResponse result = new ExpiryCutoverMigrationService(repository, mock(ExpiryCutoverSchemaService.class))
                .sync(RequestContext.of(137L, "test"), request);
        assertThat(result.getUpdatedItems()).isEqualTo(size);
        assertThat(result.getInsertedHistories()).isEqualTo(size);
        verify(repository, times(1)).items(any(), eq(true));
        verify(repository, times(1)).latestPolicies(eq(137L), any());
        verify(repository, times(1)).historyCollisions(any());
        verify(repository, times(1)).updateItems(eq(137L), anyString());
        verify(repository, times(1)).insertHistories(eq(137L), anyString(), eq("test"));
        verify(repository, never()).highWater(137L);
    }
}

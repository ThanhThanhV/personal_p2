package com.xdp.inv.service;

import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class LotExpiryValidationServiceTest {
    final LotMasterRepo lots = mock(LotMasterRepo.class);
    final RedisLockService locks = mock(RedisLockService.class);
    final LotExpiryValidationService service = new LotExpiryValidationService(lots, locks);
    final RequestContext context = mock(RequestContext.class);
    final Instant now = Instant.parse("2026-10-31T17:00:00Z");

    void stub(Instant expiry) {
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        when(lots.getLotMasterDTOsByIds(137L, Set.of(70L), 1)).thenAnswer(
                call -> Stream.of(LotMasterDTO.builder().id(70L).code("ACTUAL-SCAN-LOT").expiredDate(expiry).build()));
    }

    @Test
    void checksActualLotAtExecutionTimeAfterLockAndRejectsEqualityBoundary() {
        stub(now);
        assertThatThrownBy(() -> service.requireUsable(context, Set.of(70L))).isInstanceOf(BusinessException.class);
        InOrder order = inOrder(locks, lots);
        order.verify(locks)
                .acquireItemLocksUntilTransactionCompletion(List.of(RedisLockService.LockKeyBuilder.lot(137L, 70L)));
        order.verify(lots).getLotMasterDTOsByIds(137L, Set.of(70L), 1);
    }

    @Test
    void nullExpiryRetainsLegacySemanticsAndUnknownLotDoesNotBypassValidation() {
        stub(null);
        assertThatCode(() -> service.requireUsable(context, Set.of(70L))).doesNotThrowAnyException();
        when(lots.getLotMasterDTOsByIds(137L, Set.of(70L), 1)).thenReturn(Stream.empty());
        assertThatThrownBy(() -> service.requireUsable(context, Set.of(70L))).isInstanceOf(BusinessException.class);
    }

    @Test
    void emptyMovementDoesNotQueryOrAcquireLocks() {
        service.requireUsable(context, Set.of());
        verifyNoInteractions(lots, locks);
    }

    @Test
    void candidateSnapshotOnlyRejectsSelectedExpiredOrMissingLotWithoutFurtherIo() {
        stub(null);
        when(lots.getLotMasterDTOsByIds(137L, Set.of(70L, 71L, 72L), 1)).thenReturn(Stream.of(
                LotMasterDTO.builder().id(70L).code("GOOD").expiredDate(now.plusSeconds(1)).build(),
                LotMasterDTO.builder().id(71L).code("EXPIRED").expiredDate(now).build()));

        LotExpiryValidationService.ExpiryBatch batch = service.prepare(context, Set.of(70L, 71L, 72L));
        clearInvocations(lots, locks);

        assertThatCode(() -> batch.requireUsable(Set.of(70L))).doesNotThrowAnyException();
        assertThatThrownBy(() -> batch.requireUsable(Set.of(71L)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo("7605"));
        assertThatThrownBy(() -> batch.requireUsable(Set.of(72L))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(lots, locks);
    }

    @Test
    void manyLotsAcquireOneSortedLockSetAndReadBoundedChunks() {
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        Set<Long> ids = LongStream.rangeClosed(1, 2001).boxed().collect(Collectors.toSet());
        when(lots.getLotMasterDTOsByIds(eq(137L), anySet(), eq(1))).thenAnswer(call -> {
            Set<Long> chunk = call.getArgument(1);
            assertThat(chunk).hasSizeLessThanOrEqualTo(1000);
            return chunk.stream().map(id -> LotMasterDTO.builder().id(id).build());
        });

        LotExpiryValidationService.ExpiryBatch batch = service.prepare(context, ids);

        verify(locks).acquireItemLocksUntilTransactionCompletion(ids.stream()
                .map(id -> RedisLockService.LockKeyBuilder.lot(137L, id)).sorted().toList());
        verify(lots, times(3)).getLotMasterDTOsByIds(eq(137L), anySet(), eq(1));
        clearInvocations(lots, locks);
        batch.requireUsable(ids);
        verifyNoInteractions(lots, locks);
    }
}

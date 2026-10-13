package com.xdp.inv.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReceiptExpiryServiceTest {
    final InvTransactionRepo transactions = mock(InvTransactionRepo.class);
    final ItemRepo items = mock(ItemRepo.class);
    final RedisLockService locks = mock(RedisLockService.class);
    final InvTransactionCustomRepo writer = mock(InvTransactionCustomRepo.class);
    final LotAssignmentPolicyService lotPolicy = mock(LotAssignmentPolicyService.class);
    final ReceiptExpiryService service = new ReceiptExpiryService(transactions, items, locks, lotPolicy, writer);
    final Instant now = Instant.parse("2026-10-10T05:00:00Z");
    final RequestContext context = mock(RequestContext.class);

    void stub(InvTransactionDTO line, ItemDTO item) {
        when(lotPolicy.prepareReceiptCatalogs(ArgumentMatchers.eq(context),
                ArgumentMatchers.anyList(), ArgumentMatchers.any()))
                .thenReturn(LotAssignmentPolicyService.ReceiptCatalogs.empty());
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        when(transactions.findByHeaderIds(137L, Set.of(100L))).thenAnswer(call -> Stream.of(line));
        when(items.findItemDTOByIds(137L, Set.of(10L))).thenAnswer(call -> Stream.of(item));
    }

    ItemDTO item() {
        return ItemDTO.builder().id(10L).code("VT").expiryPolicyVersion(1L).expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(30).build();
    }

    InvHeader header() {
        return InvHeader.builder().id(100L).transaction("GR").transDate(now.plusSeconds(86400)).build();
    }

    @Test
    void headerOnlySaveRecalculatesPersistedLinesAndSubmitFreezesSnapshot() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), now);
        stub(line, item());
        service.validateDraft(context, header(), false, true);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 11, 10)));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(true);
        InOrder order = inOrder(locks, items, writer);
        order.verify(locks)
                .acquireItemLocksUntilTransactionCompletion(List.of(RedisLockService.LockKeyBuilder.itemId(137L, 10L)));
        order.verify(items).findItemDTOByIds(137L, Set.of(10L));
        order.verify(writer).updateExpirySnapshots(context, List.of(line));
    }

    @Test
    void stalePersistedRowBlocksEvenWithoutDetailPayloadAndRefreshIsExplicit() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), now);
        ItemDTO latest = item();
        latest.setExpiryDays(60);
        latest.setExpiryPolicyVersion(2L);
        stub(line, latest);
        assertThatThrownBy(() -> service.validateDraft(context, header(), false, false))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(writer);
        service.validateDraft(context, header(), true, false);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("policyVersion")).isEqualTo(2L);
    }

    @Test
    void unchangedSnapshotDoesNotWriteOrIncrementVersionAgain() {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), header().getTransDate());
        stub(line, item());
        service.validateDraft(context, header(), false, false);
        verifyNoInteractions(writer);
    }

    @Test
    void unchangedSnapshotReadFromJsonDoesNotWriteAgain() throws Exception {
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), header().getTransDate());
        line.getData().put("serialPolicy", Map.of("managed", true, "version", 1));
        ObjectMapper mapper = new ObjectMapper();
        line.setData(mapper.readValue(mapper.writeValueAsString(line.getData()), new TypeReference<>() {
        }));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("policyVersion")).isInstanceOf(Integer.class);
        stub(line, item());

        service.validateDraft(context, header(), false, false);

        verifyNoInteractions(writer);
        assertThat(line.getData().get("serialPolicy")).isEqualTo(Map.of("managed", true, "version", 1));
    }

    @Test
    void issueAndCancelNeverReapplyReceiptPolicy() {
        InvHeader header = header();
        header.setTransaction("GI");
        service.validateDraft(context, header, false, true);
        header.setTransaction("GR");
        header.setRefType("DOCUMENT-CANCEL");
        service.validateDraft(context, header, false, true);
        verifyNoInteractions(transactions, items, writer, locks);
    }
}

package com.xdp.inv.service;

import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ManualLotAutoReceiptTest {

    private final ManualLotReceiptCustomRepo repo = mock(ManualLotReceiptCustomRepo.class);
    private final RedisLockService locks = mock(RedisLockService.class);
    private final ManualLotReceiptResolver resolver = new ManualLotReceiptResolver(repo, locks);
    private final Instant date = Instant.parse("2026-10-10T05:00:00Z");
    private final RequestContext context = RequestContext.builder().companyId(137L).requester("tester").requestTime(date).build();

    @Test
    void oneHundredSourceLinesWithSameScopeAndNullDatesKeepSeparateLots() {
        List<InvTransactionDTO> lines = LongStream.rangeClosed(1, 100).mapToObj(this::line).toList();
        AtomicInteger generated = new AtomicInteger();
        ManualLotReceiptResolver.ReceiptBatch batch = resolver.prepare(context, header(true), lines,
                line -> "AUTO-" + generated.incrementAndGet());
        assertThat(batch.catalogInserts()).hasSize(100);
        assertThat(generated.get()).isEqualTo(100);
        assertThat(lines).extracting(InvTransactionDTO::getSelectedLotCatalogId).doesNotHaveDuplicates();
        verifyNoInteractions(repo, locks);
        for (InvTransactionDTO line : lines) {
            resolver.resolve(context, header(true), line, movement(), batch);
        }
        verifyNoInteractions(repo);
        assertThat(batch.bindings()).hasSize(100);
        assertThat(batch.masters()).hasSize(100).allSatisfy(master -> {
            assertThat(master.getAvailable()).isEqualByComparingTo("1");
            assertThat(master.getExpiredDate()).isNull();
        });
        assertThat(batch.catalogUpdates()).isEmpty();
        assertThat(batch.bindings()).extracting(value -> value.binding().getFirstTransactionId())
                .containsExactlyElementsOf(lines.stream().map(InvTransactionDTO::getId).toList());
    }

    @Test
    void explicitlySelectedCatalogStillUsesBatchLookupWithoutGeneratingAnotherOne() {
        InvTransactionDTO line = line(1L);
        line.setSelectedLotCatalogId(50L);
        LotCatalog catalog = LotCatalog.builder().companyId(137L).id(50L).code("EXISTING")
                .validFrom(date.minusSeconds(1)).validTo(date.plusSeconds(86400)).status(1).build();
        when(repo.findReceiptCatalogs(context, Set.of(50L))).thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        ManualLotReceiptResolver.ReceiptBatch batch = resolver.prepare(context, header(true), List.of(line),
                value -> { throw new AssertionError("No new code expected"); });
        assertThat(line.getSelectedLotCatalogId()).isEqualTo(50L);
        assertThat(batch.catalogInserts()).isEmpty();
        verify(repo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(repo);
    }

    @Test
    void identicalManufactureAndExpiryDatesDoNotIdentifyTheSameLot() {
        InvTransactionDTO first = line(1L);
        InvTransactionDTO second = line(2L);
        ItemDTO item = ItemDTO.builder().id(10L).code("A").expiryManaged(true)
                .expiryCalculationMethod("MANUFACTURE_DATE").expiryDays(30).build();
        for (InvTransactionDTO line : List.of(first, second)) {
            line.setManufacturedAt(date.minusSeconds(86400));
            ReceiptExpiryPolicy.capture(line, null, item, date);
            ReceiptExpiryPolicy.freeze(line);
        }
        AtomicInteger generated = new AtomicInteger();
        ManualLotReceiptResolver.ReceiptBatch batch = resolver.prepare(context, header(true), List.of(first, second),
                value -> "NEW-" + generated.incrementAndGet());
        assertThat(first.getSelectedLotCatalogId()).isNotEqualTo(second.getSelectedLotCatalogId());
        assertThat(batch.catalogInserts()).hasSize(2).allSatisfy(catalog -> {
            assertThat(catalog.getManufacturedAt()).isEqualTo(first.getManufacturedAt());
            assertThat(catalog.getExpiredAt()).isEqualTo(first.getExpiredAt());
        });
        verifyNoInteractions(repo, locks);
    }

    @Test
    void differentSourceHeadersKeepSeparateLotsEvenWhenTheirDatesMatch() {
        AtomicInteger generated = new AtomicInteger();
        InvTransactionDTO first = line(1L);
        InvTransactionDTO second = line(2L);
        InvHeaderDTO next = header(true);
        next.setId(1001L);
        next.setCode("GR-NEXT");
        resolver.prepare(context, header(true), List.of(first), value -> "NEW-" + generated.incrementAndGet());
        resolver.prepare(context, next, List.of(second), value -> "NEW-" + generated.incrementAndGet());
        assertThat(first.getSelectedLotCatalogId()).isNotEqualTo(second.getSelectedLotCatalogId());
        assertThat(generated.get()).isEqualTo(2);
        verifyNoInteractions(repo, locks);
    }

    @Test
    void invalidLaterLineStopsTheWholeBatchBeforeGeneratingAnyCodes() {
        InvTransactionDTO invalid = line(2L);
        invalid.setExpiredAt(date);
        AtomicInteger generated = new AtomicInteger();
        assertThatThrownBy(() -> resolver.prepare(context, header(true), List.of(line(1L), invalid),
                value -> "NEW-" + generated.incrementAndGet())).isInstanceOf(BusinessException.class);
        assertThat(generated.get()).isZero();
        verifyNoInteractions(repo, locks);
    }

    @Test
    void duplicateInternalLineIdsAreRejectedBeforeGeneratingCodes() {
        AtomicInteger generated = new AtomicInteger();
        assertThatThrownBy(() -> resolver.prepare(context, header(true), List.of(line(1L), line(1L)),
                value -> "NEW-" + generated.incrementAndGet())).isInstanceOf(BusinessException.class);
        assertThat(generated.get()).isZero();
        verifyNoInteractions(repo, locks);
    }

    @Test
    void manualModeRequiresASelectionAndNeverSearchesOrCreatesCatalogs() {
        assertThatThrownBy(() -> resolver.prepare(context, header(false), List.of(line(1L)), value -> "FORBIDDEN"))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo, locks);
    }

    @Test
    void automaticCreationRequiresTrustedGrPoSource() {
        InvHeaderDTO ordinaryReceipt = header(true);
        ordinaryReceipt.setTransType("GR");
        InvHeaderDTO otherApplication = header(true);
        otherApplication.setApplication("scm-so-service");
        AtomicInteger generated = new AtomicInteger();
        for (InvHeaderDTO header : List.of(ordinaryReceipt, otherApplication)) {
            assertThatThrownBy(() -> resolver.prepare(context, header, List.of(line(1L)),
                    value -> "FORBIDDEN-" + generated.incrementAndGet())).isInstanceOf(BusinessException.class);
        }
        assertThat(generated.get()).isZero();
        verifyNoInteractions(repo, locks);
    }

    private InvTransactionDTO line(long id) {
        InvTransactionDTO line = InvTransactionDTO.builder().id(id).itemId(10L).itemCode("A").siteId(20L)
                .warehouseId(30L).useManualLot(true).build();
        ReceiptExpiryPolicy.capture(line, null, ItemDTO.builder().id(10L).code("A").expiryManaged(false).build(), date);
        ReceiptExpiryPolicy.freeze(line);
        return line;
    }

    private InvHeaderDTO header(boolean auto) {
        return InvHeaderDTO.builder().id(1000L).code("GR-AUTO").transaction("GR").transType("GR-PO")
                .application("scm-po-service").transDate(date).syncAuto(auto).build();
    }

    private static LotMasterDTO movement() {
        return LotMasterDTO.builder().companyId(137L).itemId(10L).siteId(20L).warehouseId(30L)
                .unit("EA").quantity(BigDecimal.ONE).available(BigDecimal.ONE).unitCost(BigDecimal.ONE)
                .totalAmount(BigDecimal.ONE).build();
    }
}

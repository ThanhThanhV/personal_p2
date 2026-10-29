package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotExpiryAmendmentRequest;
import com.xdp.inv.dto.response.LotExpiryAmendmentResponse;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotExpiryAmendmentServiceTest {

    @Mock LotCatalogRepo catalogRepo;
    @Mock LotMasterRepo lotMasterRepo;
    @Mock LotHistoryRepo lotHistoryRepo;
    @Mock RedisLockService redisLockService;

    LotExpiryAmendmentService service;

    @BeforeEach
    void setUp() {
        service = new LotExpiryAmendmentService(
                catalogRepo, lotMasterRepo, lotHistoryRepo, redisLockService,
                mock(EntityManager.class));
    }

    @Test
    void updatesCatalogAndMasterTogetherAndWritesAuditHistory() {
        LotCatalog catalog = catalog();
        LotMaster lot = lot();
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(catalog));
        when(lotMasterRepo.findByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(Optional.of(lot));
        when(lotMasterRepo.getById(1L, 20L)).thenReturn(Optional.of(lot));
        Instant nextExpiry = Instant.parse("2028-01-01T00:00:00Z");

        LotExpiryAmendmentResponse result = service.amend(RequestContext.of(1L, "qa-user"), 10L,
                new LotExpiryAmendmentRequest(nextExpiry, "QA certificate"));

        assertThat(catalog.getExpiredAt()).isEqualTo(nextExpiry);
        assertThat(lot.getExpiredDate()).isEqualTo(nextExpiry);
        assertThat(result.oldCatalogExpiredAt()).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(result.oldLotExpiredDate()).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"));
        ArgumentCaptor<LotHistory> history = ArgumentCaptor.forClass(LotHistory.class);
        verify(lotHistoryRepo).save(history.capture());
        assertThat(history.getValue().getAction()).isEqualTo("EXPIRY_AMENDMENT");
        assertThat(history.getValue().getOldData())
                .containsEntry("oldCatalogExpiredAt", "2027-01-01T00:00:00Z")
                .containsEntry("oldLotExpiredDate", "2027-01-01T00:00:00Z")
                .containsEntry("newExpiredAt", "2028-01-01T00:00:00Z")
                .containsEntry("reason", "QA certificate");
        verify(redisLockService).acquireItemLocksUntilTransactionCompletion(any());
    }

    @Test
    void rejectsExpiryNotAfterReceiptDate() {
        LotCatalog catalog = catalog();
        LotMaster lot = lot();
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(catalog));
        when(lotMasterRepo.findByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(Optional.of(lot));
        when(lotMasterRepo.getById(1L, 20L)).thenReturn(Optional.of(lot));

        assertThatThrownBy(() -> service.amend(RequestContext.of(1L, "qa-user"), 10L,
                new LotExpiryAmendmentRequest(
                        Instant.parse("2026-09-01T00:00:00Z"), "invalid")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void requiresExistingMasterInsteadOfEditingUnusedCatalogThroughAmendment() {
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(catalog()));
        when(lotMasterRepo.findByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.amend(RequestContext.of(1L, "qa-user"), 10L,
                new LotExpiryAmendmentRequest(
                        Instant.parse("2028-01-01T00:00:00Z"), "unused")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void supportsInitiallyNullExpiryAndPreservesNullOldValuesInAudit() {
        LotCatalog catalog = catalog();
        catalog.setExpiredAt(null);
        LotMaster lot = lot();
        lot.setExpiredDate(null);
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(catalog));
        when(lotMasterRepo.findByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(Optional.of(lot));
        when(lotMasterRepo.getById(1L, 20L)).thenReturn(Optional.of(lot));
        Instant nextExpiry = Instant.parse("2028-01-01T00:00:00Z");

        LotExpiryAmendmentResponse result = service.amend(RequestContext.of(1L, "qa-user"), 10L,
                new LotExpiryAmendmentRequest(nextExpiry, "Bổ sung hạn dùng từ QA"));

        assertThat(result.oldCatalogExpiredAt()).isNull();
        assertThat(result.oldLotExpiredDate()).isNull();
        assertThat(catalog.getExpiredAt()).isEqualTo(nextExpiry);
        assertThat(lot.getExpiredDate()).isEqualTo(nextExpiry);
        ArgumentCaptor<LotHistory> history = ArgumentCaptor.forClass(LotHistory.class);
        verify(lotHistoryRepo).save(history.capture());
        assertThat(history.getValue().getOldData())
                .containsEntry("oldCatalogExpiredAt", null)
                .containsEntry("oldLotExpiredDate", null);
    }

    @Test
    void amendsByLotIdUsingTheSameCatalogAndMasterUpdate() {
        LotCatalog catalog = catalog();
        LotMaster lot = lot();
        when(lotMasterRepo.getById(1L, 20L)).thenReturn(Optional.of(lot));
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(catalog));
        Instant nextExpiry = Instant.parse("2028-02-01T00:00:00Z");

        LotExpiryAmendmentResponse result = service.amendByLotId(RequestContext.of(1L, "qa-user"), 20L,
                new LotExpiryAmendmentRequest(nextExpiry, "Gia hạn theo QA"));

        assertThat(result.catalogId()).isEqualTo(10L);
        assertThat(result.lotId()).isEqualTo(20L);
        assertThat(catalog.getExpiredAt()).isEqualTo(nextExpiry);
        assertThat(lot.getExpiredDate()).isEqualTo(nextExpiry);
        verify(catalogRepo).save(catalog);
        verify(lotMasterRepo).save(lot);
        verify(redisLockService).acquireItemLocksUntilTransactionCompletion(any());
    }

    @Test
    void rejectsAmendmentByLotIdForAutoOrLegacyLotWithoutCatalog() {
        LotMaster lot = lot();
        lot.setLotCatalogId(null);
        when(lotMasterRepo.getById(1L, 20L)).thenReturn(Optional.of(lot));

        assertThatThrownBy(() -> service.amendByLotId(RequestContext.of(1L, "qa-user"), 20L,
                new LotExpiryAmendmentRequest(
                        Instant.parse("2028-01-01T00:00:00Z"), "Không có catalog")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsClearingExistingExpiryBackToNull() {
        LotCatalog catalog = catalog();
        LotMaster lot = lot();
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(catalog));
        when(lotMasterRepo.findByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(Optional.of(lot));
        when(lotMasterRepo.getById(1L, 20L)).thenReturn(Optional.of(lot));

        assertThatThrownBy(() -> service.amend(RequestContext.of(1L, "qa-user"), 10L,
                new LotExpiryAmendmentRequest(null, "Không được xóa hạn")))
                .isInstanceOf(BusinessException.class);
    }

    private static LotCatalog catalog() {
        return LotCatalog.builder()
                .id(10L).companyId(1L).code("LOT-01").normalizedCode("LOT-01")
                .manufacturedAt(Instant.parse("2026-08-01T00:00:00Z"))
                .expiredAt(Instant.parse("2027-01-01T00:00:00Z"))
                .status(1).build();
    }

    private static LotMaster lot() {
        return LotMaster.builder()
                .id(20L).companyId(1L).lotCatalogId(10L)
                .itemId(100L).siteId(200L).warehouseId(300L)
                .receiverDate(Instant.parse("2026-09-01T00:00:00Z"))
                .expiredDate(Instant.parse("2027-01-01T00:00:00Z"))
                .available(BigDecimal.TEN).unitCost(BigDecimal.ONE)
                .totalAmount(BigDecimal.TEN).unit("EA").status(1).build();
    }
}

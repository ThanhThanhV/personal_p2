package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotCatalogRequest;
import com.xdp.inv.dto.response.LotCatalogResponse;
import com.xdp.inv.dto.search.LotCatalogSearch;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotBindingRepo;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotCatalogManagementServiceTest {

    @Mock LotCatalogRepo catalogRepo;
    @Mock LotBindingRepo bindingRepo;
    @Mock ItemRepo itemRepo;
    @Mock WarehouseRepo warehouseRepo;
    @Mock WarehouseLocationRepo locationRepo;

    LotCatalogManagementService service;

    @BeforeEach
    void setUp() {
        service = new LotCatalogManagementService(
                catalogRepo, bindingRepo, itemRepo, warehouseRepo, locationRepo, mock(RedisLockService.class),
                mock(EntityManager.class));
    }

    @Test
    void createKeepsExactTimestampRangeAndNormalizesCode() {
        LotCatalogRequest request = request();
        when(catalogRepo.saveAndFlush(any(LotCatalog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        LotCatalogResponse result = service.create(RequestContext.of(1L, "tester"), request);

        assertThat(result.code()).isEqualTo("LOT-01");
        assertThat(result.validFrom()).isEqualTo(Instant.parse("2026-09-15T08:15:00Z"));
        assertThat(result.validTo()).isEqualTo(Instant.parse("2026-10-15T08:15:00Z"));
    }

    @Test
    void differentCatalogCodesMayUseTheSameTimeRange() {
        when(catalogRepo.saveAndFlush(any(LotCatalog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        LotCatalogRequest first = request();
        LotCatalogRequest second = request();
        second.setCode("LOT-02");

        assertThat(service.create(RequestContext.of(1L, "tester"), first).validFrom())
                .isEqualTo(service.create(RequestContext.of(1L, "tester"), second).validFrom());
    }

    @Test
    void emptyOrReversedRangeIsRejected() {
        LotCatalogRequest request = request();
        request.setValidTo(request.getValidFrom());

        assertThatThrownBy(() -> service.create(RequestContext.of(1L, "tester"), request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void codeWithWhitespaceUnicodeOrSpecialCharactersIsRejected() {
        for (String invalidCode : List.of("LOT 01", "LÔ-01", "LOT@01")) {
            LotCatalogRequest invalid = request();
            invalid.setCode(invalidCode);
            assertThatThrownBy(() -> service.create(RequestContext.of(1L, "tester"), invalid))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void usedCatalogCannotChangeIdentityTimestamps() {
        LotCatalog existing = LotCatalog.builder()
                .id(10L).companyId(1L).code("lot-01").normalizedCode("LOT-01")
                .validFrom(Instant.parse("2026-09-15T08:15:00Z"))
                .validTo(Instant.parse("2026-10-15T08:15:00Z"))
                .status(1).build();
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(existing));
        when(bindingRepo.existsByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(true);
        LotCatalogRequest request = request();
        request.setValidTo(Instant.parse("2026-11-15T08:15:00Z"));
        request.setStatus(1);

        assertThatThrownBy(() -> service.update(RequestContext.of(1L, "tester"), 10L, request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void searchMergesSingleAndMultiValueFiltersWithoutDuplicates() {
        Pageable pageable = Pageable.unpaged();
        when(catalogRepo.search(eq(1L), eq(true), eq("LOT"), eq(true),
                eq(List.of(1, 0)), eq(pageable))).thenReturn(Page.empty());

        service.search(RequestContext.of(1L, "tester"), " lot ", 1, List.of(0, 1), pageable);

        verify(catalogRepo).search(1L, true, "LOT", true, List.of(1, 0), pageable);
    }

    @Test
    void payloadSearchDelegatesKeywordAndStatusFilters() {
        Pageable pageable = Pageable.unpaged();
        LotCatalogSearch search = LotCatalogSearch.builder()
                .keyword(" LOT ")
                .status(1)
                .statuses(List.of(0, 1))
                .build();
        when(catalogRepo.search(eq(1L), eq(true), eq("LOT"), eq(true),
                eq(List.of(1, 0)), eq(pageable))).thenReturn(Page.empty());

        service.search(RequestContext.of(1L, "tester"), search, pageable);

        verify(catalogRepo).search(1L, true, "LOT", true, List.of(1, 0), pageable);
    }

    @Test
    void nullPayloadSearchesWithoutFilters() {
        Pageable pageable = Pageable.unpaged();
        when(catalogRepo.search(eq(1L), eq(false), eq(""), eq(false),
                eq(List.of(-1)), eq(pageable))).thenReturn(Page.empty());

        service.search(RequestContext.of(1L, "tester"), (LotCatalogSearch) null, pageable);

        verify(catalogRepo).search(1L, false, "", false, List.of(-1), pageable);
    }

    @Test
    void searchRejectsUnknownStatusInsideMultiValueFilter() {
        assertThatThrownBy(() -> service.search(RequestContext.of(1L, "tester"), null,
                null, List.of(1, 99), Pageable.unpaged()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void createOnlyAcceptsStatusZeroOrOne() {
        LotCatalogRequest request = request();
        request.setStatus(2);
        assertThatThrownBy(() -> service.create(RequestContext.of(1L, "tester"), request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void databaseDuplicateRaceIsMappedToBusinessError() {
        when(catalogRepo.saveAndFlush(any(LotCatalog.class)))
                .thenThrow(new DataIntegrityViolationException("lot_catalog_uq_company_code"));

        assertThatThrownBy(() -> service.create(RequestContext.of(1L, "tester"), request()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void inactiveHistoricalBindingStillMakesCatalogIdentityImmutable() {
        LotCatalog existing = LotCatalog.builder()
                .id(10L).companyId(1L).code("lot-01").normalizedCode("LOT-01")
                .validFrom(Instant.parse("2026-09-15T08:15:00Z"))
                .validTo(Instant.parse("2026-10-15T08:15:00Z"))
                .status(1).build();
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(existing));
        when(bindingRepo.existsByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(true);
        LotCatalogRequest changed = request();
        changed.setCode("LOT-CHANGED");
        changed.setStatus(1);

        assertThatThrownBy(() -> service.update(RequestContext.of(1L, "tester"), 10L, changed))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void usedCatalogAlsoRejectsCaseOnlyCodeChange() {
        LotCatalog existing = LotCatalog.builder()
                .id(10L).companyId(1L).code("lot-01").normalizedCode("LOT-01")
                .validFrom(Instant.parse("2026-09-15T08:15:00Z"))
                .validTo(Instant.parse("2026-10-15T08:15:00Z"))
                .status(1).build();
        when(catalogRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(existing));
        when(bindingRepo.existsByCompanyIdAndLotCatalogId(1L, 10L)).thenReturn(true);
        LotCatalogRequest changedCase = request();
        changedCase.setCode("LOT-01");
        changedCase.setStatus(1);

        assertThatThrownBy(() -> service.update(
                RequestContext.of(1L, "tester"), 10L, changedCase))
                .isInstanceOf(BusinessException.class);
    }

    private static LotCatalogRequest request() {
        LotCatalogRequest request = new LotCatalogRequest();
        request.setCode("lot-01");
        request.setValidFrom(Instant.parse("2026-09-15T08:15:00Z"));
        request.setValidTo(Instant.parse("2026-10-15T08:15:00Z"));
        return request;
    }
}

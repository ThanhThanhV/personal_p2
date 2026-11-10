package com.xdp.inv.service;



import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.search.WarehouseReferenceSearch;
import com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WarehouseReferenceServiceTest {

    @Mock WarehouseRepo repo;
    @InjectMocks WarehouseService service;

    private final RequestContext context = RequestContext.of(10L, "reader");

    @Test
    void jsonPermissionDefaultsToFalseAndAcceptsExplicitTrue() throws Exception {
        ObjectMapper mapper = new ObjectMapper();

        WarehouseReferenceSearch defaultRequest = mapper.readValue(
                "{\"locationCodes\":[\"BIN-1\"]}", WarehouseReferenceSearch.class);
        WarehouseReferenceSearch restrictedRequest = mapper.readValue(
                "{\"locationCodes\":[\"BIN-1\"],\"isPermission\":true}",
                WarehouseReferenceSearch.class);

        assertThat(defaultRequest.isPermission()).isFalse();
        assertThat(restrictedRequest.isPermission()).isTrue();
        assertThat(mapper.writeValueAsString(defaultRequest)).contains("\"isPermission\":false");
        assertThat(mapper.readTree(mapper.writeValueAsString(defaultRequest)).has("permission")).isFalse();
    }

    @Test
    void resolveBySitesCombinesLocationIdsAndCodesAndDefaultsPermissionToFalse() {
        WarehouseReferenceSearch request = new WarehouseReferenceSearch();
        request.setSiteIds(Set.of(20L, -1L));
        request.setLocationIds(Set.of(30L, -1L));
        request.setLocationCodes(Set.of("BIN-2", "#"));
        WarehouseReferenceDTO row = new WarehouseReferenceDTO(
                20L, "SITE", "Site", 21L, "WH", "Warehouse", 30L, "BIN-1", "Bin 1");
        when(repo.findWarehouseSiteLocations(10L, "reader", Set.of(20L),
                Set.of(30L), Set.of("BIN-2"), false, PageRequest.of(0, 401)))
                .thenReturn(List.of(row));

        WarehouseReferenceDTO warehouseReference = new WarehouseReferenceDTO(
                20L, "SITE", "Site", 21L, "WH", "Warehouse", 21L, "WH", "Warehouse");
        when(repo.findWarehouseReferences(10L, "reader", Set.of(20L),
                Set.of(30L), Set.of("BIN-2"), false, PageRequest.of(0, 401)))
                .thenReturn(List.of(warehouseReference));

        assertThat(service.listBySitesAndLocations(context, request))
                .containsExactly(row, warehouseReference);
    }

    @Test
    void listByLocationsDoesNotRequireSiteAndAppliesSitePermissionWhenRequested() {
        WarehouseReferenceSearch request = new WarehouseReferenceSearch();
        request.setLocationCodes(Set.of("BIN-1"));
        request.setIsPermission(true);

        service.listByLocations(context, request);

        verify(repo).findWarehouseSiteLocations(10L, "reader", Set.of(-1L),
                Set.of(-1L), Set.of("BIN-1"), true, PageRequest.of(0, 401));
    }

    @Test
    void resolveRequiresSiteIdsOnlyForFirstEndpoint() {
        WarehouseReferenceSearch request = new WarehouseReferenceSearch();
        request.setLocationIds(Set.of(30L));

        assertThatThrownBy(() -> service.listBySitesAndLocations(context, request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo);
    }

    @Test
    void resolveRejectsMissingLocationFilter() {
        WarehouseReferenceSearch request = new WarehouseReferenceSearch();
        request.setSiteIds(Set.of(20L));
        request.setLocationCodes(Set.of("#", " "));

        assertThatThrownBy(() -> service.listBySitesAndLocations(context, request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo);
    }

    @Test
    void resolveRejectsMoreThanTwoHundredIdentifiers() {
        WarehouseReferenceSearch request = new WarehouseReferenceSearch();
        request.setLocationIds(LongStream.rangeClosed(1, 201).boxed().collect(Collectors.toSet()));

        assertThatThrownBy(() -> service.listByLocations(context, request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo);
    }
}

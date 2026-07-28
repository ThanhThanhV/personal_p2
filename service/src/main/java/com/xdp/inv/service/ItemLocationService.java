package com.xdp.inv.service;

import com.xdp.inv.dto.response.ItemLocationHistoryViewDTO;
import com.xdp.inv.dto.response.ItemLocationViewDTO;
import com.xdp.inv.dto.search.ItemLocationHistorySearch;
import com.xdp.inv.dto.search.ItemLocationSearch;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.repository.ItemLocationHistoryRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.EntityNotFoundException;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ItemLocationService {

    ItemLocationRepo itemLocationRepo;
    ItemLocationHistoryRepo itemLocationHistoryRepo;

    @Transactional(readOnly = true)
    public Page<ItemLocationViewDTO> search(
            RequestContext context,
            ItemLocationSearch input,
            Pageable pageable
    ) {
        ItemLocationSearch search = input != null ? input : new ItemLocationSearch();
        return itemLocationRepo.searchView(
                context.getCompanyId(), text(search.getKeyword()),
                ids(search.getIds()), ids(search.getSiteIds()), ids(search.getWarehouseIds()),
                ids(search.getLocationIds()), ids(search.getItemIds()), ids(search.getLotIds()),
                texts(search.getSiteCodes()), texts(search.getWarehouseCodes()), texts(search.getLocationCodes()),
                texts(search.getItemCodes()), texts(search.getLotCodes()), texts(search.getLocationTypes()),
                texts(search.getUnits()), statuses(search.getStatuses()),
                !Boolean.FALSE.equals(search.getIncludeWithoutLot()), Boolean.TRUE.equals(search.getIncludeZero()),
                pageable(pageable)
        ).map(ItemLocationViewDTO::from);
    }

    @Transactional(readOnly = true)
    public ItemLocationViewDTO getById(RequestContext context, Long id) {
        ItemLocationSearch search = ItemLocationSearch.builder()
                .ids(Set.of(id))
                .includeWithoutLot(true)
                .includeZero(true)
                .build();
        return search(context, search, PageRequest.of(0, 1)).stream().findFirst()
                .orElseThrow(() -> new EntityNotFoundException(ItemLocation.class, id));
    }

    @Transactional(readOnly = true)
    public Page<ItemLocationHistoryViewDTO> searchHistory(
            RequestContext context,
            ItemLocationHistorySearch input,
            Pageable pageable
    ) {
        ItemLocationHistorySearch search = input != null ? input : new ItemLocationHistorySearch();
        Instant transDateFrom = search.getTransDateFrom();
        Instant transDateTo = search.getTransDateTo();
        Boolean cancelled = search.getCancelled();

        return itemLocationHistoryRepo.searchView(
                context.getCompanyId(), text(search.getKeyword()),
                ids(search.getIds()), ids(search.getItemLocationIds()), ids(search.getSiteIds()),
                ids(search.getWarehouseIds()), ids(search.getLocationIds()), ids(search.getItemIds()),
                ids(search.getLotIds()), ids(search.getInvHeaderIds()), ids(search.getInvTransactionIds()),
                texts(search.getSiteCodes()), texts(search.getWarehouseCodes()), texts(search.getLocationCodes()),
                texts(search.getItemCodes()), texts(search.getLotCodes()), texts(search.getTransTypes()),
                texts(search.getCommands()), texts(search.getActions()),
                transDateFrom != null, transDateFrom != null ? transDateFrom : Instant.EPOCH,
                transDateTo != null, transDateTo != null ? transDateTo : Instant.EPOCH,
                cancelled != null, cancelled != null ? cancelled : Boolean.FALSE,
                statuses(search.getStatuses()), pageable(pageable)
        ).map(ItemLocationHistoryViewDTO::from);
    }

    @Transactional(readOnly = true)
    public ItemLocationHistoryViewDTO getHistoryById(RequestContext context, Long id) {
        ItemLocationHistorySearch search = ItemLocationHistorySearch.builder()
                .ids(Set.of(id))
                .build();

        return searchHistory(context, search, PageRequest.of(0, 1)).stream().findFirst()
                .orElseThrow(() -> new EntityNotFoundException(ItemLocationHistory.class, id));
    }

    @Transactional(readOnly = true)
    public Page<ItemLocationHistoryViewDTO> getHistories(
            RequestContext context,
            Long itemLocationId,
            Pageable pageable
    ) {
        // Kiểm tra tenant trước để không biến một ID của tenant khác thành bộ lọc hợp lệ.
        getById(context, itemLocationId);
        return searchHistory(
                context,
                ItemLocationHistorySearch.builder()
                        .itemLocationIds(Set.of(itemLocationId))
                        .build(),
                pageable
        );
    }

    private Pageable pageable(Pageable pageable) {
        return pageable != null ? pageable : PageRequest.of(0, 20);
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private Set<Long> ids(Set<Long> values) {
        return values == null || values.isEmpty() ? Set.of(-1L) : values;
    }

    private Set<Integer> statuses(Set<Integer> values) {
        return values == null || values.isEmpty() ? Set.of(-1) : values;
    }

    private Set<String> texts(Set<String> values) {
        return values == null || values.isEmpty() ? Set.of("#") : values;
    }
}

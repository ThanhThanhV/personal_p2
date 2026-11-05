package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mobile.dto.response.MobileItemLotResponse;
import com.xdp.inv.mobile.dto.response.MobileScanResponse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.record.ItemRecords;
import com.xdp.md.sdk.dto.record.StorageRecords;
import com.xdp.md.sdk.dto.request.ItemRequests;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class CommonMobileService {

    final MdInventoryCatalog mdCatalog;
    final LotMasterRepo lotMasterRepo;
    final ItemWarehouseService itemWarehouseService;
    final LotService lotService;
    final WarehouseSharedService warehouseSharedService;
    final SiteSharedService siteSharedService;
    final ItemSharedService itemSharedService;
    public MobileItemLotResponse getItemLot(RequestContext context, String code, Pageable pageable) {

        MobileItemLotResponse result = new MobileItemLotResponse();
        ItemDTO item = mdCatalog.itemsByCodes(context, Set.of(code)).get(code);
        if (item != null) {
            result.setItem(item);
            LotSearch search = new LotSearch();
            search.setKeyword(code);
            Page<LotMasterResponse> data = lotService.search(context, search, pageable);
            result.setData(data);
        }
        return result;
    }

    public MobileScanResponse scanQR(RequestContext context, String code, Pageable pageable) {

        MobileScanResponse result = new MobileScanResponse();

        // return if search by item code
        ItemDTO item = mdCatalog.itemsByCodes(context, Set.of(code)).get(code);
        if (item != null) {
            ItemWarehouseSearch filter = new ItemWarehouseSearch();
            filter.setItemCodes(Set.of(code));
            Page<ItemWarehouseResponse> data = itemWarehouseService.search(context, filter, pageable);
            result.setType("item");
            result.setData(data);
            return result;
        }

        // return if search by lot code
        LotMaster lot = lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), code).orElse(null);
        if (lot != null) {
            result.setType("lot");
            result.setData(lot.getId());
            return result;
        }

        return result;
    }

    public List<WarehouseDTO> getAllWarehouse(RequestContext context) {
        return warehouseSharedService.list(context.getCompanyId(), context.getRequester(), StorageRequests.SearchRequest.all());
    }

    public Page<SiteDTO> siteSearch(RequestContext context, BasicSearch search, Pageable pageable) {
        StorageRequests.SearchRequest request = new StorageRequests.SearchRequest(search.getKeyword(), search.getStatus(),
                null, null, null, null, null, null, null, null, false, false,
                pageable.getPageNumber(), pageable.getPageSize());
        StorageRecords.PageRecord<SiteDTO> page = siteSharedService.search(
                context.getCompanyId(), context.getRequester(), request);
        return new PageImpl<>(page.content(), pageable, page.totalElements());
    }

    public Page<LotMasterResponse> search(RequestContext context, LotSearch search, Pageable pageable) {
        // redirect to web service
        return lotService.search(context, search, pageable);
    }

    public List<WarehouseDTO> getWarehouseByUser(RequestContext context) {
        StorageRequests.SearchRequest request = new StorageRequests.SearchRequest(null, 1, null, null, null, null,
                null, null, null, null, false, true, 0, 500);
        return warehouseSharedService.list(context.getCompanyId(), context.getRequester(), request);
    }

    public Page<ItemDTO> findSearch(RequestContext context, ItemSearch search, Pageable pageable) {
        ItemRequests.SearchRequest request = new ItemRequests.SearchRequest(
                "#".equals(search.getKeyword()) ? null : search.getKeyword(), search.getStatus(),
                ids(search.getGoodsTypeIds()), ids(search.getGoodsGroupIds()), strings(search.getUnits()),
                pageable.getPageNumber(), pageable.getPageSize(), ids(search.getGoodsOriginIds()),
                ids(search.getGoodsPropertyIds()), strings(search.getPricingMethods()), strings(search.getAccountIds()));
        ItemRecords.PageRecord page = itemSharedService.searchV2(context.getCompanyId(), context.getRequester(), request);
        return new PageImpl<>(page.content(), pageable, page.total());
    }

    private static Set<Long> ids(Set<Long> values) {
        return values == null || values.contains(-1L) ? Set.of() : values;
    }

    private static Set<String> strings(Set<String> values) {
        return values == null || values.contains("#") ? Set.of() : values;
    }
}

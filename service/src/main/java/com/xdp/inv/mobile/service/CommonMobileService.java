package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.mobile.dto.response.MobileItemLotResponse;
import com.xdp.inv.mobile.dto.response.MobileScanResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.*;
// import com.xdp.inv.wms.operation.service.WmsSerialService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class CommonMobileService {

    final ItemRepo itemRepo;
    final LotMasterRepo lotMasterRepo;
    final ItemWarehouseService itemWarehouseService;
    final LotService lotService;
    final WarehouseService warehouseService;
    final SiteService siteService;
    final ItemService itemService;
    // final WmsSerialService wmsSerialService;

//    public void serial(RequestContext context, Long invId, String type){
//        if ("GI".equals(type)){
//            wmsSerialService.processConfirmIssue(context, invId);
//        }else {
//            wmsSerialService.processConfirmReceipt(context, invId);
//        }
//    }

    public MobileItemLotResponse getItemLot(RequestContext context, String code, Pageable pageable) {

        MobileItemLotResponse result = new MobileItemLotResponse();
        Item item = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), code).orElse(null);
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
        Item item = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), code).orElse(null);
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

    public List<WarehouseResponse> getAllWarehouse(RequestContext context) {
        // redirect to web service
        return warehouseService.getAllWarehouse(context);
    }

    public Page<Site> siteSearch(RequestContext context, BasicSearch search, Pageable pageable) {
        // redirect to web service
        return siteService.siteSearch(context, search, pageable);
    }

    public Page<LotMasterResponse> search(RequestContext context, LotSearch search, Pageable pageable) {
        // redirect to web service
        return lotService.search(context, search, pageable);
    }

    public List<WarehouseDTO> getWarehouseByUser(RequestContext context) {
        // redirect to web service
        return warehouseService.getWarehouseByUser(context);
    }

    public Page<ItemDTO> findSearch(RequestContext context, ItemSearch search, Pageable pageable) {
        // redirect to web service
        return itemService.findSearch(context, search, pageable);
    }

}

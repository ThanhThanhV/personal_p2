package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.mobile.dto.response.MobileScanResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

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

    public MobileScanResponse scanQR(RequestContext context, String code, Pageable pageable) {

        MobileScanResponse result = new MobileScanResponse();

        Item item = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), code).orElse(null);
        if (item != null) {
            ItemWarehouseSearch filter = new ItemWarehouseSearch();
            filter.setItemCodes(Set.of(code));
            Page<ItemWarehouseResponse> data = itemWarehouseService.search(context, filter, pageable);
            result.setType("item");
            result.setData(data);
            return result;
        }

        LotMaster lot = lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), code).orElse(null);
        if (lot != null) {
            LotSearch filter = new LotSearch();
            filter.setLotCodes(Set.of(code));
            Page<LotMasterResponse> data = lotService.search(context, filter, pageable);
            result.setType("lot");
            result.setData(data);
            return result;
        }

        return result;
    }


}

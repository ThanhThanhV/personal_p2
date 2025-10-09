package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.dto.request.LotTransactionTransferRequest;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotTransactionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("item-warehouse")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemWarehouseController", description = "Item Warehouse Controller")
public class ItemWarehouseController {

    final ItemWarehouseService service;

    @GetMapping("/find-by-item")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> findByItemId(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param ItemId") @RequestParam(value = "itemId") Long itemId,
            @Parameter(description = "Param Status") @RequestParam(value = "status", defaultValue = "-1") Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.findByItemId(RequestContext.of(cid, uid), itemId, status).toList());
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}

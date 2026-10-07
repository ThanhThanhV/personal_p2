package com.xdp.inv.controller;

import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.SoTransactionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.InfoExchangeDTO;
import com.xdp.scm_inv.sdk.dto.request.ItemSiteContextRequest;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;

import java.util.Map;

import io.swagger.v3.oas.annotations.Operation;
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
    final SoTransactionService soTransactionService;

    @PostMapping("/search")
    @Operation(summary = "Search Data")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemWarehouseSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export")
    @Operation(summary = "Export data from list", description = "Export data from list of DTOs using optimized code generation")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> export(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.export(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-list-by")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getListBy(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getListBy(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-list/stock-unit")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getWarehouseAndStockUnits(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getWarehouseAndStockUnits(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-by-map")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getItemWarehouseDTOByMap(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getItemWarehouseDTOByMap(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/find-by-item")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> findByItemCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param ItemCode") @RequestParam(value = "itemCode") String itemCode,
            @Parameter(description = "Param Status") @RequestParam(value = "status", defaultValue = "-1") Integer status
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.findByItemCode(RequestContext.of(cid, uid), itemCode, status));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-info-exchange")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getInfoExchangeDTO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @RequestBody InfoExchangeDTO DTO
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getInfoExchangeDTO(RequestContext.of(cid, uid), DTO));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-info-exchanges")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getInfoExchangeDTOs(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTOs") @RequestBody List<InfoExchangeDTO> DTOs
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getInfoExchangeDTOs(RequestContext.of(cid, uid), DTOs));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-info-exchanges/by-search")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getInfoExchangeDTOsBySearch(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search Request") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getInfoExchangeDTOsBySearch(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-info-exchanges/by-codes")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getInfoExchangeDTOsByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search Request") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getInfoExchangeDTOsBySearch(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-info-exchanges/by-ids")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getInfoExchangeDTOsByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search Request") @RequestBody ItemWarehouseSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getInfoExchangeDTOsBySearch(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/process-inventory/so-transaction")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processInventoryBySoTransaction(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Request") @RequestBody TransactionRequest<SoTransactionDTO> request
    ) {
        try {
            return ResponseUtils.handlerSuccess(soTransactionService.processInventory(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // -------------------------------------------------------------------------
    // Price data source — context APIs
    // -------------------------------------------------------------------------

    @PostMapping("/get-by-context")
    @Operation(summary = "Get item warehouse data by context (data: itemIds/warehouseIds/siteIds/locationIds)",
            description = "Used as a price data source for the Price Policy data-source config. companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getByContext(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody ItemSiteContextRequest payload
    ) {
        try {
            Map<String, Object> data = payload == null ? null : payload.getData();
            return ResponseUtils.handlerSuccess(service.getItemWarehouseByContext(RequestContext.of(cid, uid), data));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-all")
    @Operation(summary = "List all item warehouse data for the company",
            description = "Returns every item_warehouse row (status=1) for the company, no filter. companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listAll(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-warehouse-codes")
    @Operation(summary = "List item warehouse data, one row per distinct warehouseCode",
            description = "Returns full ItemWarehouseDTO data, deduplicated by warehouseCode. companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listWarehouseCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listWarehouseCodes(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list-item-codes")
    @Operation(summary = "List item warehouse data, one row per distinct itemCode",
            description = "Returns full ItemWarehouseDTO data, deduplicated by itemCode. companyId is taken from the 'cid' header.")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> listItemCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.listItemCodes(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}

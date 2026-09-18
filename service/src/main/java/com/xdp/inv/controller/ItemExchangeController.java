package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/exchange")
@RequiredArgsConstructor
public class ItemExchangeController {

    private final ItemExchangeService itemExchangeService;

    @PostMapping
    @Operation(summary = "Create item exchange rate")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody ItemExchangeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update item exchange rate")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody ItemExchangeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable item exchange rate")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.changeStatus(RequestContext.of(companyId, requester), id, 1));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable item exchange rate")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.changeStatus(RequestContext.of(companyId, requester), id, 0));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get item exchange rate by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Get item exchange configuration history")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findHistory(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(
                    itemExchangeService.findHistory(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/convert")
    @Operation(summary = "Convert quantity between units")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> convertQuantity(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Map<String, Object> request) {
        try {
            String itemCode = request.get("itemCode") != null ? request.get("itemCode").toString() : (request.get("itemId") != null ? request.get("itemId").toString() : null);
            String fromUnit = request.get("fromUnit") != null ? request.get("fromUnit").toString() : null;
            String toUnit = request.get("toUnit") != null ? request.get("toUnit").toString() : null;
            BigDecimal quantity = request.get("quantity") != null ? new BigDecimal(request.get("quantity").toString()) : BigDecimal.ZERO;
            BigDecimal convertedQuantity = itemExchangeService.convertQuantity(RequestContext.of(companyId, requester), itemCode, fromUnit, toUnit, quantity);
            return ResponseUtils.handlerSuccess(Map.of(
                    "originalQuantity", quantity,
                    "convertedQuantity", convertedQuantity,
                    "fromUnit", fromUnit != null ? fromUnit : "",
                    "toUnit", toUnit != null ? toUnit : "",
                    "itemCode", itemCode != null ? itemCode : ""
            ));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/convert-to-all")
    @Operation(summary = "Convert quantity to all available units")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> convertToAllUnits(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Map<String, Object> request) {
        try {
            String itemCode = request.get("itemCode") != null ? request.get("itemCode").toString() : (request.get("itemId") != null ? request.get("itemId").toString() : null);
            String fromUnit = request.get("fromUnit") != null ? request.get("fromUnit").toString() : null;
            BigDecimal quantity = request.get("quantity") != null ? new BigDecimal(request.get("quantity").toString()) : BigDecimal.ZERO;
            Map<String, BigDecimal> result = itemExchangeService.convertToAllUnits(RequestContext.of(companyId, requester), itemCode, quantity, fromUnit);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-by-item-ids")
    @Operation(summary = "Find item exchanges by item IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemIds(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Set<Long> itemIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemIds(RequestContext.of(companyId, requester), itemIds));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-map-by-item-ids")
    @Operation(summary = "Find map item exchanges by item IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByItemIds(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Set<Long> itemIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findMapByItemIds(RequestContext.of(companyId, requester), itemIds));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/get-by-item-ids")
    @Operation(summary = "Get item exchanges by item IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByItemIds(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Set<Long> itemIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemIds(RequestContext.of(companyId, requester), itemIds));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-by-item-codes")
    @Operation(summary = "Find item exchanges by item Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemCodes(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Set<String> itemCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemCodes(RequestContext.of(companyId, requester), itemCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-map-by-item-codes")
    @Operation(summary = "Find map item exchanges by item Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByItemCodes(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Set<String> itemCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findMapByItemCodes(RequestContext.of(companyId, requester), itemCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/get-by-item-codes")
    @Operation(summary = "Get item exchanges by item Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByItemCodes(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody Set<String> itemCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemCodes(RequestContext.of(companyId, requester), itemCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/units/{itemId}")
    @Operation(summary = "Get available units for an item")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailableUnits(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long itemId) {
        try {
            List<String> units = itemExchangeService.getAvailableUnits(RequestContext.of(companyId, requester), itemId);
            return ResponseUtils.handlerSuccess(Map.of("units", units, "itemId", itemId));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/item/{itemId}")
    @Operation(summary = "Get item with exchanges using cache")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemWithExchanges(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long itemId) {
        try {
            Optional<ItemDTO> response = itemExchangeService.getItemWithExchanges(RequestContext.of(companyId, requester), itemId);
            if (response.isPresent()) {
                return ResponseUtils.handlerSuccess(response.get());
            } else {
                return ResponseUtils.handlerSuccess(Map.of("message", "Item not found", "itemId", itemId));
            }
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}

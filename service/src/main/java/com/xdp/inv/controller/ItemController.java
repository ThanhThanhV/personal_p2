package com.xdp.inv.controller;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.request.ItemCostRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.search.CostItemSearch;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/item")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class ItemController {

    final ItemService itemService;
    final MdInventoryCatalog mdCatalog;

    @PostMapping
    @Operation(summary = "Create new item")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Payload Request") @Valid @RequestBody ItemRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemService.create(RequestContext.of(cid, uid), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật Item và cấu hình quy đổi",
            description = "Quyền UPDATE. Đổi pricingMethod bị chặn khi Item có inv_transaction join inv_header cùng company, "
                    + "trạng thái đầu phiếu 1=đã duyệt, 2=chờ duyệt hoặc 5=nháp. Đổi unit gốc còn bị chặn khi có dữ liệu "
                    + "item_site/item_site_history/item_warehouse/item_warehouse_history/lot_master/lot_history/item_warehouse_allocation "
                    + "cùng company, kể cả số dư 0 hoặc inactive; hoặc PO trả usage PR/PO/GR theo đầu phiếu 1/2/5, "
                    + "PRICE_LIST/ITEM_PRICE_BANK/REF_USAGE trạng thái 1. Không xác minh được PO thì dừng đổi unit. "
                    + "Khi được phép đổi gốc, bắt buộc gửi exchanges đầy đủ: thiếu/null báo lỗi, [] chỉ giữ identity mới. "
                    + "Không tự suy tỷ lệ; các cạnh bị bỏ được inactive, bỏ khóa cũ và ghi history. Item/quy đổi/history rollback cùng nhau. "
                    + "Không đổi snapshot trên giao dịch đã lưu. Bỏ pricingMethod để giữ phương pháp hiện tại.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "BaseResponse.data là ItemDTO sau cập nhật, kèm cấu hình quy đổi",
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BaseResponse.class))),
                    @ApiResponse(responseCode = "default", description = "Envelope lỗi ResponseUtils, message EN/VI/LO. "
                            + "ITEM_MUTATION_BLOCKED: nêu phiếu/trạng thái hoặc các nhóm nguồn chặn; "
                            + "ITEM_UNIT_USAGE_CHECK_FAILED: không kiểm tra được PO; ITEM_BASE_CHANGE_CONFIG_REQUIRED: thiếu exchanges. "
                            + "Các lỗi validation đơn vị/tỷ lệ/duplicate/precision/đồ thị cũng rollback toàn bộ.",
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BaseResponse.class)))
            })
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id,
            @Parameter(description = "Payload Request") @Valid @RequestBody ItemRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemService.update(RequestContext.of(cid, uid), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable item")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> enable(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.enable(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable item")
    @ActionMapping(action = ApplicationPermission.DELETE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> disable(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.disable(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get item by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getById(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/by-goods-group-code/{goodsGroupCode}")
    @Operation(summary = "Get all items by goods group code, goods type, pricing method, unit")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> findByGoodsGroupCode(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable Goods Group Code") @PathVariable String goodsGroupCode,
            @Parameter(description = "Id loại hàng hóa (goodsTypeId)") @RequestParam(defaultValue = "-1") Long goodsTypeId,
            @Parameter(description = "Phương pháp tính giá (pricingMethod)") @RequestParam(defaultValue = "#") String pricingMethod,
            @Parameter(description = "Đơn vị tính (unit)") @RequestParam(defaultValue = "#") String unit,
            @Parameter(description = "Trạng thái") @RequestParam(defaultValue = "-1") Integer status,
            @Parameter(description = "search theo tên hoặc mã") @RequestParam(defaultValue = "#") String keyword,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findByGoodsGroupCode(
                    RequestContext.of(cid, uid), goodsGroupCode, goodsTypeId, pricingMethod, unit, status, keyword, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/by-code/{code}")
    @Operation(summary = "Get item by Code")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> findByCode(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable Code") @PathVariable String code) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByCode(RequestContext.of(cid, uid), code));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("get-by-ids")
    @Operation(summary = "Get item by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> getByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/integrate/by/{code}")
    @Operation(summary = "Get item by Code")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> getByCode(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Code") @PathVariable String code
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByCode(RequestContext.of(cid, uid), code));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("get-by-codes")
    @Operation(summary = "Get item by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> getByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-codes")
    @Operation(summary = "Find item by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> findByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Deprecated(forRemoval = true)
    @PostMapping("find-map-by-codes")
    @Operation(summary = "Find map item by Codes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Codes") @RequestBody Set<String> codes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.loadMdItemsByCodes(RequestContext.of(cid, uid), codes));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("find-by-ids")
    @Operation(summary = "Find item by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> findByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findDTOByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Deprecated(forRemoval = true)
    @PostMapping("find-map-by-ids")
    @Operation(summary = "Find map item by IDs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload IDs") @RequestBody Set<Long> ids
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.loadMdItemsByIds(RequestContext.of(cid, uid), ids));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/gi/{id}")
    @Operation(summary = "Get item by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findItemGoodsIssues(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findItemGoodsIssues(RequestContext.of(cid, uid), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/get-with-info-exchanges")
    @Operation(summary = "Get items with unit exchange information and manual-lot flag")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemWithInfoExchanges(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getItemWithInfoExchanges(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody ItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/search/by-codes-or-ids", "/find-by-codes-or-ids"})
    @Operation(
            summary = "Search items by keyWord (codes) or ids with paging",
            description = "Tìm kiếm phân trang theo mảng mã hàng hóa (keyWord/codes) hoặc mảng IDs. Tự động loại bỏ các giá trị sentinel (-1L, #, null, <=0) nếu bị trộn lẫn."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> searchByCodesOrIds(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search (keyWord, ids)") @RequestBody(required = false) BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.searchByCodesOrIds(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/search")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> getList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Filter") @RequestBody ItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findSearch(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/suggest")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getSuggest(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/suggest-all")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggestAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getSuggestAll(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/list/warehouse/suggest")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseSuggest(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getSiteSuggest(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/site-suggest/by-codes")
    @Operation(summary = "Get item site suggest by itemCodes, siteCodes, warehouseCodes")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemSiteSuggestByCodes(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody ItemSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getItemSiteSuggestByCodes(RequestContext.of(companyId, requester), search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/site-suggest/by-ids")
    @Operation(summary = "Get item site suggest by itemIds, siteIds, warehouseIds")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemSiteSuggestByIds(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @RequestBody ItemSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getItemSiteSuggestByIds(RequestContext.of(companyId, requester), search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/by/warehouse/suggest")
    @Operation(summary = "Get all items with paging and status filter (New schema)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByWarehouseSuggest(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getByWarehouseSuggest(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/all")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> getAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getAll(RequestContext.of(cid, uid), search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/list/suggest/{warehouseCode}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggestWarehouse(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable Warehouse Code") @PathVariable("warehouseCode") String warehouseCode,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.searchItemWarehouse(RequestContext.of(cid, uid), warehouseCode, search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/search/suggest/{warehouseCode}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getSuggestWarehouseNoPage(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable Warehouse Code") @PathVariable("warehouseCode") String warehouseCode,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search) {
        try {
            return ResponseUtils.handlerSuccess(itemService.searchItemWarehouseNoPage(RequestContext.of(cid, uid), warehouseCode, search));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    /*@PostMapping("/cost/{warehouseCode}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getStatisticItem(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Path Variable Warehouse Code") @PathVariable("warehouseCode") String warehouseCode,
            @Parameter(description = "Payload Search") @RequestBody CostItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getItemStatistic(RequestContext.of(cid, uid), warehouseCode, search, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }*/

    @PostMapping("/cost/by-location/{locationCode}")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getCostByLocation(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Location Code") @PathVariable("locationCode") String locationCode,
            @Parameter(description = "Payload Search") @RequestBody CostItemSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getCostByLocation(RequestContext.of(cid, uid), locationCode, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import")
    @Operation(summary = "Import tạo mới hoặc cập nhật Item theo lô",
            description = "update=true cho phép cập nhật hàng đã tồn tại theo code; autoCode=true sinh mã cho dòng chưa có code. "
                    + "Cập nhật unit/pricingMethod dùng cùng policy với PUT /item/{id}, kiểm tra usage theo lô. "
                    + "Tối đa 1000 mã cần kiểm tra PO trong một lô đổi unit; vượt giới hạn phải chia lô. "
                    + "Đổi gốc phải gửi exchanges thay thế đầy đủ cho từng dòng, [] chỉ giữ identity mới. "
                    + "Lỗi theo dòng trả data.errors keyed by request.id, field unit/pricingMethod; không có lỗi trả data={}. "
                    + "Khi trả lỗi validation sau khi sửa managed entity, toàn bộ transaction import được rollback.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "BaseResponse.data: {} nếu thành công, hoặc {errors: {rowId: {field: message}}} khi validation theo dòng lỗi",
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BaseResponse.class))),
                    @ApiResponse(responseCode = "default", description = "Envelope lỗi ResponseUtils cho lỗi usage service, giới hạn batch hoặc lỗi quy đổi/persistence; import rollback",
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BaseResponse.class)))
            })
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> importFromList(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Update Option") @RequestParam(value = "update", defaultValue = "0") boolean update,
            @Parameter(description = "Auto Code Option") @RequestParam(value = "autoCode", defaultValue = "0") boolean autoCode,
            @Parameter(description = "Payload Data List") @RequestBody List<ItemRequest> raws) {
        try {
            Map<String, Object> result = itemService.importItems(RequestContext.of(cid, uid), update, autoCode, raws);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import/cost")
    @Operation(summary = "Import data from list", description = "Import data from list of DTOs using optimized code generation")
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> importStandardCost(
            @Parameter(description = "Id of Company") @RequestHeader(value = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Payload Data List") @RequestBody List<ItemCostRequest> raws) {
        try {
            itemService.updateItemCost(RequestContext.of(cid, uid), raws);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/test-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> testCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request Payload") @RequestBody ItemRequest request
    ) {
        try {
            if (ObjectUtils.isNotEmpty(request.getIds())) {
                List<ItemDTO> itemDTOs = new ArrayList<>(mdCatalog.itemsWithExchangesByIds(RequestContext.of(cid, uid), request.getIds()).values());
                return ResponseUtils.handlerSuccess(itemDTOs);
            }
            if (ObjectUtils.isNotEmpty(request.getCodes())) {
                Map<String, ItemDTO> itemMap = mdCatalog.itemsWithExchangesByCodes(RequestContext.of(cid, uid), new HashSet<>(request.getCodes()));
                List<ItemDTO> itemDTOs = new ArrayList<>(itemMap.values());
                
                Map<String, Object> debugResults = new HashMap<>();
                debugResults.put("mapResult", itemMap);
                debugResults.put("listResult", itemDTOs);
                return ResponseUtils.handlerSuccess(debugResults);
            }
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /** Cache danh mục do MD sở hữu; giữ endpoint cũ để gỡ ở giai đoạn 4.
    @PostMapping("/remove-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> removeCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Request Payload") @RequestBody ItemRequest request
    ) {
        try {
            if (ObjectUtils.isNotEmpty(request.getIds())) {
            }
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
    */

    /** Cache danh mục do MD sở hữu; giữ endpoint cũ để gỡ ở giai đoạn 4.
    @PostMapping("/clear-cache")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> clearCache(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
    */

    @PostMapping("/list-base")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> getListBase(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Payload Data Map") @RequestBody Map<String, Object> payload) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getListBaseItem(RequestContext.of(cid, uid), payload));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/sync-couchDB")
    @Operation(summary = "Get category cache statistics")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Deprecated(forRemoval = true)
    public ResponseEntity<?> syncCouchDB(@Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid) {
        try {
            return ResponseUtils.handlerSuccess(itemService.syncCouchDB(cid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/warehouse/list")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemWareHouse(
            @Parameter(description = "Id of Company") @RequestHeader("cid") Long cid,
            @Parameter(description = "Id of User") @RequestHeader("uid") String uid,
            @Parameter(description = "Payload Warehouse Codes") @RequestBody List<String> warehouseCodes) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findByWarehouseCodeIn(RequestContext.of(cid, uid), warehouseCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}

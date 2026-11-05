package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.SoTransactionService;
import com.xdp.inv.service.stock.ItemWarehouseAvailabilityService;
import com.xdp.inv.service.stock.ItemWarehouseSuggestionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.InfoExchangeDTO;
import com.xdp.scm_inv.sdk.dto.request.ItemSiteContextRequest;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseSuggestionDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("item-warehouse")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemWarehouseController", description = "Item Warehouse Controller")
public class ItemWarehouseController {

    final ItemWarehouseService service;

    final SoTransactionService soTransactionService;

    final ItemWarehouseAvailabilityService availabilityService;

    final ItemWarehouseSuggestionService suggestionService;

    @PostMapping({"/suggest", "/site/suggest", "/warehouse/suggest"})
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tìm hàng MD rồi lấy tồn khả dụng chính thức",
            description = "Body BasicSearch giữ keyword/itemTypes/ignoreItemTypes và bộ lọc ID hoặc mã Site/Kho/Vị trí. "
                    + "Lọc AND tất cả scope; page/size là trang Item sau lọc tổng available>0. "
                    + "Trả trường Item/exchanges từ MD và onHand/allocated/available, site, warehouses, locations tại Kho.")
    public ResponseEntity<BaseResponse<Page<ItemWarehouseSuggestionDTO>>> suggest(
            @RequestHeader("cid") Long cid, @RequestHeader("uid") String uid,
            @RequestBody BasicSearch search, Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(suggestionService.suggest(RequestContext.of(cid, uid), search, pageable, false));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/suggest/{warehouseCode}")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Gợi ý hàng có tồn trong kho theo mã", description = "Cùng response /item-warehouse/suggest; mã kho trên path là bộ lọc bắt buộc.")
    public ResponseEntity<BaseResponse<Page<ItemWarehouseSuggestionDTO>>> suggestByWarehouse(
            @RequestHeader("cid") Long cid, @RequestHeader("uid") String uid,
            @PathVariable String warehouseCode, @RequestBody BasicSearch search, Pageable pageable) {
        search.setWarehouseCode(warehouseCode);
        return suggest(cid, uid, search, pageable);
    }

    @PostMapping("/physical/suggest")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Gợi ý hàng có tồn vật lý tại vị trí WMS", description = "Đọc item_location, stockSource=LOCATION; không cộng với tồn chính thức item_warehouse.")
    public ResponseEntity<BaseResponse<Page<ItemWarehouseSuggestionDTO>>> suggestPhysical(
            @RequestHeader("cid") Long cid, @RequestHeader("uid") String uid,
            @RequestBody BasicSearch search, Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(suggestionService.suggest(RequestContext.of(cid, uid), search, pageable, true));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/availability")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tra cứu số tồn, giữ SO/DO/GI và khả dụng",
            description = """
                    Mỗi dòng trả onHand (tồn), allocated (tổng giữ), available (khả dụng),
                    allocatedSo, allocatedDo, allocatedGi. Số giữ theo loại chỉ xuất hiện khi có lượng > 0.
                    SO và DO tách riêng; nhóm GI gồm GI và REQ_GI. Không lấy chi tiết hoặc gọi service khác.
                    Không truyền ngày: onHand từ item_warehouse hiện tại. Có fromDate hoặc toDate: tính onHand
                    trước toDate từ item_warehouse_history, gồm cả số dư trước fromDate và biến động [fromDate,toDate).
                    Chỉ fromDate: toDate là thời điểm request; chỉ toDate: từ đầu lịch sử.

                    Số giữ luôn là HIỆN TẠI. available = onHand - allocated theo nguồn tồn đã chọn;
                    không diễn giải thành lịch sử giữ tại toDate. Không trả nhóm history/current hay cột nhập/xuất.
                    Trả ID/mã/tên item, site, kho, vị trí tồn chính thức; không dùng item_location vật lý WMS.

                    Phân trang bucket, mặc định page=0 và size=50 khi không truyền.
                    Tổng giữ vẫn gồm các loại khác như TRANSFER để không tăng sai khả dụng.
                    Không ép khả dụng âm về 0; API chỉ đọc, không sửa số dư hoặc allocation.

                    Dùng headers cid/uid/key và policy VIEW hiện hữu.
                    Response envelope code=0, data theo schema bên dưới.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "BaseResponse: code=0 và data là kết quả; "
                    + "lỗi nghiệp vụ code=1701 khi ID/ngày/phân trang không hợp lệ.",
                    content = @Content(schema = @Schema(implementation = AvailabilityEnvelope.class))),
            @ApiResponse(responseCode = "400", description = "JSON hoặc Instant không hợp lệ")
    })
    ResponseEntity<?> availability(
            @Parameter(description = "Company/tenant theo cơ chế xác thực hiện hữu", required = true)
            @RequestHeader(name = "cid") Long cid,

            @Parameter(description = "Người gọi")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,

            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(schema = @Schema(implementation = ItemWarehouseAvailabilityRequest.class),
                            examples = {
                                    @ExampleObject(name = "Hiện tại", value = """
                                            {
                                              "itemIds": [101],
                                              "siteIds": [201],
                                              "warehouseIds": [301],
                                              "page": 0,
                                              "size": 50
                                            }
                                            """),
                                    @ExampleObject(name = "Lịch sử và giữ hiện tại", value = """
                                            {
                                              "itemIds": [101],
                                              "warehouseIds": [301],
                                              "locationIds": [401],
                                              "fromDate": "2026-10-01T00:00:00+07:00",
                                              "toDate": "2026-11-01T00:00:00+07:00",
                                              "page": 0,
                                              "size": 50
                                            }
                                            """)
                            }))
            @RequestBody ItemWarehouseAvailabilityRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(availabilityService.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Schema(name = "ItemWarehouseAvailabilityEnvelope", description = "Envelope chuẩn; data chứa trang tồn/giữ")
    public static class AvailabilityEnvelope extends BaseResponse<ItemWarehouseAvailabilityResponse> {
    }

    @PostMapping("/availability/list")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Danh sách tồn và tổng theo nhóm",
            description = """
                    Trả đầy đủ content theo nhà máy, hàng hóa, kho và vị trí tồn chính thức, không phân trang.
                    Nhận ID hoặc mã cho từng chiều. Nếu truyền cả hai, phải khớp cả hai.
                    Thiếu bộ lọc nhà máy hoặc hàng hóa thì trả rỗng. Kho và vị trí là tùy chọn.
                    Mỗi danh sách tối đa 500 giá trị. Tất cả bộ lọc kết hợp AND trong đúng công ty.
                    modeSum chỉ nhóm summary theo đơn vị và các chiều đã chọn:
                    SITE (mặc định), ITEM, WAREHOUSE, SITE_ITEM, SITE_WAREHOUSE_ITEM hoặc NONE.

                    Không truyền ngày: tồn hiện tại. Có fromDate/toDate: tồn lũy kế trước toDate,
                    gồm số dư trước fromDate và biến động [fromDate,toDate). Chỉ fromDate: cuối là thời điểm request;
                    chỉ toDate: tính từ đầu lịch sử. fromDate phải nhỏ hơn toDate; ngày là Instant ISO-8601.
                    Giữ luôn là HIỆN TẠI. available = onHand - allocated, không ép âm về 0.
                    Cộng các bucket tồn chính thức, không cộng item_location vật lý WMS.
                    Dùng headers cid/uid/key và policy VIEW hiện hữu.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "BaseResponse code=0; "
                    + "code=1701 khi bộ lọc/ngày không hợp lệ.",
                    content = @Content(schema = @Schema(implementation = AvailabilityListEnvelope.class))),
            @ApiResponse(responseCode = "400", description = "JSON/Instant không hợp lệ hoặc thiếu cid")
    })
    ResponseEntity<?> listAvailability(
            @Parameter(description = "Company/tenant theo cơ chế xác thực hiện hữu", required = true)
            @RequestHeader(name = "cid") Long cid,
            @Parameter(description = "Người gọi")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(schema = @Schema(implementation = ItemWarehouseAvailabilityListRequest.class),
                            examples = @ExampleObject(name = "Danh sách tồn theo ngày", value = """
                                    {
                                      "siteCodes": ["NM01", "NM02"],
                                      "itemCodes": ["VT001", "VT002"],
                                      "fromDate": "2026-10-01T00:00:00+07:00",
                                      "toDate": "2026-11-01T00:00:00+07:00",
                                      "modeSum": "SITE_ITEM"
                                    }
                                    """)))
            @RequestBody ItemWarehouseAvailabilityListRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(availabilityService.list(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Schema(name = "ItemWarehouseAvailabilityListEnvelope",
            description = "Envelope chuẩn chứa chi tiết tồn và summary")
    public static class AvailabilityListEnvelope extends BaseResponse<ItemWarehouseAvailabilityListResponse> {
    }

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

package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemExchangeConvertAllRequest;
import com.xdp.inv.dto.request.ItemExchangeConvertRequest;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.response.ItemExchangeAvailableUnitsResponse;
import com.xdp.inv.dto.response.ItemExchangePageResponse;
import com.xdp.inv.dto.response.ItemExchangeCapabilitiesResponse;
import com.xdp.inv.dto.response.ItemExchangeConvertResponse;
import com.xdp.inv.dto.response.ItemExchangeHistoryResponse;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/exchange")
@RequiredArgsConstructor
@Tag(name = "Item Exchange",
        description = "Cấu hình và thực thi quy đổi đơn vị của Item theo chế độ triển khai. "
                + "Unit được trim, uppercase và chỉ chấp nhận A-Z/0-9.")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Payload hoặc cấu hình quy đổi không hợp lệ"),
        @ApiResponse(responseCode = "404", description = "Không tìm thấy Item hoặc cấu hình quy đổi"),
        @ApiResponse(responseCode = "500", description = "Lỗi xử lý nội bộ")
})
@Deprecated(forRemoval = true)
public class ItemExchangeController {

    private final ItemExchangeService itemExchangeService;
    private final MdItemExchangeService mdItemExchangeService;

    @PostMapping
    @Operation(deprecated = true, summary = "Tạo cấu hình quy đổi đơn vị",
            description = "Tạo cạnh fromUnit → toUnit. Item serial luôn bắt buộc wholeQuantityOnly=true; "
                    + "rule đơn vị gốc do hệ thống tự tạo và khóa.",
            responses = @ApiResponse(responseCode = "200", description = "Cấu hình vừa tạo",
                    content = @Content(schema = @Schema(implementation = ItemExchangeDTO.class))))
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true) @RequestHeader("uid") String requester,
            @Valid @RequestBody ItemExchangeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.create(RequestContext.of(companyId, requester), request).toItemExchangeDTO());
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(deprecated = true, summary = "Cập nhật cấu hình quy đổi đơn vị",
            description = "Ghi thêm một snapshot lịch sử khi cấu hình thay đổi. Không được đổi hoặc mở khóa base identity rule.",
            responses = @ApiResponse(responseCode = "200", description = "Cấu hình sau cập nhật",
                    content = @Content(schema = @Schema(implementation = ItemExchangeDTO.class))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID cấu hình quy đổi", required = true) @PathVariable Long id,
            @Valid @RequestBody ItemExchangeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.update(RequestContext.of(companyId, requester), id, request).toItemExchangeDTO());
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(deprecated = true, summary = "Bật cấu hình quy đổi",
            responses = @ApiResponse(responseCode = "200", description = "Cấu hình đã bật",
                    content = @Content(schema = @Schema(implementation = ItemExchangeDTO.class))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID cấu hình quy đổi", required = true) @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.changeStatus(RequestContext.of(companyId, requester), id, 1).toItemExchangeDTO());
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(deprecated = true, summary = "Tắt cấu hình quy đổi",
            description = "Không xóa vật lý. Base identity rule đang khóa không được phép tắt.",
            responses = @ApiResponse(responseCode = "200", description = "Cấu hình đã tắt",
                    content = @Content(schema = @Schema(implementation = ItemExchangeDTO.class))))
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID cấu hình quy đổi", required = true) @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.changeStatus(RequestContext.of(companyId, requester), id, 0).toItemExchangeDTO());
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(deprecated = true, summary = "Xem chi tiết cấu hình quy đổi",
            responses = @ApiResponse(responseCode = "200", description = "Chi tiết cấu hình",
                    content = @Content(schema = @Schema(implementation = ItemExchangeDTO.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID cấu hình quy đổi", required = true) @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findById(RequestContext.of(companyId, requester), id).toItemExchangeDTO());
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}/history")
    @Operation(deprecated = true, summary = "Xem lịch sử cấu hình quy đổi",
            description = "Trả snapshot mới nhất trước; actor, thời gian và version lấy từ audit chung. "
                    + "action=DELETE ghi nhận xóa vật lý; SNAPSHOT là bản ghi cấu hình hoặc lịch sử cũ.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách snapshot lịch sử",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = ItemExchangeHistoryResponse.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findHistory(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID cấu hình quy đổi", required = true) @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(
                    itemExchangeService.findHistory(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/convert")
    @Operation(deprecated = true, summary = "Quy đổi số lượng giữa hai đơn vị",
            description = "Quy đổi theo chế độ triển khai. Khi bật hai chiều, tự suy cạnh ngược và kiểm tra toàn bộ chu trình/đường đi; không fallback rate=1.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả quy đổi",
                    content = @Content(schema = @Schema(implementation = ItemExchangeConvertResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> convertQuantity(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Valid @RequestBody ItemExchangeConvertRequest request) {
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            BigDecimal convertedQuantity = request.itemId() != null
                    ? mdItemExchangeService.convertQuantity(context, request.itemId(), request.fromUnit(), request.toUnit(), request.quantity())
                    : mdItemExchangeService.convertQuantity(context, request.itemCode(), request.fromUnit(), request.toUnit(), request.quantity());
            return ResponseUtils.handlerSuccess(new ItemExchangeConvertResponse(
                    request.itemId(), request.itemCode(), request.fromUnit(), request.toUnit(),
                    request.quantity(), convertedQuantity));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/convert-to-all")
    @Operation(deprecated = true, summary = "Quy đổi tới tất cả đơn vị có thể đi tới",
            description = "Trả map UNIT → quantity theo chế độ quy đổi được cấu hình, bắt đầu từ fromUnit hoặc đơn vị gốc.",
            responses = @ApiResponse(responseCode = "200", description = "Map kết quả theo mã đơn vị",
                    content = @Content(schema = @Schema(type = "object", additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> convertToAllUnits(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Valid @RequestBody ItemExchangeConvertAllRequest request) {
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            String itemCode = request.itemCode();
            if (request.itemId() != null) {
                itemCode = itemExchangeService.getItemWithExchanges(context, request.itemId())
                        .map(ItemDTO::getCode)
                        .orElseThrow(() -> new com.xdp.lib.exceptions.BusinessException(
                                ApplicationConstants.ValidationCode.item_not_found_or_inactive));
            }
            Map<String, BigDecimal> result = mdItemExchangeService.convertToAllUnits(
                    context, itemCode, request.quantity(), request.fromUnit());
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-by-item-ids")
    @Operation(deprecated = true, summary = "Lấy danh sách quy đổi theo Item IDs",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách cấu hình active",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ItemExchangeDTO.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemIds(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Tập ID Item", required = true, example = "[101,102]") @RequestBody Set<Long> itemIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemIds(RequestContext.of(companyId, requester), itemIds));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-map-by-item-ids")
    @Operation(deprecated = true, summary = "Lấy map quy đổi theo Item IDs",
            description = "Key là itemId, value là danh sách ItemExchangeDTO active.",
            responses = @ApiResponse(responseCode = "200", description = "Map itemId → danh sách quy đổi",
                    content = @Content(schema = @Schema(type = "object", additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByItemIds(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Tập ID Item", required = true, example = "[101,102]") @RequestBody Set<Long> itemIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findMapByItemIds(RequestContext.of(companyId, requester), itemIds));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/get-by-item-ids")
    @Operation(deprecated = true, summary = "Lấy danh sách quy đổi theo Item IDs (alias)",
            description = "Alias tương thích của /find-by-item-ids.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách cấu hình active",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ItemExchangeDTO.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByItemIds(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Tập ID Item", required = true, example = "[101,102]") @RequestBody Set<Long> itemIds
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemIds(RequestContext.of(companyId, requester), itemIds));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-by-item-codes")
    @Operation(deprecated = true, summary = "Lấy danh sách quy đổi theo mã Item",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách cấu hình active",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ItemExchangeDTO.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemCodes(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Tập mã Item", required = true, example = "[\"PHONE-A\",\"RICE-01\"]") @RequestBody Set<String> itemCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemCodes(RequestContext.of(companyId, requester), itemCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/find-map-by-item-codes")
    @Operation(deprecated = true, summary = "Lấy map quy đổi theo mã Item",
            description = "Key là itemCode, value là danh sách ItemExchangeDTO active.",
            responses = @ApiResponse(responseCode = "200", description = "Map itemCode → danh sách quy đổi",
                    content = @Content(schema = @Schema(type = "object", additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findMapByItemCodes(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Tập mã Item", required = true, example = "[\"PHONE-A\",\"RICE-01\"]") @RequestBody Set<String> itemCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findMapByItemCodes(RequestContext.of(companyId, requester), itemCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/get-by-item-codes")
    @Operation(deprecated = true, summary = "Lấy danh sách quy đổi theo mã Item (alias)",
            description = "Alias tương thích của /find-by-item-codes.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách cấu hình active",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ItemExchangeDTO.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByItemCodes(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem") @RequestHeader(value = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Tập mã Item", required = true, example = "[\"PHONE-A\",\"RICE-01\"]") @RequestBody Set<String> itemCodes
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.findByItemCodes(RequestContext.of(companyId, requester), itemCodes));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/capabilities")
    @Operation(deprecated = true, summary = "Lấy chế độ quy đổi hiện tại cho UI")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> capabilities(@RequestHeader(value = "cid", defaultValue = "0") Long companyId) {
        return ResponseUtils.handlerSuccess(ItemExchangeCapabilitiesResponse.of(
                itemExchangeService.isBidirectionalEnabled(companyId)));
    }

    @GetMapping("/item/{itemId}/rules")
    @Operation(deprecated = true, summary = "Danh sách cấu hình phân trang, bao gồm rule đã tắt",
            description = "page từ 0, size 1..100; bỏ status để lấy cả hai, 0=tắt, 1=active. Sắp xếp id giảm dần.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> configurationPage(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester, @PathVariable Long itemId,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        try {
            return ResponseUtils.handlerSuccess(ItemExchangePageResponse.of(itemExchangeService.findConfigurationPage(
                    RequestContext.of(companyId, requester), itemId, status, page, size)));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/item/{itemId}/replace")
    @Operation(deprecated = true, summary = "Lưu toàn bộ cấu hình quy đổi trong một transaction",
            description = "Quyền UPDATE. Body là bộ quy đổi đầy đủ mới nhất, tối đa 2000; [] chỉ giữ identity gốc. "
                    + "Đối chiếu DB theo cặp fromUnit/toUnit: cạnh khớp giữ ID và cập nhật, cạnh mới được tạo, "
                    + "cạnh không gửi bị xóa khỏi bảng cấu hình kể cả locked/inactive; lịch sử xóa vẫn được lưu. "
                    + "API này giữ nguyên đơn vị gốc; muốn đổi gốc dùng PUT /item/{id} "
                    + "với unit và exchanges thay thế đầy đủ. Validate đơn vị cùng company, tỷ lệ dương, duplicate, precision và đồ thị "
                    + "nối tới gốc; Item serial bắt buộc wholeQuantityOnly=true. Lỗi rollback toàn bộ cấu hình/history.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Danh sách đầy đủ cạnh cần giữ, không phải object exchanges; itemId/itemCode nếu có phải khớp Item trên URL",
                    content = @Content(mediaType = "application/json",
                            array = @ArraySchema(maxItems = 2000, schema = @Schema(implementation = ItemExchangeRequest.class)),
                            examples = @ExampleObject(value = "[{\"fromUnit\":\"BOX\",\"toUnit\":\"EA\",\"rate\":10,\"wholeQuantityOnly\":false}]"))),
            responses = {
                    @ApiResponse(responseCode = "200", description = "BaseResponse.data là danh sách cấu hình quy đổi sau khi thay thế",
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BaseResponse.class))),
                    @ApiResponse(responseCode = "default", description = "Envelope lỗi ResponseUtils với message EN/VI/LO: Item không tồn tại, sai đơn vị, tỷ lệ, precision, duplicate hoặc đồ thị; rollback",
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BaseResponse.class)))
            })
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> replaceConfiguration(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester, @PathVariable Long itemId,
            @Valid @RequestBody List<@Valid ItemExchangeRequest> requests) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.replaceConfiguration(
                    RequestContext.of(companyId, requester), itemId, requests));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/{id}/history/search")
    @Operation(deprecated = true, summary = "Tra cứu lịch sử quy đổi phân trang",
            description = "Nhận Pageable như các API search; page từ 0, size tối đa 100, sort theo createDate/id. "
                    + "Mặc định mới nhất trước; action=DELETE ghi nhận xóa vật lý, SNAPSHOT là bản ghi cấu hình hoặc lịch sử cũ.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchHistory(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester, @PathVariable Long id,
            @ParameterObject @PageableDefault(size = 20, sort = {"createDate", "id"}, direction = Sort.Direction.DESC)
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemExchangeService.searchHistory(
                    RequestContext.of(companyId, requester), id, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/units/{itemId}")
    @Operation(deprecated = true, summary = "Lấy các đơn vị dùng được của Item",
            description = "Bao gồm đơn vị gốc và các đơn vị xuất hiện trong cấu hình quy đổi active.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách đơn vị",
                    content = @Content(schema = @Schema(implementation = ItemExchangeAvailableUnitsResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAvailableUnits(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID Item", required = true) @PathVariable Long itemId) {
        try {
            List<String> units = itemExchangeService.getAvailableUnits(RequestContext.of(companyId, requester), itemId);
            return ResponseUtils.handlerSuccess(new ItemExchangeAvailableUnitsResponse(itemId, units));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/item/{itemId}")
    @Operation(deprecated = true, summary = "Lấy Item kèm cấu hình quy đổi",
            description = "Đọc Item và exchanges từ cache dùng chung.",
            responses = @ApiResponse(responseCode = "200", description = "Item kèm danh sách quy đổi",
                    content = @Content(schema = @Schema(implementation = ItemDTO.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getItemWithExchanges(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người xem", required = true) @RequestHeader("uid") String requester,
            @Parameter(description = "ID Item", required = true) @PathVariable Long itemId) {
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

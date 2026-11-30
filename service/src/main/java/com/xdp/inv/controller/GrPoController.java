package com.xdp.inv.controller;

import com.xdp.inv.dto.request.GrPoRefRequest;
import com.xdp.inv.dto.response.GrPoLineResponse;
import com.xdp.inv.service.GrPoRefQueryService;
import com.xdp.inv.service.GrPoRefService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.PageResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * API UI kho; backend tu xac dinh scope va tinh luong kha dung qua SDK PO.
 */
@RegisterReflectionForBinding({GrPoLineResponse.ProgressLine.class, GrPoLineResponse.ProgressAttempt.class})
@RestController
@RequestMapping("/gr-po")
@RequiredArgsConstructor
@Tag(name = "GR-PO", description = "Chon GR nguon va giao dich con kha dung cho phieu nhap kho GR-PO")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Du lieu/phieu kho/scope/phan trang khong hop le "
                + "hoac API PO that bai; doc code va message trong BaseResponse",
                content = @Content(schema = @Schema(implementation = BaseResponse.class))),
        @ApiResponse(responseCode = "401", description = "Chua xac thuc"),
        @ApiResponse(responseCode = "403", description = "Khong co quyen VIEW")
})
public class GrPoController {

    private final GrPoRefQueryService service;
    private final GrPoRefService references;

    @PostMapping("/refs")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            operationId = "searchGrPoReferences",
            summary = "Lay danh sach GR con duoc keo ve kho",
            description = "Body {} lay GR da duyet con kha dung trong company hien tai. "
                    + "receiptCode null/rong/# la tao moi; phieu PO day chi thay GR goc. "
                    + "Khong loc theo syncAuto/inventorySynced. Tru usage va nhap cua phieu khac; "
                    + "GR co phieu PO day dang nhap/gui duyet bi giu nguon. "
                    + "Kho gui scope/snapshot nhap qua SDK; PO query nguon, tham chieu va usage bang native SQL, "
                    + "loc kha dung va COUNT truoc phan trang. page bat dau 0, size 1..200 (mac dinh 20); "
                    + "thu tu theo ID nguon, khong ho tro sort tuy chon. "
                    + "Response: data.content la GrHeaderDTO[], data.page, data.pageSize, data.total.",
            responses = @ApiResponse(responseCode = "200", description = "Trang GR kha dung; "
                    + "content rong chi khi khong con nguon hop le", useReturnTypeSchema = true)
    )
    // ResponseUtils cua thu vien tra raw ResponseEntity; giu envelope chung va khai bao kieu cho Swagger.
    @SuppressWarnings("unchecked")
    public ResponseEntity<BaseResponse<PageResponse<GrHeaderDTO>>> refs(
            @Parameter(description = "ID company/tenant hien tai", example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Nguoi thuc hien", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true, description = "Bo loc; {} hop le khi tao phieu kho moi",
                    content = @Content(schema = @Schema(implementation = GrPoRefRequest.class), examples = {
                            @ExampleObject(name = "Tao moi, khong loc", value = "{}"),
                            @ExampleObject(name = "Phieu kho dang sua", value = "{\"receiptCode\":\"INV-001\"}"),
                            @ExampleObject(name = "Loc site va ma GR", value = "{\"siteId\":30,\"keyword\":\"GR-\"}")
                    }))
            @Valid @RequestBody GrPoRefRequest request,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.refs(RequestContext.of(cid, uid), request, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/lines")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            operationId = "searchGrPoReferenceLines",
            summary = "Lay giao dich va so luong kha dung cua mot GR",
            description = "grCode bat buoc, body {} tra loi. receiptCode la ma phieu KHO dang sua; "
                    + "null/rong/# la tao moi. Phieu PO day khong duoc chon GR khac nguon. "
                    + "Chon nhieu GR bang cach goi endpoint cho tung grCode. "
                    + "Cac luong theo source.unit; availableQuantity da bao gom ownQuantity. "
                    + "source gom item/site/warehouse ID/code/name; "
                    + "page bat dau 0, size 1..1000 (mac dinh 20), thu tu ID dong nguon; "
                    + "khong ho tro sort tuy chon. Response: data.content la GrPoLineResponse[], "
                    + "data.page, data.pageSize, data.total.",
            responses = @ApiResponse(responseCode = "200", description = "Trang dong GR con kha dung",
                    useReturnTypeSchema = true)
    )
    @SuppressWarnings("unchecked")
    public ResponseEntity<BaseResponse<PageResponse<GrPoLineResponse>>> lines(
            @Parameter(description = "ID company/tenant hien tai", example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Nguoi thuc hien", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true, description = "Chon GR nguon; grCode bat buoc",
                    content = @Content(schema = @Schema(implementation = GrPoRefRequest.class), examples = {
                            @ExampleObject(name = "Tao moi tu GR", value = "{\"grCode\":\"GR-001\"}"),
                            @ExampleObject(name = "Sua phieu kho",
                                    value = "{\"receiptCode\":\"INV-001\",\"grCode\":\"GR-001\",\"siteId\":30}")
                    }))
            @Valid @RequestBody GrPoRefRequest request,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.lines(RequestContext.of(cid, uid), request, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inventory-approved-quantities")
    @ActionMapping(action = Permission.VIEW)
    @Operation(operationId = "getGrPoApprovedInventoryQuantities",
            summary = "Lượng Kho đã duyệt theo batch mã GR, tối đa 200 mã",
            description = "Chỉ đọc lượng APPROVED chưa hủy trong tenant hiện tại; nhóm theo mã GR, dòng nguồn và đơn vị. "
                    + "Mỗi mã không có thực nhập trả danh sách rỗng; không dùng usage PENDING làm thực nhập.",
            responses = @ApiResponse(responseCode = "200", useReturnTypeSchema = true))
    @SuppressWarnings("unchecked")
    public ResponseEntity<BaseResponse<Map<String, List<GrPoLineResponse.ProgressLine>>>> approvedQuantities(
            @RequestHeader("cid") Long cid, @RequestHeader("uid") String uid, @RequestBody Set<String> codes) {
        try {
            return ResponseUtils.handlerSuccess(references.approvedProgressSnapshot(RequestContext.of(cid, uid), codes));
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }

    @GetMapping("/{code}/inventory-progress")
    @ActionMapping(action = Permission.VIEW)
    @Operation(operationId = "getGrPoInventoryProgress", summary = "Đối soát lượng Kho theo dòng GR nguồn",
            description = "Snapshot đầy đủ của một GR trong tenant hiện tại; số lượng nhóm theo dòng, đơn vị và trạng thái.",
            responses = @ApiResponse(responseCode = "200", useReturnTypeSchema = true))
    @SuppressWarnings("unchecked")
    public ResponseEntity<BaseResponse<List<GrPoLineResponse.ProgressLine>>> progress(@RequestHeader("cid") Long cid,
                                                                                      @RequestHeader("uid") String uid,
                                                                                      @PathVariable String code) {
        try {
            return ResponseUtils.handlerSuccess(references.progressSnapshot(RequestContext.of(cid, uid), code));
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }

    @GetMapping("/{code}/integration-attempts")
    @ActionMapping(action = Permission.VIEW)
    @Operation(operationId = "getGrPoIntegrationAttempts", summary = "Lịch sử nhận Kafka và callback GR",
            description = "Tối đa 20 lần xử lý gần nhất trong tenant hiện tại; không trả stack trace.",
            responses = @ApiResponse(responseCode = "200", useReturnTypeSchema = true))
    @SuppressWarnings("unchecked")
    public ResponseEntity<BaseResponse<List<GrPoLineResponse.ProgressAttempt>>> attempts(@RequestHeader("cid") Long cid,
                                                                                         @RequestHeader(
                                                                                                 "uid") String uid,
                                                                                         @PathVariable String code) {
        try {
            return ResponseUtils.handlerSuccess(references.progressAttempts(RequestContext.of(cid, uid), code));
        } catch (Exception failure) {
            return ResponseUtils.handlerException(failure);
        }
    }
}

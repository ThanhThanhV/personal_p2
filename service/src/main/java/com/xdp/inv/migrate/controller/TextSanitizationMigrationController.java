package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.text.TextSanitizationCleanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationRequest;
import com.xdp.inv.migrate.dto.text.TextSanitizationScanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationTableColumns;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.text.TextSanitizationMigrationService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@org.springframework.aot.hint.annotation.RegisterReflectionForBinding(TextSanitizationTableColumns.class)
@RequestMapping("/migrate-data/text-sanitizer")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Text Sanitization Migration",
        description = "Công cụ migration có kiểm soát để preview và loại Unicode control code lỗi theo tenant, "
                + "bảng, cột và ID. Luôn scan trước, chỉ clean các ID đã xác nhận.")
public class TextSanitizationMigrationController {

    TextSanitizationMigrationService service;

    @GetMapping("/tables")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(operationId = "listTextSanitizationTables", summary = "Danh sách bảng để chọn trên UI",
            description = "Lấy bảng từ ApplicationConstants.EntityType, loại alias trùng và chỉ trả base table "
                    + "đã tồn tại trong DB_SCHEMA, có id/company_id. Không đọc dữ liệu nghiệp vụ.")
    public ResponseEntity<?> tables(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String key
    ) {
        try {
            authorizeMetadata(key);
            return ResponseUtils.handlerSuccess(service.tables(RequestContext.of(cid, uid)));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @GetMapping("/columns")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(operationId = "listTextSanitizationColumns", summary = "Lấy cột text theo một hoặc nhiều bảng",
            description = "Truyền tableName=item hoặc tableName=item,site (tối đa 100 bảng). "
                    + "Trả danh sách theo từng bảng, chỉ gồm text/varchar/char và bỏ audit/id/company_id. "
                    + "Có thể truyền tên bảng ngoài danh mục nếu là base table hợp lệ trong DB_SCHEMA có id/company_id. "
                    + "UI dùng columns trả về để chọn, sau đó gửi tối đa 20 cột mỗi request scan/clean.")
    @ApiResponse(responseCode = "200", description = "Danh sách bảng và các cột có thể chọn",
            content = @Content(array = @io.swagger.v3.oas.annotations.media.ArraySchema(
                    schema = @Schema(implementation = TextSanitizationTableColumns.class))))
    public ResponseEntity<?> columns(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String key,
            @Parameter(description = "Tên bảng vật lý; phân cách bằng dấu phẩy hoặc lặp lại query parameter",
                    example = "item,site", required = true)
            @RequestParam("tableName") List<String> tableNames
    ) {
        try {
            authorizeMetadata(key);
            return ResponseUtils.handlerSuccess(service.columns(RequestContext.of(cid, uid), tableNames));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    private void authorizeMetadata(String key) {
        if (!MigrationKeyPolicy.isAllowed(key)) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }
    }

    @PostMapping("/scan")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(
            operationId = "scanInvalidTextCharacters",
            summary = "Quét ký tự điều khiển lỗi trong các cột text",
            description = "Read-only và chỉ quét dữ liệu thuộc cid hiện tại. Có thể truyền tối đa 500 ids hoặc bỏ ids "
                    + "để quét dần toàn tenant bằng keyset cursor, tối đa 200 dòng/trang. Dùng nextAfterId làm afterId "
                    + "cho đến khi hasMore=false. Response trả giá trị gốc dạng escaped, preview giá trị mới, vị trí, "
                    + "loại Unicode control code, ảnh hưởng và nguyên nhân có thể xảy ra. Mỗi request timeout sau 30 "
                    + "giây. Sau khi clean hết batch, chạy lại từ afterId rỗng để bắt dữ liệu thay đổi khi cursor đã đi qua.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Quét thành công, kể cả khi issues rỗng",
                    content = @Content(schema = @Schema(implementation = TextSanitizationScanResponse.class))),
            @ApiResponse(responseCode = "400", description = "Sai key, bảng/cột/ID/cursor/limit không hợp lệ",
                    content = @Content),
            @ApiResponse(responseCode = "403", description = "Không có quyền UPDATE để chạy migration",
                    content = @Content),
            @ApiResponse(responseCode = "500", description = "Lỗi truy vấn hoặc lỗi xử lý nội bộ",
                    content = @Content)
    })
    public ResponseEntity<?> scan(
            @Parameter(description = "ID công ty/tenant được phép quét", required = true, example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người thực hiện để phân quyền và lưu vết", example = "migration-operator")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Khóa bảo mật migration; dùng khi không truyền key trong body",
                    example = "<migration-key>")
            @RequestParam(value = "key", required = false) String queryKey,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    description = "Bảng, danh sách cột và phạm vi ID/cursor cần quét",
                    content = @Content(schema = @Schema(implementation = TextSanitizationRequest.class),
                            examples = @ExampleObject(name = "Scan item.name của company 137", value = """
                                    {"tableName":"item","columns":["name"],"afterId":null,"limit":100}
                                    """)))
            @RequestBody TextSanitizationRequest request
    ) {
        try {
            authorize(queryKey, request);
            return ResponseUtils.handlerSuccess(service.scan(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/clean")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(
            operationId = "cleanInvalidTextCharacters",
            summary = "Làm sạch ký tự điều khiển lỗi theo danh sách ID",
            description = "Bắt buộc truyền 1-500 ids đã đối chiếu qua API scan. Service đọc lại giá trị hiện tại trong "
                    + "transaction, chỉ cập nhật ô thực sự lỗi và dùng optimistic condition trên toàn bộ cột được chọn. "
                    + "Dòng bị sửa đồng thời không bị ghi đè mà được trả trong conflictIds. Cache item/site/warehouse/"
                    + "category của các ID cập nhật thành công được xóa sau commit. Transaction timeout sau 30 giây.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Batch xử lý xong; kiểm tra conflictIds trước batch tiếp theo",
                    content = @Content(schema = @Schema(implementation = TextSanitizationCleanResponse.class))),
            @ApiResponse(responseCode = "400", description = "Sai key, thiếu ids hoặc bảng/cột/ID không hợp lệ",
                    content = @Content),
            @ApiResponse(responseCode = "403", description = "Không có quyền UPDATE để chạy migration",
                    content = @Content),
            @ApiResponse(responseCode = "500", description = "Lỗi cập nhật DB hoặc xóa cache",
                    content = @Content)
    })
    public ResponseEntity<?> clean(
            @Parameter(description = "ID công ty/tenant được phép cập nhật", required = true, example = "137")
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người thực hiện để phân quyền và lưu vết", example = "migration-operator")
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Khóa bảo mật migration; dùng khi không truyền key trong body",
                    example = "<migration-key>")
            @RequestParam(value = "key", required = false) String queryKey,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    description = "Bảng, danh sách cột và các ID đã được operator xác nhận từ kết quả scan",
                    content = @Content(schema = @Schema(implementation = TextSanitizationRequest.class),
                            examples = @ExampleObject(name = "Clean item.name của company 137", value = """
                                    {"tableName":"item","columns":["name"],"ids":[10001,10002]}
                                    """)))
            @RequestBody TextSanitizationRequest request
    ) {
        try {
            authorize(queryKey, request);
            return ResponseUtils.handlerSuccess(service.clean(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    private void authorize(String queryKey, TextSanitizationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required.");
        }
        if (request.getKey() == null && queryKey != null) {
            request.setKey(queryKey);
        }
        authorizeMetadata(request.getKey());
    }
}

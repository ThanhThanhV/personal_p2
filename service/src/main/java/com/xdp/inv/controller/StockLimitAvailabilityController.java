package com.xdp.inv.controller;

import com.xdp.inv.dto.request.StockLimitAvailabilityRequest;
import com.xdp.inv.dto.response.StockLimitAvailabilityRow;
import com.xdp.inv.service.stock.StockLimitAvailabilityService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Tag(name = "StockLimitController")
@RegisterReflectionForBinding({StockLimitAvailabilityRequest.class, StockLimitAvailabilityRow.class})
public class StockLimitAvailabilityController {
    private final StockLimitAvailabilityService service;

    @PostMapping("/stock-limit/availability")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Tra tồn kèm Min/Max cho nhiều hàng hóa/site/kho",
            description = """
                    itemCodes bắt buộc, siteCodes/warehouseCodes tùy chọn, mỗi tập tối đa 500 mã.
                    Trả các dòng tồn khớp bộ lọc theo Item/site/kho/vị trí, kèm minOnHand/maxOnHand của Item.
                    Không tổng hợp, không so sánh ngưỡng; không có dữ liệu tồn thì trả mảng rỗng.
                    Không truyền ngày: tồn hiện tại. Có fromDate/toDate: tồn lũy kế trước toDate (exclusive),
                    gồm cả số dư trước fromDate; không phải riêng phát sinh trong khoảng.
                    Chỉ fromDate: cuối kỳ là thời điểm request. Chỉ toDate: cộng lịch sử từ đầu.
                    fromDate phải nhỏ hơn cuối kỳ; ngày ISO-8601 có offset. Giữ và Min/Max luôn hiện tại,
                    không diễn giải là giữ/ngưỡng có hiệu lực trong quá khứ.
                    Không có Min/Max vẫn trả dòng tồn, ngưỡng để null; minMaxUnit là đơn vị của ngưỡng tại MD.
                    Không chặn, không giữ hàng, không ghi lịch sử hoặc dữ liệu. Mã không tồn tại không có dòng khớp.
                    """)
    @ApiResponse(responseCode = "200", description = "Envelope code=0, data là danh sách; lỗi theo envelope hiện hữu",
            content = @Content(schema = @Schema(implementation = AvailabilityEnvelope.class)))
    public ResponseEntity<?> availability(@RequestHeader("cid") Long cid,
            @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @RequestBody StockLimitAvailabilityRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), request));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }

    @Schema(name = "StockLimitAvailabilityEnvelope")
    public static class AvailabilityEnvelope extends BaseResponse<List<StockLimitAvailabilityRow>> { }
}

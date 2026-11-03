package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilitySummary;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Set;

/**
 * Điều phối tra cứu số tồn, giữ và khả dụng; không đọc chi tiết phiếu hoặc gọi service khác.
 *
 * <p>Luồng xử lý: kiểm bộ lọc → chốt khoảng Instant → đọc snapshot DB một lần
 * → bổ sung metadata phân trang.</p>
 *
 * <p>Cùng một cấu trúc trả về số tồn, số giữ và khả dụng. Có ngày thì số tồn được
 * tính từ history; giữ vẫn là hiện tại. Khả dụng là số tồn đã chọn trừ phần giữ này,
 * không diễn giải thành lịch sử giữ ở cuối khoảng.</p>
 */
@Service
@RequiredArgsConstructor
@RegisterReflectionForBinding({
        ItemWarehouseAvailabilityRequest.class,
        ItemWarehouseAvailabilityResponse.class,
        ItemWarehouseAvailabilityRow.class,
        ItemWarehouseAvailabilityListRequest.class,
        ItemWarehouseAvailabilityListResponse.class,
        ItemWarehouseAvailabilitySummary.class
})
public class ItemWarehouseAvailabilityService {

    private final ItemWarehouseAvailabilityRepo repository;

    /**
     * Đọc số dư và tổng giữ SO/DO/GI trong một snapshot DB.
     * Repository tự mở transaction chỉ đọc, không nạp phiếu hoặc HTTP enrich.
     */
    public ItemWarehouseAvailabilityResponse search(RequestContext context, ItemWarehouseAvailabilityRequest request) {
        validate(context, request);

        // Chỉ cần một đầu ngày là bật lịch sử. Thiếu cuối kỳ thì chốt ở thời điểm request.
        boolean historical = request.getFromDate() != null || request.getToDate() != null;
        Instant toDate = historical
                ? (request.getToDate() == null ? context.getRequestTime() : request.getToDate()) : null;

        if (request.getFromDate() != null && !request.getFromDate().isBefore(toDate)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }

        ItemWarehouseAvailabilityResponse response = repository.search(
                context.getCompanyId(), request, toDate, historical);

        response.setPage(request.getPage());
        response.setSize(request.getSize());

        return response;
    }

    /**
     * Danh sách chỉ đọc tồn khi có cả nhà máy và hàng hóa. Ngày chỉ quyết định nguồn tồn;
     * giữ vẫn là hiện tại, cùng quy tắc với availability theo bucket.
     */
    public ItemWarehouseAvailabilityListResponse list(
            RequestContext context,
            ItemWarehouseAvailabilityListRequest request
    ) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || invalidIds(request.getSiteIds()) || invalidIds(request.getItemIds())
                || invalidIds(request.getWarehouseIds()) || invalidIds(request.getLocationIds())
                || invalidCodes(request.getSiteCodes()) || invalidCodes(request.getItemCodes())
                || invalidCodes(request.getWarehouseCodes()) || invalidCodes(request.getLocationCodes())) {
            throw new BusinessException(ValidationCode.request_invalid);
        }

        boolean historical = request.getFromDate() != null || request.getToDate() != null;
        Instant toDate = historical
                ? (request.getToDate() == null ? context.getRequestTime() : request.getToDate()) : null;
        if (request.getFromDate() != null && !request.getFromDate().isBefore(toDate)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }

        // Chặn bộ lọc thiếu ngay tại service, không biến tập rỗng thành truy vấn toàn bộ tồn.
        if ((isEmpty(request.getSiteCodes()) && isEmpty(request.getSiteIds()))
                || (isEmpty(request.getItemCodes()) && isEmpty(request.getItemIds()))) {
            ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
            response.setModeSum(request.getModeSum());
            return response;
        }

        return repository.list(context.getCompanyId(), request, toDate, historical);
    }

    private boolean isEmpty(Set<?> values) {
        return values == null || values.isEmpty();
    }

    private boolean invalidCodes(Set<String> codes) {
        return codes != null && (codes.size() > 500
                || codes.stream().anyMatch(code -> code == null || code.isBlank()));
    }

    /** Kiểm ở service boundary để caller nội bộ cũng phải tuân thủ tenant và giới hạn đọc. */
    private void validate(RequestContext context, ItemWarehouseAvailabilityRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || request.getPage() < 0 || request.getSize() < 1 || request.getSize() > 200
                || invalidIds(request.getItemIds()) || invalidIds(request.getWarehouseIds())
                || invalidIds(request.getSiteIds()) || invalidIds(request.getLocationIds())) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    /** Tập null/rỗng không lọc; tập có phần tử chỉ chấp nhận tối đa 500 ID dương, không có sentinel. */
    private boolean invalidIds(Set<Long> ids) {
        return ids != null && (ids.size() > 500 || ids.stream().anyMatch(id -> id == null || id <= 0));
    }
}

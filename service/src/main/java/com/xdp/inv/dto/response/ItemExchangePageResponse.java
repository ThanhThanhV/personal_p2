package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;
import java.util.List;

/** Contract phan trang on dinh cho UI, khong phu thuoc JSON noi bo cua Spring Page. */
@Schema(description = "Trang dữ liệu quy đổi; page bắt đầu từ 0")
@Deprecated(forRemoval = true)
public record ItemExchangePageResponse<T>(List<T> content, int page, int size,
        long totalElements, int totalPages, boolean first, boolean last) {
    public static <T> ItemExchangePageResponse<T> of(Page<T> result) {
        return new ItemExchangePageResponse<>(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages(), result.isFirst(), result.isLast());
    }
}

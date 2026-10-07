package com.xdp.inv.wms.request.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.*;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload tìm kiếm Yêu cầu Kho WMS")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestSearch extends XDPBaseDTO {

    @Schema(description = "Danh sách ID phiếu yêu cầu cụ thể cần lọc")
    Set<Long> ids;

    @Schema(description = "Từ khóa tìm kiếm (Mã yêu cầu, Nhà cung cấp, Diễn giải)", example = "REQ-GR")
    String keyword;

    @Schema(description = "Loại yêu cầu kho (REQ-GR, REQ-GI, REQ-TRANSFER, REQ-ADJ)", example = "REQ-GR")
    String type;

    @Schema(description = "Mode yêu cầu kho hiện hành (DIRECT hoặc PO)",
            allowableValues = {"DIRECT", "PO", "1", "2"}, example = "DIRECT")
    String mode;

    @Schema(description = "Danh sách phương thức (đa chọn): [\"DIRECT\", \"PO\"] hoặc [1, 2]")
    List<Object> modes;

    @Schema(description = "Trạng thái phê duyệt chứng từ (1: STATUS_APPROVED, 5: STATUS_NEW...)", example = "1")
    Integer status;

    @Schema(description = "Lọc công việc theo quy trình workflow (-1: Tất cả, 0: Phiếu tôi tạo, 1: Việc cần tôi duyệt, 2: Việc tôi đã duyệt)", example = "-1")
    Integer statusWork;

    // Filter by createdDate
    Instant fromDate;

    Instant toDate;

    public Set<Long> getSafeIdsSet() {
        if (ids == null || ids.isEmpty()) {
            return Collections.singleton(-1L);
        }
        return ids;
    }

    public Set<String> getTypes() {
        if (StringUtils.isNotEmpty(type)) {
            return Collections.singleton(type.trim());
        }
        return Collections.singleton("#");
    }

    public Set<Integer> getStatuses() {
        if (status != null) {
            return Collections.singleton(status);
        }
        return Collections.singleton(-1);
    }

    public Set<String> getResolvedModesSet() {
        List<String> list = getResolvedModes();

        if (mode != null && !mode.isBlank()) {
            if (list == null || list.isEmpty()) {
                return Set.of(mode);
            }

            Set<String> result = new HashSet<>(list);
            result.add(mode);
            return result;
        }

        if (list == null || list.isEmpty()) {
            return Collections.singleton("#");
        }
        return new HashSet<>(list);
    }

    public Integer getSafeStatusWork() {
        return statusWork != null ? statusWork : -1;
    }

    public List<String> getResolvedModes() {
        List<String> result = new ArrayList<>();
        if (modes != null && !modes.isEmpty()) {
            for (Object obj : modes) {
                if (obj == null) continue;
                String strVal = String.valueOf(obj).trim();
                if ("1".equals(strVal)) {
                    result.add(ApplicationConstants.WmsRequestMode.DIRECT.getCode());
                } else if ("2".equals(strVal)) {
                    result.add(ApplicationConstants.WmsRequestMode.PO.getCode());
                } else {
                    result.add(strVal);
                }
            }
        } else if (StringUtils.isNotEmpty(mode)) {
            String strVal = mode.trim();
            if ("1".equals(strVal)) {
                result.add(ApplicationConstants.WmsRequestMode.DIRECT.getCode());
            } else if ("2".equals(strVal)) {
                result.add(ApplicationConstants.WmsRequestMode.PO.getCode());
            } else {
                result.add(strVal);
            }
        }
        if (result.isEmpty()) {
            return Collections.singletonList("#");
        }
        return result;
    }

    public String getSafeKeyword() {
        return StringUtils.isNotEmpty(keyword) ? keyword.trim() : "#";
    }

    public String getSafeType() {
        return StringUtils.isNotEmpty(type) ? type.trim() : "#";
    }

    public Integer getSafeStatus() {
        return status != null ? status : -1;
    }
}

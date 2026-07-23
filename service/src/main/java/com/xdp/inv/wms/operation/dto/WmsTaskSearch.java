package com.xdp.inv.wms.operation.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.*;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload tìm kiếm Tác vụ Vận hành WMS")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskSearch extends XDPBaseDTO {

    @Schema(description = "Danh sách ID task cụ thể cần lọc")
    Set<Long> ids;

    @Schema(description = "Loại tác vụ (PUT_AWAY, PICKING, TRANSFER, AUDIT)", example = "PUT_AWAY")
    String taskType;

    @Schema(description = "Trạng thái vận hành (NEW, IN_PROGRESS, COMPLETED, CANCELLED)", example = "NEW")
    String state;

    @Schema(description = "Trạng thái chứng từ (1: STATUS_APPROVED...)", example = "1")
    Integer status;

    @Schema(description = "Từ khóa tìm kiếm (Mã tác vụ, Mã người thực hiện)", example = "TSK-PUT")
    String keyword;

    @Schema(description = "Phương thức tác vụ", example = "DIRECT")
    String mode;

    @Schema(description = "Danh sách phương thức (đa chọn): [\"DIRECT\", \"PO\"] hoặc [1, 2]")
    List<Object> modes;

    @Schema(description = "Lọc công việc theo quy trình workflow (-1: Tất cả, 0: Phiếu tôi tạo, 1: Việc cần tôi duyệt, 2: Việc tôi đã duyệt)", example = "-1")
    Integer statusWork;

    public Set<Long> getSafeIdsSet() {
        if (ids == null || ids.isEmpty()) {
            return Collections.singleton(-1L);
        }
        return ids;
    }

    public Set<String> getTaskTypes() {
        if (StringUtils.isNotEmpty(taskType)) {
            return Collections.singleton(taskType.trim());
        }
        return Collections.singleton("#");
    }

    public Set<String> getStates() {
        if (StringUtils.isNotEmpty(state)) {
            return Collections.singleton(state.trim());
        }
        return Collections.singleton("#");
    }

    public Set<Integer> getStatuses() {
        if (status != null) {
            return Collections.singleton(status);
        }
        return Collections.singleton(-1);
    }

    public Integer getSafeStatusWork() {
        return statusWork != null ? statusWork : -1;
    }

    public Collection<Long> getSafeIds() {
        if (ids == null || ids.isEmpty()) {
            return Collections.singleton(-1L);
        }
        return ids;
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

    public String getSafeTaskType() {
        return StringUtils.isNotEmpty(taskType) ? taskType.trim() : "#";
    }

    public String getSafeState() {
        return StringUtils.isNotEmpty(state) ? state.trim() : "#";
    }

    public String getSafeKeyword() {
        return StringUtils.isNotEmpty(keyword) ? keyword.trim() : "#";
    }
}

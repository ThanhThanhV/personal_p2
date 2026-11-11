package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Deprecated(forRemoval = true)
public class CategoryRequest {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID cấp cha")
    private Long parentId;
    @Schema(description = "Tên đối tượng")
    private String name;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;
    //tài khoản hoạch toán kế toán
    @Schema(description = "tài khoản hoạch toán kế toán")
    private String accountId;
    //tài khoản doanh thu
    @Schema(description = "Revenue tài khoản")
    private String revenueAccount;
    //Cost of goods sold account: tài khoản giá vốn
    @Schema(description = "Cost of goods sold account: tài khoản giá vốn")
    private String cogsAccount;
    @Schema(description = "Vật tư/hàng hóa loại")
    private String itemType;
    @Schema(description = "Locale")
    private Map<String, Object> locale;
    @Schema(description = "Props")
    private Map<String,Object> props;
    @Schema(description = "Mô tả / Ghi chú")
    private String description;
    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
    private String prefix;

}
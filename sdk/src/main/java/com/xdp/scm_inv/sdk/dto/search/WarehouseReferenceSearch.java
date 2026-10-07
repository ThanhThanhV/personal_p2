package com.xdp.scm_inv.sdk.dto.search;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

@Getter
@Setter
@Schema(description = "Bộ lọc danh sách kho theo site và vị trí kho")
public class WarehouseReferenceSearch {

    @Schema(description = "Danh sách ID site; bắt buộc với API tra theo site và vị trí, tối đa 200 giá trị",
            example = "[1001,1002]")
    private Set<Long> siteIds;

    @Schema(description = "Danh sách ID vị trí kho hoặc ID kho dùng như vị trí, tối đa 200 giá trị",
            example = "[3001]")
    private Set<Long> locationIds;

    @Schema(description = "Danh sách mã vị trí kho hoặc mã kho dùng như vị trí, tối đa 200 giá trị",
            example = "[\"BIN-A01\"]")
    private Set<String> locationCodes;

    @Schema(description = "Áp dụng quyền theo site của người dùng hiện tại; mặc định false",
            defaultValue = "false", example = "false")
    private Boolean isPermission = false;

    @JsonIgnore
    public boolean isPermission() {
        return Boolean.TRUE.equals(isPermission);
    }
}
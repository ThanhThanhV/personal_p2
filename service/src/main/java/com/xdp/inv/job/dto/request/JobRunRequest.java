package com.xdp.inv.job.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.HashMap;
import java.util.Map;

@Data
@Schema(description = "Tham số gửi cho job; WarehouseMonthlySummary nhận action/year/month/fromDate/toDate")
public class JobRunRequest {

    @Schema(description = "Map tham số nghiệp vụ của job")
    private Map<String, Object> params = new HashMap<>();

}

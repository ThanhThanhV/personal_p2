package com.xdp.inv.job.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
@Schema(description = "Bộ lọc danh sách các lần thực thi job")
public class JobExecutionSearchRequest {

    private String jobCode;
    private List<String> jobCodes;
    private Integer status;
    private List<Integer> statuses;
    private String triggerSource;
    private List<String> triggerSources;
    private String parentExecutionId;
    private String executionId;
    private String runBy;
    private Instant fromDate;
    private Instant toDate;
}

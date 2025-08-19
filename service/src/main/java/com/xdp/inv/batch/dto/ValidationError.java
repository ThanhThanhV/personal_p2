package com.xdp.inv.batch.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ValidationError {
    private String field;
    private String message;
    private Long rowNumber;
    private LocalDateTime timestamp;
    private String severity;
    private String errorCode;
    private Map<String, Object> context;
}

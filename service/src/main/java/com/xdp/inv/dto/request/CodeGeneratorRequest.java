package com.xdp.inv.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CodeGeneratorRequest {
    @NotBlank(message = "Entity is required")
    private String entity;

    @Builder.Default
    private String type = "DEFAULT";

    private String pattern;

    private String reset;

    private String policy;

    private Long seq;

    @Builder.Default
    private Long initSeq=0L;

    @NotNull(message = "Min sequence length is required")
    private Integer minSeqLength;

    @NotNull(message = "Max sequence is required")
    private Long maxSeq;
    private Integer status;

    public String getPattern() {
        if (pattern != null) {
            return pattern.toUpperCase();
        }
        return null;
    }


}

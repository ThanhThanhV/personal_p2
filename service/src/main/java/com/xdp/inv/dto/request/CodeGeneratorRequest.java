package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(description = "Entity")
    private String entity;

    @Builder.Default
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type = "DEFAULT";

    @Schema(description = "Pattern")
    private String pattern;

    @Schema(description = "Reset")
    private String reset;

    @Schema(description = "Policy")
    private String policy;

    @Schema(description = "Seq")
    private Long seq;

    @Builder.Default
    @Schema(description = "Init seq")
    private Long initSeq=0L;

    @NotNull(message = "Min sequence length is required")
    @Schema(description = "Min seq length")
    private Integer minSeqLength;

    @NotNull(message = "Max sequence is required")
    @Schema(description = "Max seq")
    private Long maxSeq;
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;

    public String getPattern() {
        if (pattern != null) {
            return pattern.toUpperCase();
        }
        return null;
    }


}

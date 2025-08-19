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
    
    @NotBlank(message = "Type is required")
    private String type;
    
    private String pattern;
    
    private String reset;
    
    private String policy;

    private Long seq;
    
    @NotNull(message = "Min sequence length is required")
    private Integer minSeqLength;
    
    @NotNull(message = "Max sequence is required")
    private Integer maxSeq;
}

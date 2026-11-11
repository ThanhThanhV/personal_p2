package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class ItemAttributeRequest {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    String code;    // code attribute

    String value;   // "1;2;3" hoặc "A;B"

    @Schema(description = "Values")
    List<Object> values;

}

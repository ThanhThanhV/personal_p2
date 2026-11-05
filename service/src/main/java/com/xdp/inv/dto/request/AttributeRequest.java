package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.dto.AttributeDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class AttributeRequest {

    @Builder.Default
    List<AttributeDTO> attributes = new ArrayList<>();

    @Builder.Default
    List<Long> deleteIds = new ArrayList<>();

}

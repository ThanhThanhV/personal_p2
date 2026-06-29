package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.Set;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PricingConfigRequest {

    String type; // item_site

    String configType; //COMPANY/SITE

    String period;

    @NotNull(message = "Trạng thái không được để trống")
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    @NotNull(message = "Ngày hiệu lực từ không được để trống")
    @Schema(description = "Effective from")
    Instant effectiveFrom;

    @NotNull(message = "Ngày hiệu lực đến không được để trống")
    @Schema(description = "Effective to")
    Instant effectiveTo;

    @NotEmpty(message = "Phương pháp tính giá không được để trống")
    @Schema(description = "Methods")
    Set<String> methods;

    String avgMethod;
}

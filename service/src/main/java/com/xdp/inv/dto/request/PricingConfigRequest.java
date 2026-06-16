package com.xdp.inv.dto.request;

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

    @NotNull(message = "Trạng thái không được để trống")
    Integer status;

    @NotNull(message = "Ngày hiệu lực từ không được để trống")
    Instant effectiveFrom;

    @NotNull(message = "Ngày hiệu lực đến không được để trống")
    Instant effectiveTo;

    @NotEmpty(message = "Phương pháp tính giá không được để trống")
    Set<String> methods;
}

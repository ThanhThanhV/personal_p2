package com.xdp.inv.dto.md;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class CurrencyDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Base")
    boolean base;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

}

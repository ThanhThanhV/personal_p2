package com.xdp.inv.dto.md;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.vertx.core.json.JsonObject;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionTypeDTO implements Serializable {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    @Schema(description = "ID document loại")
    Long documentTypeId;

    public static List<TransactionTypeDTO> of(List<Map<String, Object>> raws) {
        return raws.stream().map(TransactionTypeDTO::of).toList();
    }

    public static TransactionTypeDTO of(Map<String, Object> raw) {
        return new JsonObject(raw).mapTo(TransactionTypeDTO.class);

    }

}

package com.xdp.inv.dto.md;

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

    Long id;

    String name;

    String code;

    String type;

    Integer status;

    Long documentTypeId;

    public static List<TransactionTypeDTO> of(List<Map<String, Object>> raws) {
        return raws.stream().map(TransactionTypeDTO::of).toList();
    }

    public static TransactionTypeDTO of(Map<String, Object> raw) {
        return new JsonObject(raw).mapTo(TransactionTypeDTO.class);

    }

}

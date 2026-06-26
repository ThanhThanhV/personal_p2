package com.xdp.inv.dto.md;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionTypeDetailDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;
    @Schema(description = "ID hệ thống tài khoản (COA)")
    Long coaId;
    @Schema(description = "ID set of books")
    Long setOfBooksId;
    @Schema(description = "ID transaction loại")
    Long transactionTypeId;
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Long status;
    @Schema(description = "Items")
    List<AccountDTO> items;

    public static List<TransactionTypeDetailDTO> of(List<Map<String, Object>> raws) {
        return raws.stream().map(TransactionTypeDetailDTO::of).toList();
    }

    public static TransactionTypeDetailDTO of(Map<String, Object> raw) {
        JsonObject item = new JsonObject(raw);
        List<AccountDTO> accounts = of(item.getJsonArray("items"));
        return TransactionTypeDetailDTO.builder().id(item.getLong("id")).coaId(item.getLong("coaId")).
                setOfBooksId(item.getLong("setOfBooksId")).transactionTypeId(item.getLong("transactionTypeId")).items(accounts).build();
    }

    public static AccountDTO of(JsonObject account) {
        return AccountDTO.builder().id(account.getLong("id")).coaId(account.getLong("transCoaId")).
                code(account.getString("accountCode")).name(account.getString("accountName")).build();
    }

    public static List<AccountDTO> of(JsonArray items) {
        List<AccountDTO> accounts = new ArrayList<>();
        items.forEach(account -> {
            accounts.add(of((JsonObject) account));
        });
        return accounts;
    }

}

package com.xdp.inv.dto.md;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class TransactionTypeDetailDto {
    Long id;
    Long coaId;
    Long setOfBooksId;
    Long transactionTypeId;
    Long status;
    List<AccountDto> items;

    public static List<TransactionTypeDetailDto> of(List<Map<String,Object>> raws) {
        return raws.stream().map(TransactionTypeDetailDto::of).toList();
    }

    public static TransactionTypeDetailDto of(Map<String,Object> raw) {
        JsonObject item=new JsonObject(raw);
        List<AccountDto> accounts=  of(item.getJsonArray("items"));
        return TransactionTypeDetailDto.builder().id(item.getLong("id")).coaId(item.getLong("coaId")).
                setOfBooksId(item.getLong("setOfBooksId")).transactionTypeId(item.getLong("transactionTypeId")).items(accounts).build();
    }

    public static AccountDto of(JsonObject account ){
        return AccountDto.builder().id(account.getLong("id")).coaId(account.getLong("transCoaId")).
                code(account.getString("accountCode")).name(account.getString("accountName")).build();
    }

    public static List<AccountDto> of(JsonArray items ){
        List<AccountDto> accounts = new ArrayList<>();
        items.forEach(account->{
            accounts.add(of((JsonObject) account));
        });
        return accounts;
    }

}

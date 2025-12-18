package com.xdp.inv.handler.import_data.dto;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.utils.MessageContext;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportErrors {

    Map<Long, List<String>> header = new LinkedHashMap<>();
    Map<Long, List<String>> transactions = new LinkedHashMap<>();

    public boolean hasError() {
        return !header.isEmpty() || !transactions.isEmpty();
    }

    public void addHeader(Long headerId, ApplicationConstants.ValidationCode code) {
        header.computeIfAbsent(headerId, k -> new ArrayList<>()).add(MessageContext.getMessage(code.getMsg()));
    }

    public void addTransaction(Long transactionId, ApplicationConstants.ValidationCode code) {
        transactions.computeIfAbsent(transactionId, k -> new ArrayList<>()).add(MessageContext.getMessage(code.getMsg()));
    }

}

package com.xdp.inv.handler.import_data.dto;

import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportErrors {

    Map<Long, List<InfoMessageDTO>> headers = new LinkedHashMap<>();
    Map<Long, List<InfoMessageDTO>> transactions = new LinkedHashMap<>();

    public boolean hasError() {
        return ObjectUtils.isNotEmpty(headers) || ObjectUtils.isNotEmpty(transactions);
    }

    public void addHeader(Long headerId, String field, ApplicationConstants.ValidationCode code) {
        headers
                .computeIfAbsent(headerId, k -> new ArrayList<>())
                .add(buildMessage(field, code));
    }

    public void addTransaction(Long transactionId, String field, ApplicationConstants.ValidationCode code) {
        transactions
                .computeIfAbsent(transactionId, k -> new ArrayList<>())
                .add(buildMessage(field, code));
    }

    public void addTransaction(Long transactionId, String field, ApplicationConstants.ValidationCode code, Object... args) {
        transactions
                .computeIfAbsent(transactionId, k -> new ArrayList<>())
                .add(buildMessage(field, code, args));
    }

    private InfoMessageDTO buildMessage(String field, ApplicationConstants.ValidationCode code) {
        return InfoMessageDTO.builder()
                .field(field)
                .message(MessageContext.getMessage(code.getMsg()))
                .build();
    }

    private InfoMessageDTO buildMessage(String field, ApplicationConstants.ValidationCode code, Object... args) {
        return InfoMessageDTO.builder()
                .field(field)
                .message(MessageContext.getMessage(code.getMsg(), args))
                .build();
    }

    public void addTransactionErrors(Map<Long, List<InfoMessageDTO>> infoMessages) {
        if (ObjectUtils.isEmpty(infoMessages)) {
            return;
        }

        infoMessages.forEach((transactionId, messages) -> {
            if (ObjectUtils.isEmpty(messages)) {
                return;
            }

            transactions
                    .computeIfAbsent(transactionId, k -> new ArrayList<>())
                    .addAll(messages);
        });
    }

}

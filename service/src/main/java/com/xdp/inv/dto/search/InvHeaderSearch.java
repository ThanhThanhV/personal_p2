package com.xdp.inv.dto.search;

import com.xdp.inv.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.Set;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderSearch {

    // Tim kiem So chung tu, So hoa don
    @Builder.Default
    String keyword = "#";

    String transaction;

    // Ma loai giao dich
    @Builder.Default
    String transCode = "#";

    // Loai giao dich tim theo TransCode
    @Builder.Default
    Set<String> tranTypes = Set.of("#");

    // Ngay giao dich
    Date tranDate;

    // Ngay hoa don
    Date invoiceDate;

    // Ngay chung tu (La ngay giao dich)
    Date fromDocumentDate;

    // Ngay chung tu (La ngay giao dich)
    Date toDocumentDate;

    @Builder.Default
    Integer status = -1;

    @Builder.Default
    Set<Integer> statuses = Set.of(-1);

    Set<Long> ids;

    boolean checkFromDate;

    boolean checkToDate;

    public static void setDefaultData(InvHeaderSearch search) {
        if (search == null) {
            search = InvHeaderSearch.builder().build();
        }

        // keyword
        if (search.getKeyword() == null || search.getKeyword().isEmpty()) {
            search.setKeyword(ApplicationConstants.Symbol.HASHTAG.getValue());
        } else {
            search.setKeyword(search.getKeyword().toLowerCase());
        }

        // transaction
        if (search.getTransaction() == null || search.getTransaction().isEmpty()) {
            search.setTransaction(ApplicationConstants.Symbol.HASHTAG.getValue());
        } else {
            search.setTransaction(search.getTransaction());
        }

        // transCode
        if (search.getTransCode() == null || search.getTransCode().isEmpty()) {
            search.setTransCode(ApplicationConstants.Symbol.HASHTAG.getValue());
        } else {
            search.setTransCode(search.getTransCode().toUpperCase());
        }

        // tranTypes
        if (search.getTranTypes() == null || search.getTranTypes().isEmpty()) {
            search.setTranTypes(Set.of(ApplicationConstants.Symbol.HASHTAG.getValue()));
        }

        // statuses
        if (search.getStatuses() == null || search.getStatuses().isEmpty()) {
            search.setStatuses(Set.of(-1));
        }

        // status
        if (search.getStatus() == null) {
            search.setStatus(-1);
        }

        // fromDocumentDate
        if (ObjectUtils.isNotEmpty(search.getFromDocumentDate())) {
            search.setCheckFromDate(true);
        }

        // toDocumentDate
        if (ObjectUtils.isNotEmpty(search.getToDocumentDate())) {
            search.setCheckToDate(true);
        }

        // ids
        if (ObjectUtils.isEmpty(search.getIds())) {
            search.setIds(Set.of());
        }
    }

}

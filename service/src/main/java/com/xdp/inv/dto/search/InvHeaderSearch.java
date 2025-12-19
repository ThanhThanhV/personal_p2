package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.*;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderSearch {

    // ===== Default constants =====
    static final String DEFAULT_STRING = "#";
    static final Long DEFAULT_LONG = -1L;
    static final Integer DEFAULT_INT = -1;
    static final Set<String> DEFAULT_STRING_SET = Set.of(DEFAULT_STRING);
    static final Set<Long> DEFAULT_LONG_SET = Set.of(DEFAULT_LONG);
    static final Set<Integer> DEFAULT_INT_SET = Set.of(DEFAULT_INT);

    // Tim kiem So chung tu, So hoa don
    @Builder.Default
    String keyword = DEFAULT_STRING;

    @Builder.Default
    Set<String> transactions = DEFAULT_STRING_SET;

    // Ma loai giao dich
    @Builder.Default
    String transCode = DEFAULT_STRING;

    // Loai giao dich tim theo TransCode
    @Builder.Default
    Set<String> tranTypes = DEFAULT_STRING_SET;

    // Ngay giao dich
    Date tranDate;

    // Ngay hoa don
    Date invoiceDate;

    // Ngay chung tu
    Date fromDocumentDate;

    // Ngay chung tu
    Date toDocumentDate;

    @Builder.Default
    Integer status = DEFAULT_INT;

    // 0: Viec toi yeu cau, 1: Viec toi phai lam, 2: Viec toi da hoan thanh
    @Builder.Default
    Integer statusWork = DEFAULT_INT;

    @Builder.Default
    Set<Integer> statuses = DEFAULT_INT_SET;

    @Builder.Default
    Set<Integer> taskStatuses = DEFAULT_INT_SET;

    @Builder.Default
    Set<String> creators = DEFAULT_STRING_SET;

    Set<Long> ids;

    boolean checkFromDate;

    boolean checkToDate;

    public void setKeyword(String keyword) {
        this.keyword = ObjectUtils.isEmpty(keyword) ? DEFAULT_STRING : keyword.toLowerCase();
    }

    public void setTransactions(Set<String> transactions) {
        this.transactions = ObjectUtils.isEmpty(transactions) ? DEFAULT_STRING_SET : transactions;
    }

    public void setTransCode(String transCode) {
        this.transCode = ObjectUtils.isEmpty(transCode) ? DEFAULT_STRING : transCode.toUpperCase();
    }

    public void setTransTypes(Set<String> tranTypes) {
        this.tranTypes = ObjectUtils.isEmpty(tranTypes) ? DEFAULT_STRING_SET : tranTypes;
    }

    public void setStatus(Integer status) {
        this.status = ObjectUtils.isEmpty(status) ? DEFAULT_INT : status;
    }

    public void setStatusWork(Integer statusWork) {
        this.statusWork = ObjectUtils.isEmpty(statusWork) ? DEFAULT_INT : statusWork;
        this.taskStatuses = Optional.ofNullable(statusWork)
                .map(this::mapTaskStatus)
                .orElseGet(() ->
                        ObjectUtils.isNotEmpty(taskStatuses) ? taskStatuses : DEFAULT_INT_SET
                );
    }

    private Set<Integer> mapTaskStatus(Integer statusWork) {
        return switch (statusWork) {
            case 1 -> Set.of(0);
            case 2 -> Set.of(1, 3);
            case -1 -> Collections.emptySet();
            default -> Collections.emptySet();
        };
    }

    public void setStatuses(Set<Integer> statuses) {
        this.statuses = ObjectUtils.isEmpty(statuses) ? DEFAULT_INT_SET : statuses;
    }

    public void setCreators(Set<String> creators) {
        this.creators = ObjectUtils.isEmpty(creators) ? DEFAULT_STRING_SET : creators;
    }

    public static void setDefaultData(InvHeaderSearch search) {
        if (ObjectUtils.isEmpty(search)) {
            search = InvHeaderSearch.builder().build();
        }

        // keyword
        if (ObjectUtils.isEmpty(search.getKeyword())) {
            search.setKeyword(DEFAULT_STRING);
        } else {
            search.setKeyword(search.getKeyword().toLowerCase());
        }

        // transaction
        if (ObjectUtils.isEmpty(search.getTransactions())) {
            search.setTransactions(DEFAULT_STRING_SET);
        } else {
            search.setTransactions(search.getTransactions());
        }

        // transCode
        if (ObjectUtils.isEmpty(search.getTransCode())) {
            search.setTransCode(DEFAULT_STRING);
        } else {
            search.setTransCode(search.getTransCode().toUpperCase());
        }

        // tranTypes
        if (ObjectUtils.isEmpty(search.getTranTypes())) {
            search.setTranTypes(DEFAULT_STRING_SET);
        }

        // Creators
        if (ObjectUtils.isEmpty(search.getCreators())) {
            search.setCreators(DEFAULT_STRING_SET);
        }

        // statuses
        if (ObjectUtils.isEmpty(search.getStatuses())) {
            search.setStatuses(DEFAULT_INT_SET);
        }

        // status
        if (ObjectUtils.isEmpty(search.getStatus())) {
            search.setStatus(DEFAULT_INT);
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

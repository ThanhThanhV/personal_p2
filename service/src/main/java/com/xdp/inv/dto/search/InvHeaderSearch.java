package com.xdp.inv.dto.search;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.Set;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderSearch {

    // ===== Default constants =====
    @Schema(description = "String")
    static final String DEFAULT_STRING = "#";
    @Schema(description = "Long")
    static final Long DEFAULT_LONG = -1L;
    @Schema(description = "Int")
    static final Integer DEFAULT_INT = -1;
    static final Set<String> DEFAULT_STRING_SET = Set.of(DEFAULT_STRING);
    static final Set<Long> DEFAULT_LONG_SET = Set.of(DEFAULT_LONG);
    static final Set<Integer> DEFAULT_INT_SET = Set.of(DEFAULT_INT);

    // Tim kiem So chung tu, So hoa don
    @Builder.Default
    @Schema(description = "Keyword")
    String keyword = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Danh sách các dòng giao dịch chi tiết")
    Set<String> transactions = DEFAULT_STRING_SET;

    // Ma loai giao dich
    @Builder.Default
    @Schema(description = "Mã loại giao dịch")
    String transCode = DEFAULT_STRING;

    // Loai giao dich tim theo TransCode
    @Builder.Default
    @Schema(description = "Tran types")
    Set<String> tranTypes = DEFAULT_STRING_SET;

    // Ngay giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Tran ngày")
    Instant tranDate;

    // Ngay hoa don
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Invoice ngày")
    Instant invoiceDate;

    // Ngay chung tu
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "From document ngày")
    Instant fromDocumentDate;

    // Ngay chung tu
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "To document ngày")
    Instant toDocumentDate;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;

    // 0: Viec toi yeu cau, 1: Viec toi phai lam, 2: Viec toi da hoan thanh
    @Builder.Default
    @Schema(description = "Trạng thái work")
    Integer statusWork = DEFAULT_INT;

    @Builder.Default
    @Schema(description = "Statuses")
    Set<Integer> statuses = DEFAULT_INT_SET;

    @Builder.Default
    @Schema(description = "Creators")
    Set<String> creators = DEFAULT_STRING_SET;

    @Builder.Default
    Set<Long> ids = Set.of();

    @Builder.Default
    @Schema(description = "Check from ngày")
    Boolean checkFromDate = false;

    @Builder.Default
    @Schema(description = "Check to ngày")
    Boolean checkToDate = false;

    @Builder.Default
    @Schema(description = "Is canceled document")
    Boolean isCanceledDocument = false;

    public Set<String> getTransType() {
        return ObjectUtils.isEmpty(tranTypes) ? DEFAULT_STRING_SET : tranTypes;
    }

    public void checkFromDate(Boolean checkFromDate) {
        this.checkFromDate = checkFromDate || ObjectUtils.isNotEmpty(this.fromDocumentDate);
    }

    public void checkToDate(Boolean checkToDate) {
        this.checkToDate = checkToDate || ObjectUtils.isNotEmpty(this.toDocumentDate);
    }

    public void isCanceledDocument(Boolean isCanceledDocument) {
        this.isCanceledDocument = isCanceledDocument;
    }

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
    }

    public void setStatuses(Set<Integer> statuses) {
        this.statuses = ObjectUtils.isEmpty(statuses) ? DEFAULT_INT_SET : statuses;
    }

    public void setCreators(Set<String> creators) {
        this.creators = ObjectUtils.isEmpty(creators) ? DEFAULT_STRING_SET : creators;
    }

    public void setIds(Set<Long> ids) {
        this.ids = ObjectUtils.isEmpty(ids) ? Set.of() : ids;
    }

}

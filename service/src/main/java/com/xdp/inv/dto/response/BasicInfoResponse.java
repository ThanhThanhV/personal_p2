package com.xdp.inv.dto.response;

import com.xdp.md.sdk.dto.ItemDTO;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.RefUsageProjection;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.*;

/**
 * @deprecated Mô hình gom dữ liệu theo code của luồng hủy cũ, không bảo đảm định danh
 * chính xác location/lot. Luồng V2 dùng {@code CancellationSourceData} theo ID.
 */
@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated
public class BasicInfoResponse {

    @Builder.Default
    Map<String, ItemDTO> itemMap = new HashMap<>();

    @Builder.Default
    Map<String, LotMasterDTO> lotMasterMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteMap = new HashMap<>();

    @Builder.Default
    Map<String, List<ItemSiteHistoryDTO>> itemSiteHistoryGroupMap = new HashMap<>();

    @Builder.Default
    Map<Long, List<InvTransactionDTO>> transactionByHeader = new HashMap<>();

    @Builder.Default
    Map<Long, List<AccountResponse>> accountGroupMap = new HashMap<>();

    @Builder.Default
    Map<Long, InvHeaderDTO> headerMap = new HashMap<>();

    @Builder.Default
    Map<Long, InvHeaderDTO> headerRefMap = new HashMap<>();

    @Builder.Default
    Map<Long, List<InvTransactionDTO>> transactionGroupMap = new HashMap<>();

    @Builder.Default
    Map<Long, List<LotTransactionDTO>> lotTransactionGroupHeaderMap = new HashMap<>();

    @Builder.Default
    Map<Long, List<LotTransactionDTO>> lotTransactionGroupMap = new HashMap<>();

    @Builder.Default
    Map<String, TransactionTypeDTO> transactionTypeMap = new HashMap<>();

    @Builder.Default
    Map<String, ApInvoiceTransactionDTO> apInvoiceTransactionMap = new HashMap<>();

    @Builder.Default
    List<InvTransactionDTO> refTransactions = new ArrayList<>();

    @Builder.Default
    Map<String, BigDecimal> restoreQtyByMap = new HashMap<>();

    @Builder.Default
    List<RefUsageProjection> refUsageProjections = new ArrayList<>();

    @Builder.Default
    Set<Long> headerIds = new HashSet<>();

    @Builder.Default
    Set<String> headerCodes = new HashSet<>();

    @Builder.Default
    Set<String> refHeaderCodes = new HashSet<>();

    @Builder.Default
    Set<String> siteCodes = new HashSet<>();

    @Builder.Default
    Set<String> warehouseCodes = new HashSet<>();

    @Builder.Default
    Set<String> itemCodes = new HashSet<>();

    @Builder.Default
    Set<String> lotCodes = new HashSet<>();

    @Builder.Default
    @Schema(description = "Is công ty")
    boolean isCompany = true;

}

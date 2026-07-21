package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Tai khoan hach toan cho giao dich kho
public class InvAccountingDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID inv transaction")
    Long invTransactionId;

    @Schema(description = "ID lot transaction (dành cho giao dịch điều chuyển TRN)")
    Long lotTransactionId;

    @Schema(description = "Accounting")
    String accounting;

    @Schema(description = "ID segment")
    String segmentId;

    // Debit, Credit
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    // Loai: Gia von...
    @Schema(description = "Loại tham chiếu")
    String refType;

    // Ban te
    @Schema(description = "Số tiền/giá trị")
    BigDecimal amount;

    // He thong tai khoan
    @Schema(description = "ID hệ thống tài khoản (COA)")
    Long coaId;

    // So ke toan
    @Schema(description = "ID sổ cái kế toán (SOB)")
    Long sobId;

    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

    @Schema(description = "Hash")
    String hash;

    // Thong tin hang hoa
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Internal item ID copied from the inventory transaction for accounting traceability")
    Long itemId;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = 1;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "ID secondary giá vốn element")
    Long secondaryCostElementId;

    @JsonIgnore
    public String getHash(Long cid) {
        return buildHash(cid, getInvTransactionId(), getType(), getRefType(), getAccounting(), getCoaId(), getSobId());
    }

    public static InvAccountingDTO create(
            RequestContext context,
            BaseTransactionDTO transactionDTO,
            String type,
            String accounting,
            String description
    ) {
        Long invTransactionId = null;
        Long lotTransactionId = null;
        if (transactionDTO instanceof LotTransactionDTO lotTx) {
            lotTransactionId = lotTx.getId();
            invTransactionId = lotTx.getInvTransactionId();
        } else if (transactionDTO instanceof InvTransactionDTO invTx) {
            invTransactionId = invTx.getId();
        } else {
            invTransactionId = transactionDTO.getId();
        }

        Long coaId = transactionDTO.getCoaId();
        Long sobId = transactionDTO.getSobId();

        String requester = context.getRequester();
        Instant now = context.getRequestTime();

        Long refTxId = lotTransactionId != null ? lotTransactionId : invTransactionId;
        String hash = buildHash(context.getCompanyId(), refTxId, type, null, accounting, coaId, sobId);

        return InvAccountingDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(invTransactionId)
                .lotTransactionId(lotTransactionId)
                .accounting(accounting)
                .coaId(coaId)
                .sobId(sobId)
                .type(type)
                .amount(transactionDTO.getTotalAmount())
                .itemCode(transactionDTO.getItemCode())
                .itemId(transactionDTO.getItemId())
                .itemName(transactionDTO.getItemName())
                .description(description)
                .hash(hash)
                .companyId(context.getCompanyId())
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    public static InvAccountingDTO create(
            RequestContext context,
            InvTransactionDTO invTransactionDTO,
            String type,
            String accounting,
            String description
    ) {
        return createInternal(
                context,
                invTransactionDTO,
                type,
                null,
                accounting,
                description,
                InvTransactionDTO::getTotalAmount
        );
    }

    public static InvAccountingDTO createCogs(
            RequestContext context,
            InvTransactionDTO invTransactionDTO,
            String type,
            String accounting,
            String description,
            String transactionType
    ) {
        return createInternal(
                context,
                invTransactionDTO,
                type,
                ApplicationConstants.ItemAccountType.COGS.getValue(),
                accounting,
                description,
                dto -> applySign(dto.getAdjustCogsDiffAmount(), transactionType)
        );
    }

    private static InvAccountingDTO createInternal(
            RequestContext context,
            InvTransactionDTO invTransactionDTO,
            String type,
            String refType,
            String accounting,
            String description,
            Function<InvTransactionDTO, BigDecimal> amountExtractor
    ) {
        Long invTransactionId = invTransactionDTO.getId();
        Long coaId = invTransactionDTO.getCoaId();
        Long sobId = invTransactionDTO.getSobId();

        String requester = context.getRequester();
        Instant now = context.getRequestTime();

        String hash = buildHash(context.getCompanyId(), invTransactionId, type, refType, accounting, coaId, sobId);

        return InvAccountingDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(invTransactionId)
                .accounting(accounting)
                .coaId(coaId)
                .sobId(sobId)
                .hash(hash)
                .type(type)
                .refType(refType)
                .amount(amountExtractor.apply(invTransactionDTO))
                .itemId(invTransactionDTO.getItemId())
                .itemCode(invTransactionDTO.getItemCode())
                .itemName(invTransactionDTO.getItemName())
                .description(description)
                .companyId(context.getCompanyId())
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .status(Constants.ENTITY_ACTIVE)
                .isNew(true)
                .build();
    }

    private static BigDecimal applySign(BigDecimal amount, String transactionType) {
        if (amount == null) return BigDecimal.ZERO;

        if (Objects.equals(ApplicationConstants.TransactionType.ADJ_OUT.getValue(), transactionType)) {
            return amount.negate();
        }

        return amount;
    }

    private static String buildHash(Long companyId, Long invTransactionId, String type, String refType,
                                    String accounting, Long coaId, Long sobId) {
        return String.join("#",
                String.valueOf(companyId),
                String.valueOf(invTransactionId),
                refType == null ? StringUtils.EMPTY : refType,
                type,
                accounting,
                String.valueOf(coaId),
                String.valueOf(sobId)
        );
    }

}

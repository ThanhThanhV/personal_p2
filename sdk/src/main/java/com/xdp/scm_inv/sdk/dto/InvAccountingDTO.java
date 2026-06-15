package com.xdp.scm_inv.sdk.dto;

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

    Long id;

    Long invTransactionId;

    String accounting;

    String segmentId;

    // Debit, Credit
    String type;

    // Loai: Gia von...
    String refType;

    // Ban te
    BigDecimal amount;

    // He thong tai khoan
    Long coaId;

    // So ke toan
    Long sobId;

    String period;

    String hash;

    // Thong tin hang hoa
    Long itemId;
    String itemCode;
    String itemName;

    @Builder.Default
    Integer status = 1;

    String description;

    Long secondaryCostElementId;

    @JsonIgnore
    public String getHash(Long cid) {
        return buildHash(cid, getInvTransactionId(), getType(), getRefType(), getAccounting(), getCoaId(), getSobId());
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

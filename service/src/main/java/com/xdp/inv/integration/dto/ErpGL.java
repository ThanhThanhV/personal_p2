package com.xdp.inv.integration.dto;

import com.xdp.inv.dto.md.AccountDTO;
import com.xdp.inv.dto.md.CurrencyDTO;
import com.xdp.inv.dto.md.TransactionTypeDetailDTO;
import com.xdp.inv.dto.md.TransactionTypeDTO;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Slf4j
public class ErpGL extends GlTransHeaderDTO {

    private List<GlTransDetailsDTO> items;

    public static GlTransHeaderDTO fromDTO(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            List<InvAccountingDTO> invAccountingDTOs,
            List<CoElement> coElements
    ) throws Exception {

        TransactionTypeDTO transactionType = requireTransactionType(context, invHeaderDTO.getTransCode());
        Long currencyId = getCurrencyId(context, invHeaderDTO.getCurrency());
        Long sobId = getSetOfBookId(context, invHeaderDTO.getTransCode());

        JsonObject period = getPeriod(context, invHeaderDTO.getTransDate());
        Long fiscalYearId = period.getLong("fiscalYearId");
        Long periodId = period.getLong("id");

        List<GlTransDetailsDTO> items = fromDTO(context, invAccountingDTOs, coElements);

        return GlTransHeaderDTO.builder()
                .transactionTypeId(transactionType.getId())
                .documentTypeId(transactionType.getDocumentTypeId())
                .sobId(sobId)
                .funcId(invHeaderDTO.getId())
                .periodId(periodId)
                .referenceDocument(invHeaderDTO.getCode())
                .currencyId(currencyId)
                .exchangeType(invHeaderDTO.getExchangeType())
                .exchangeRate(invHeaderDTO.getExchangeRate())
                .docDate(invHeaderDTO.getDocumentDate())
                .postingDate(invHeaderDTO.getTransDate())
                .fiscalYearId(fiscalYearId)
                .items(items)
                .createBy(invHeaderDTO.getCreateBy())
                .updateBy(invHeaderDTO.getUpdateBy())
                .createDate(invHeaderDTO.getCreateDate())
                .modifiedDate(invHeaderDTO.getModifiedDate())
                .build();
    }

    public static List<GlTransDetailsDTO> fromDTO(RequestContext context, List<InvAccountingDTO> invAccountingDTOs, List<CoElement> coElements) {
        return invAccountingDTOs.stream().map(item -> from(context, item, coElements)).toList();
    }

    public static GlTransDetailsDTO from(RequestContext context, InvAccountingDTO dto, List<CoElement> coElements) {
        AccountDTO account = getAccountDto(context, dto.getAccounting());
        ApplicationConstants.AccountType recordType = ApplicationConstants.AccountType.valueOf(dto.getType());
        List<ErpSegments> segments = new ArrayList<>();
        if (coElements != null && !coElements.isEmpty()) {
            List<CoElement> elements = coElements.stream().filter(e -> CompareUtil.compare(e.getInvAccountId(), dto.getId())).toList();
            if (!elements.isEmpty()) {
                int count = 1;
                for (CoElement element : elements) {
                    segments.add(ErpSegments.of(element.getSegmentId(), element.getSegmentValueId(), count));
                    count++;
                }
            }

        }
        return GlTransDetailsDTO.builder()
                .accountId(account.getId())
                .description(dto.getItemCode() + "-" + dto.getItemName())
                .isTax(false)
                .recordType(recordType.getValue())
                .localAmount(dto.getAmount())
                .transactionAmount(dto.getAmount())
                .referenceItemId(dto.getItemId())
                .segments(segments)
                .secondaryCostElementId(dto.getSecondaryCostElementId())
                .build();
    }


    public static GlTransHeaderDTO from(RequestContext requestContext, InvHeader header, List<AccountResponse> accountResponseStream, List<CoElement> coElements, List<InvAccounting> invAccountingS) throws Exception {
        TransactionTypeDTO transactionTypeDto = getTransactionType(requestContext, header.getTransCode());
        if (transactionTypeDto == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_not_found);
        }
        CurrencyDTO currencyDto = getCurrency(requestContext, header.getCurrency());
        Long currencyId = null;
        if (currencyDto != null) {
            currencyId = currencyDto.getId();
        }
        TransactionTypeDetailDTO transactionTypeDetailDto = getCoa(requestContext, header.getTransCode());
        Long sobId = null;
        if (transactionTypeDetailDto != null) {
            sobId = transactionTypeDetailDto.getSetOfBooksId();
        }
        JsonObject result = getPeriod(requestContext, header.getTransDate());

        Long fiscalYearId = result.getLong("fiscalYearId");
        Long periodId = result.getLong("id");
        List<GlTransDetailsDTO> items = ErpGL.from(requestContext, accountResponseStream, coElements, invAccountingS);
        GlTransHeaderDTO dto = GlTransHeaderDTO.builder()
                .transactionTypeId(transactionTypeDto.getId())
                .documentTypeId(transactionTypeDto.getDocumentTypeId())
                .sobId(sobId)
                .funcId(header.getId())
                .createBy(header.getCreateBy()).updateBy(header.getUpdateBy()).createDate(header.getCreateDate()).modifiedDate(header.getModifiedDate())
                .periodId(periodId)
                .referenceDocument(header.getCode())
                .currencyId(currencyId)
                .exchangeRate(header.getExchangeRate())
                .exchangeType(header.getExchangeType())
                .docDate(header.getDocumentDate())
                .postingDate(header.getTransDate())
                .fiscalYearId(fiscalYearId).items(items)
                .build();

        // Danh dau giao dich Huy sang ben ERP
        String transaction = header.getTransaction();
        String refType = header.getRefType();
        if (ValidateUtils.isCancelDocument(transaction, refType)) {
            dto.setPostingType(ApplicationConstants.TransactionPostingType.negative.getValue());
            dto.setCancelFromDocNumber(header.getRefCode());
        }

        return dto;
    }

    public static List<GlTransDetailsDTO> from(RequestContext requestContext, List<AccountResponse> accountResponseStream, List<CoElement> coElements, List<InvAccounting> invAccountingS) {
        return accountResponseStream.stream().map(item -> from(requestContext, item, coElements, invAccountingS)).toList();
    }

    public static GlTransDetailsDTO from(RequestContext requestContext, AccountResponse accountResponse, List<CoElement> coElements, List<InvAccounting> invAccountingS) {
        AccountDTO accountDto = getAccountDto(requestContext, accountResponse.getAccounting());
        ApplicationConstants.AccountType recordType = ApplicationConstants.AccountType.valueOf(accountResponse.getType());
        String description = accountResponse.getItemCode() + "-" + accountResponse.getItemName();
        List<ErpSegments> segments = new ArrayList<>();
        if (coElements != null && !coElements.isEmpty()) {
            List<CoElement> elements = coElements.stream().filter(e -> CompareUtil.compare(e.getInvAccountId(), accountResponse.getId())).toList();
            if (!elements.isEmpty()) {
                int count = 1;
                for (CoElement element : elements) {
                    segments.add(ErpSegments.of(element.getSegmentId(), element.getSegmentValueId(), count));
                    count++;
                }
            }

        }
        Long secondaryCostElementId = null;

        if (invAccountingS != null && !invAccountingS.isEmpty()) {
            secondaryCostElementId = invAccountingS.stream()
                    .filter(e -> CompareUtil.compare(e.getId(), accountResponse.getId()))
                    .map(InvAccounting::getSecondaryCostElementId)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
        if (accountResponse.getItemId() == null) {
            log.warn("[ErpGL] AccountResponse has NULL itemId! accountResponseId={}, accounting={}, invTransId={}, lotTransId={}",
                    accountResponse.getId(), accountResponse.getAccounting(), accountResponse.getInvTransactionId(), accountResponse.getLotTransactionId());
        }
        // referenceItemId -> InvTransactionId do case hang KM trung itemId
        return GlTransDetailsDTO.builder().accountId(accountDto.getId()).description(description).isTax(false).recordType(recordType.getValue()).
                localAmount(accountResponse.getAmount()).referenceItemId(accountResponse.getInvTransactionId()).segments(segments).
                transactionAmount(accountResponse.getAmount()).secondaryCostElementId(secondaryCostElementId).build();
    }

    public static AccountDTO getAccountDto(RequestContext requestContext, String code) {
        return StaticContextAccessor.getBean(MasterDataService.class).getAccounting(requestContext, code);
    }

    public static JsonObject getPeriod(RequestContext requestContext, Instant date) throws Exception {
        return StaticContextAccessor.getBean(MasterDataService.class).fetchPeriod(requestContext, date);
    }

    public static TransactionTypeDTO getTransactionType(RequestContext requestContext, String code) {
        return StaticContextAccessor.getBean(MasterDataService.class).getTransactionType(requestContext, code);
    }

    public static CurrencyDTO getCurrency(RequestContext requestContext, String code) {
        return StaticContextAccessor.getBean(MasterDataService.class).getCurrency(requestContext, code);
    }

    public static TransactionTypeDetailDTO getCoa(RequestContext requestContext, String code) throws Exception {
        return StaticContextAccessor.getBean(MasterDataService.class).getCOA(requestContext, code);
    }

    private static TransactionTypeDTO requireTransactionType(RequestContext context, String transCode) {
        TransactionTypeDTO dto = getTransactionType(context, transCode);
        if (dto == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_not_found);
        }
        return dto;
    }

    private static Long getCurrencyId(RequestContext context, String currency) {
        CurrencyDTO dto = getCurrency(context, currency);
        return dto != null ? dto.getId() : null;
    }

    private static Long getSetOfBookId(RequestContext ctx, String transCode) throws Exception {
        TransactionTypeDetailDTO dto = getCoa(ctx, transCode);
        return dto != null ? dto.getSetOfBooksId() : null;
    }

}



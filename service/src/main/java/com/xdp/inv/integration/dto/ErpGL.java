package com.xdp.inv.integration.dto;

import com.xdp.inv.dto.md.AccountDto;
import com.xdp.inv.dto.md.CurrencyDto;
import com.xdp.inv.dto.md.TransactionTypeDetailDto;
import com.xdp.inv.dto.md.TransactionTypeDto;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

@Slf4j
public class ErpGL extends GlTransHeaderDTO {

    private List<GlTransDetailsDTO> items;

    public static GlTransHeaderDTO fromDTO(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            List<InvAccountingDTO> invAccountingDTOs
    ) throws Exception {
        TransactionTypeDto transactionTypeDto = getTransactionType(context, invHeaderDTO.getTransCode());
        if (transactionTypeDto == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_not_found);
        }
        CurrencyDto currencyDto = getCurrency(context, invHeaderDTO.getCurrency());
        Long currencyId = null;
        if (currencyDto != null) {
            currencyId = currencyDto.getId();
        }
        TransactionTypeDetailDto transactionTypeDetailDto = getCoa(context, invHeaderDTO.getTransCode());
        Long sobId = null;
        if (transactionTypeDetailDto != null) {
            sobId = transactionTypeDetailDto.getSetOfBooksId();
        }
        JsonObject result = getPeriod(context, invHeaderDTO.getTransDate());

        Long fiscalYearId = result.getLong("fiscalYearId");
        Long periodId = result.getLong("id");
        List<GlTransDetailsDTO> items = ErpGL.from(context, invAccountingDTOs);
        return GlTransHeaderDTO.builder()
                .transactionTypeId(transactionTypeDto.getId())
                .documentTypeId(transactionTypeDto.getDocumentTypeId())
                .sobId(sobId)
                .funcId(invHeaderDTO.getId())
                .createBy(invHeaderDTO.getCreateBy()).updateBy(invHeaderDTO.getUpdateBy()).createDate(invHeaderDTO.getCreateDate()).modifiedDate(invHeaderDTO.getModifiedDate())
                .periodId(periodId)
                .referenceDocument(invHeaderDTO.getCode())
                .currencyId(currencyId)
                .docDate(invHeaderDTO.getDocumentDate())
                .postingDate(invHeaderDTO.getTransDate())
                .fiscalYearId(fiscalYearId).items(items)
                .build();
    }

    public static List<GlTransDetailsDTO> from(RequestContext context, List<InvAccountingDTO> invAccountingDTOs) {
        return invAccountingDTOs.stream().map(item -> from(context, item)).toList();
    }

    public static GlTransDetailsDTO from(RequestContext context, InvAccountingDTO invAccountingDTO) {
        AccountDto accountDto = getAccountDto(context, invAccountingDTO.getAccounting());
        ApplicationConstants.AccountType recordType = ApplicationConstants.AccountType.valueOf(invAccountingDTO.getType());
        String description = invAccountingDTO.getItemCode() + "-" + invAccountingDTO.getItemName();
        return GlTransDetailsDTO.builder().accountId(accountDto.getId()).description(description).isTax(false).recordType(recordType.getValue()).
                localAmount(invAccountingDTO.getAmount()).referenceItemId(invAccountingDTO.getItemId()).
                transactionAmount(invAccountingDTO.getAmount()).build();
    }

    public static GlTransHeaderDTO from(RequestContext requestContext, InvHeader header, Stream<AccountResponse> accountResponseStream) throws Exception {
        TransactionTypeDto transactionTypeDto = getTransactionType(requestContext, header.getTransCode());
        if (transactionTypeDto == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_not_found);
        }
        CurrencyDto currencyDto = getCurrency(requestContext, header.getCurrency());
        Long currencyId = null;
        if (currencyDto != null) {
            currencyId = currencyDto.getId();
        }
        TransactionTypeDetailDto transactionTypeDetailDto = getCoa(requestContext, header.getTransCode());
        Long sobId = null;
        if (transactionTypeDetailDto != null) {
            sobId = transactionTypeDetailDto.getSetOfBooksId();
        }
        JsonObject result = getPeriod(requestContext, header.getTransDate());

        Long fiscalYearId = result.getLong("fiscalYearId");
        Long periodId = result.getLong("id");
        List<GlTransDetailsDTO> items = ErpGL.from(requestContext, accountResponseStream);
        return GlTransHeaderDTO.builder()
                .transactionTypeId(transactionTypeDto.getId())
                .documentTypeId(transactionTypeDto.getDocumentTypeId())
                .sobId(sobId)
                .funcId(header.getId())
                .createBy(header.getCreateBy()).updateBy(header.getUpdateBy()).createDate(header.getCreateDate()).modifiedDate(header.getModifiedDate())
                .periodId(periodId)
                .referenceDocument(header.getCode())
                .currencyId(currencyId)
                .docDate(header.getDocumentDate())
                .postingDate(header.getTransDate())
                .fiscalYearId(fiscalYearId).items(items)
                .build();
    }

    public static List<GlTransDetailsDTO> from(RequestContext requestContext, Stream<AccountResponse> accountResponseStream) {
        return accountResponseStream.map(item -> from(requestContext, item)).toList();
    }

    public static GlTransDetailsDTO from(RequestContext requestContext, AccountResponse accountResponse) {
        AccountDto accountDto = getAccountDto(requestContext, accountResponse.getAccounting());
        ApplicationConstants.AccountType recordType = ApplicationConstants.AccountType.valueOf(accountResponse.getType());
        String description = accountResponse.getItemCode() + "-" + accountResponse.getItemName();
        return GlTransDetailsDTO.builder().accountId(accountDto.getId()).description(description).isTax(false).recordType(recordType.getValue()).
                localAmount(BigDecimal.valueOf(accountResponse.getAmount())).referenceItemId(accountResponse.getItemId()).
                transactionAmount(BigDecimal.valueOf(accountResponse.getAmount())).build();
    }

    public static AccountDto getAccountDto(RequestContext requestContext, String code) {
        return StaticContextAccessor.getBean(MasterDataService.class).getAccounting(requestContext, code);
    }

    public static JsonObject getPeriod(RequestContext requestContext, Date date) throws Exception {
        return StaticContextAccessor.getBean(MasterDataService.class).fetchPeriod(requestContext, date);
    }

    public static TransactionTypeDto getTransactionType(RequestContext requestContext, String code) {
        return StaticContextAccessor.getBean(MasterDataService.class).getTransactionType(requestContext, code);
    }

    public static CurrencyDto getCurrency(RequestContext requestContext, String code) {
        return StaticContextAccessor.getBean(MasterDataService.class).getCurrency(requestContext, code);
    }

    public static TransactionTypeDetailDto getCoa(RequestContext requestContext, String code) throws Exception {
        return StaticContextAccessor.getBean(MasterDataService.class).getCOA(requestContext, code);
    }
}



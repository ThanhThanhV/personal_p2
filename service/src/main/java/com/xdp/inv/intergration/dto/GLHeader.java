package com.xdp.inv.intergration.dto;

import com.xdp.erp.accounting.share.dto.CreateGlTransHeader;
import com.xdp.erp.md.share.dto.GlTransDetailsDTO;
import com.xdp.inv.dto.md.AccountDto;
import com.xdp.inv.dto.md.CurrencyDto;
import com.xdp.inv.dto.md.TransactionTypeDto;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.intergration.MasterDataService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import io.vertx.core.json.JsonObject;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

@Data
@Slf4j
@Builder
public class GLHeader extends CreateGlTransHeader {

    private List<GlTransDetailsDTO> items;

    public static CreateGlTransHeader from(RequestContext requestContext, InvHeader header, Stream<AccountResponse> accountResponseStream) throws Exception {
        TransactionTypeDto transactionTypeDto = getTransactionType(requestContext, header.getTransCode());
        if (transactionTypeDto == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_not_found);
        }
        CurrencyDto currencyDto = getCurrency(requestContext, header.getCurrency());
        Long currencyId = null;
        if (currencyDto != null) {
            currencyId = currencyDto.getId();
        }
        JsonObject period = getPeriod(requestContext, header.getTransDate());
        Long fiscalYearId = period.getLong("fiscalYearId");
        List<GlTransDetailsDTO> items = GLHeader.from(requestContext, accountResponseStream);
        return CreateGlTransHeader.builder()
                .transactionTypeId(transactionTypeDto.getId())
                .documentTypeId(transactionTypeDto.getDocumentTypeId())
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

        return GlTransDetailsDTO.builder().accountId(accountDto.getId()).description(accountResponse.getItemCode()).
                itemId(accountResponse.getItemId()).isTax(false).recordType(recordType.getValue()).
                localAmount(BigDecimal.valueOf(accountResponse.getAmount())).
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


}

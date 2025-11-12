package com.xdp.inv.integration.dto;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class GLHeader {
}
//        extends CreateGlTransHeader {
//
//    private List<GlTransDetailsDTO> items;
//
//    public static CreateGlTransHeader from(RequestContext requestContext, InvHeader header, Stream<AccountResponse> accountResponseStream) throws Exception {
//        TransactionTypeDto transactionTypeDto = getTransactionType(requestContext, header.getTransCode());
//        if (transactionTypeDto == null) {
//            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_not_found);
//        }
//        CurrencyDto currencyDto = getCurrency(requestContext, header.getCurrency());
//        Long currencyId = null;
//        if (currencyDto != null) {
//            currencyId = currencyDto.getId();
//        }
//        TransactionTypeDetailDto transactionTypeDetailDto = getCoa(requestContext, header.getTransCode());
//        Long fiscalYearId = getFiscalYearId(requestContext, header.getTransDate());
//        List<GlTransDetailsDTO> items = GLHeader.from(requestContext, accountResponseStream);
//        return CreateGlTransHeader.builder()
//                .transactionTypeId(transactionTypeDto.getId())
//                .documentTypeId(transactionTypeDto.getDocumentTypeId())
//                .sobId(transactionTypeDetailDto.getSetOfBooksId())
//                .currencyId(currencyId)
//                .docDate(header.getDocumentDate())
//                .postingDate(header.getTransDate())
//                .fiscalYearId(fiscalYearId).items(items)
//                .build();
//    }
//
//    public static List<GlTransDetailsDTO> from(RequestContext requestContext, Stream<AccountResponse> accountResponseStream) {
//        return accountResponseStream.map(item -> from(requestContext, item)).toList();
//    }
//
//    public static GlTransDetailsDTO from(RequestContext requestContext, AccountResponse accountResponse) {
//        AccountDto accountDto = getAccountDto(requestContext, accountResponse.getAccounting());
//        ApplicationConstants.AccountType recordType = ApplicationConstants.AccountType.valueOf(accountResponse.getType());
//
//        return GlTransDetailsDTO.builder().accountId(accountDto.getId()).description(accountResponse.getItemCode()).
//                itemId(accountResponse.getItemId()).isTax(false).recordType(recordType.getValue()).
//                localAmount(BigDecimal.valueOf(accountResponse.getAmount())).
//                transactionAmount(BigDecimal.valueOf(accountResponse.getAmount())).build();
//    }
//
//    public static AccountDto getAccountDto(RequestContext requestContext, String code) {
//        return StaticContextAccessor.getBean(MasterDataService.class).getAccounting(requestContext, code);
//    }
//
//
//    public static Long getFiscalYearId(RequestContext requestContext, Date date) throws Exception {
//        JsonObject result = getPeriod(requestContext, date);
//        if (result != null && result.containsKey("fiscalYearId")) {
//            return result.getLong("fiscalYearId");
//        }
//        return null;
//    }
//
//    public static JsonObject getPeriod(RequestContext requestContext, Date date) throws Exception {
//        return StaticContextAccessor.getBean(MasterDataService.class).fetchPeriod(requestContext, date);
//    }
//
//    public static TransactionTypeDto getTransactionType(RequestContext requestContext, String code) {
//        return StaticContextAccessor.getBean(MasterDataService.class).getTransactionType(requestContext, code);
//    }
//
//    public static CurrencyDto getCurrency(RequestContext requestContext, String code) {
//        return StaticContextAccessor.getBean(MasterDataService.class).getCurrency(requestContext, code);
//    }
//
//    public static TransactionTypeDetailDto getCoa(RequestContext requestContext, String code) throws Exception {
//        return StaticContextAccessor.getBean(MasterDataService.class).getCOA(requestContext, code);
//    }



package com.xdp.inv.service;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InvAccountingServiceTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    private final InvAccountingService service = new InvAccountingService(
            null, null, null, new AccountUsageValidator(null));

    @Test
    void processInvAccountingRejectsBothMissingAccountsForGr() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(1L);
        transaction.setCheckId(1L);
        transaction.setItemCode("ITEM-01");
        RefTransactionResponse response = new RefTransactionResponse();
        response.getItemDTOMap().put("ITEM-01", itemWithInventoryAccount());
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        assertFalse(service.processInvAccounting(
                CONTEXT, "GR", transaction, response, true, infoMessages));
        assertEquals("credit", infoMessages.get(1L).getFirst().getField());
    }

    @Test
    void processInvAccountingRejectsBothMissingAccountsForGi() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(1L);
        transaction.setCheckId(1L);
        transaction.setItemCode("ITEM-01");
        RefTransactionResponse response = new RefTransactionResponse();
        response.getItemDTOMap().put("ITEM-01", itemWithInventoryAccount());
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        assertFalse(service.processInvAccounting(
                CONTEXT, "GI", transaction, response, true, infoMessages));
        assertEquals("debit", infoMessages.get(1L).getFirst().getField());
    }

    @Test
    void processInvAccountingBuildsDebitFromItemForGr() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setCredit("331");
        RefTransactionResponse response = responseWithItem();

        assertTrue(service.processInvAccounting(
                CONTEXT, "GR", transaction, response, true, new HashMap<>()));
        assertEquals("1561", transaction.getDebit());
        assertEquals("331", transaction.getCredit());
    }

    @Test
    void processInvAccountingBuildsCreditFromItemForGi() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setDebit("632");
        RefTransactionResponse response = responseWithItem();

        assertTrue(service.processInvAccounting(
                CONTEXT, "GI", transaction, response, true, new HashMap<>()));
        assertEquals("632", transaction.getDebit());
        assertEquals("1561", transaction.getCredit());
    }

    @Test
    void processInvAccountingAlwaysUsesActualTransactionAmountForStandardCost() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setDebit("632");
        transaction.setPricingMethod("STANDARD_COST");
        transaction.setUnitCost(new BigDecimal("10000000"));
        transaction.setTotalAmount(new BigDecimal("100000000"));
        transaction.setStandardCost(new BigDecimal("10000"));
        RefTransactionResponse response = responseWithItem();

        assertTrue(service.processInvAccounting(
                CONTEXT, "GI", transaction, response, true, new HashMap<>()));

        assertEquals(2, response.getInvAccountingDTOs().size());
        assertTrue(response.getInvAccountingDTOs().stream()
                .allMatch(account -> new BigDecimal("100000000").compareTo(account.getAmount()) == 0));
    }

    @Test
    void processInvAccountingReportsMissingDebitItemAccountForGr() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setCredit("331");
        RefTransactionResponse response = new RefTransactionResponse();
        ItemDTO item = new ItemDTO();
        response.getItemDTOMap().put("ITEM-01", item);
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        assertFalse(service.processInvAccounting(
                CONTEXT, "GR", transaction, response, true, infoMessages));
        assertEquals("debit", infoMessages.get(1L).getFirst().getField());
        assertTrue(response.getInvAccountingDTOs().isEmpty());
        assertTrue(response.getDeleteTransactionIds().isEmpty());
    }

    @Test
    void processInvAccountingReportsMissingCreditItemAccountForGi() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setDebit("632");
        RefTransactionResponse response = new RefTransactionResponse();
        response.getItemDTOMap().put("ITEM-01", new ItemDTO());
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        assertFalse(service.processInvAccounting(
                CONTEXT, "GI", transaction, response, true, infoMessages));
        assertEquals("credit", infoMessages.get(1L).getFirst().getField());
        assertTrue(response.getInvAccountingDTOs().isEmpty());
        assertTrue(response.getDeleteTransactionIds().isEmpty());
    }

    @Test
    void processInvAccountingReturnsRowMessageForInvalidLeafAccountWhenShowError() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setCredit("331");
        RefTransactionResponse response = responseWithItem();
        response.setPostableAccountCodes(Set.of("1561"));
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        assertFalse(service.processInvAccounting(
                CONTEXT, "GR", transaction, response, true, infoMessages));
        assertEquals("accounting", infoMessages.get(1L).getFirst().getField());
    }

    @Test
    void processInvAccountingThrowsForInvalidLeafAccountWhenShowErrorDisabled() {
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setCredit("331");
        RefTransactionResponse response = responseWithItem();
        response.setPostableAccountCodes(Set.of("1561"));

        assertThrows(BusinessException.class, () -> service.processInvAccounting(
                CONTEXT, "GR", transaction, response, false, new HashMap<>()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT"})
    void syncBuildsBothAccountingSidesAndKeepsHistoricalDimensions(String type) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setTransaction(type);
        InvTransactionDTO transaction = transactionWithItem();
        transaction.setTotalAmount(new BigDecimal("123.456789"));
        TransCoaDTO coa = TransCoaDTO.builder().coaId(10L).setOfBooksId(11L).items(List.of(
                AccountRefDTO.builder().accountRefType(1).accountCode("632").build(),
                AccountRefDTO.builder().accountRefType(2).accountCode("331").build())).build();
        List<InvAccountingDTO> result = new ArrayList<>();

        service.buildInvAccounting(CONTEXT, header, transaction, itemWithInventoryAccount(), coa, result);

        assertEquals(2, result.size());
        assertEquals(1L, result.stream().filter(row -> "DEBIT".equals(row.getType())).count());
        assertEquals(1L, result.stream().filter(row -> "CREDIT".equals(row.getType())).count());
        assertTrue(result.stream().allMatch(row -> row.getCoaId().equals(10L) && row.getSobId().equals(11L)
                && row.getAmount().compareTo(transaction.getTotalAmount()) == 0));
        assertTrue(result.stream().anyMatch(row -> row.getAccounting().equals(transaction.getDebit())));
        assertTrue(result.stream().anyMatch(row -> row.getAccounting().equals(transaction.getCredit())));
    }

    @Test
    void syncMissingConfiguredAccountDoesNotAppendAnIncompletePair() {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setTransaction("GR");
        List<InvAccountingDTO> result = new ArrayList<>();
        TransCoaDTO coa = TransCoaDTO.builder().items(List.of()).build();

        assertThrows(BusinessException.class, () -> service.buildInvAccounting(
                CONTEXT, header, transactionWithItem(), itemWithInventoryAccount(), coa, result));
        assertTrue(result.isEmpty());
    }

    private InvTransactionDTO transactionWithItem() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(1L);
        transaction.setCheckId(1L);
        transaction.setItemCode("ITEM-01");
        return transaction;
    }

    private RefTransactionResponse responseWithItem() {
        RefTransactionResponse response = new RefTransactionResponse();
        response.getItemDTOMap().put("ITEM-01", itemWithInventoryAccount());
        response.setPostableAccountCodes(Set.of("331", "632", "1561"));
        return response;
    }

    private ItemDTO itemWithInventoryAccount() {
        ItemDTO item = new ItemDTO();
        item.setAccountId("1561");
        return item;
    }
}

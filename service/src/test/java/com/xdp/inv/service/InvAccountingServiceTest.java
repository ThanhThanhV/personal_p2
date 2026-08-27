package com.xdp.inv.service;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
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
            null, null, null, null, null, new AccountUsageValidator(null));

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

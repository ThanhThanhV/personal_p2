package com.xdp.inv.service;

import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class AccountUsageValidatorTest {

    @Mock
    private ExecuteErpMdService executeErpMdService;

    private AccountUsageValidator validator;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        validator = new AccountUsageValidator(executeErpMdService);
        context = RequestContext.of(137L, "tester");
    }

    @Test
    void acceptsOnlyCodesReturnedByActiveLeafAccountApi() {
        when(executeErpMdService.getActiveLeafAccounts(context)).thenReturn(List.of(
                AccountRefDTO.builder().accountCode("111").build(),
                AccountRefDTO.builder().accountCode("1561").build()
        ));

        List<InvAccountingDTO> accounts = List.of(
                InvAccountingDTO.builder().accounting(" 111 ").build(),
                InvAccountingDTO.builder().accounting("1561").build()
        );

        assertDoesNotThrow(() -> validator.validateDTOs(context, accounts, "unit-test"));
    }

    @Test
    void rejectsParentInactiveOrUnknownCodesAsOneBatch() {
        when(executeErpMdService.getActiveLeafAccounts(context)).thenReturn(List.of(
                AccountRefDTO.builder().accountCode("111").build()
        ));

        org.junit.jupiter.api.Assertions.assertEquals(
                Set.of("112", "999"),
                validator.findInvalidCodes(context, List.of("111", "112", "999"), "unit-test")
        );
        assertThrows(BusinessException.class, () ->
                validator.validateCodes(context, List.of("111", "112", "999"), "unit-test"));
    }

    @Test
    void rejectsEveryRequestedCodeWhenMdReturnsAnEmptyLeafList() {
        when(executeErpMdService.getActiveLeafAccounts(context)).thenReturn(List.of());

        assertThrows(BusinessException.class, () ->
                validator.validateCodes(context, List.of("111"), "unit-test"));
    }

    @Test
    void failsClosedWhenMdResponseDataIsNull() {
        when(executeErpMdService.getActiveLeafAccounts(context)).thenReturn(null);

        assertThrows(BusinessException.class, () ->
                validator.validateCodes(context, List.of("111"), "unit-test"));
    }

    @Test
    void reusesOneSnapshotForMultipleTransactionChecks() {
        when(executeErpMdService.getActiveLeafAccounts(context)).thenReturn(List.of(
                AccountRefDTO.builder().accountCode("111").build(),
                AccountRefDTO.builder().accountCode("1561").build()
        ));

        Set<String> snapshot = validator.loadPostableAccountCodes(context, "batch-init");
        validator.validateCodes(context, List.of("111"), snapshot, "row-1");
        validator.validateCodes(context, List.of("1561", "111"), snapshot, "row-2");

        verify(executeErpMdService, times(1)).getActiveLeafAccounts(context);
    }
}

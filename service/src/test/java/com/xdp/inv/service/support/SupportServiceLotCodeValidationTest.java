package com.xdp.inv.service.support;

import com.xdp.inv.integration.MasterDataService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.MdServiceShare;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportServiceLotCodeValidationTest {

    @Mock MdServiceShare mdServiceShare;
    @Mock MasterDataService masterDataService;
    @Mock TransactionTypeSharedService transactionTypeSharedService;

    private SupportService service;
    private final RequestContext context = RequestContext.of(1L, "tester");

    @BeforeEach
    void setUp() {
        service = new SupportService(mdServiceShare, masterDataService, transactionTypeSharedService);
        service.application = "scm-inv-service";
    }

    @Test
    void generatedLotCodeIsTrimmedAndCanonicalizedToUppercase() {
        when(mdServiceShare.genCodeByRef(eq(1L), eq("tester"), anyMap(), eq(true)))
                .thenReturn(" lot-2026_01 ");

        String result = service.generateCode(
                context, ApplicationConstants.EntityType.lot, null, Map.of());

        assertThat(result).isEqualTo("LOT-2026_01");
    }

    @Test
    void generatedLotCodeRejectsWhitespaceAccentsAndSpecialCharacters() {
        for (String invalid : List.of("LOT 01", "LÔ-01", "LOT@01")) {
            when(mdServiceShare.genCodeByRef(eq(1L), eq("tester"), anyMap(), eq(true)))
                    .thenReturn(invalid);

            assertThatThrownBy(() -> service.generateCode(
                    context, ApplicationConstants.EntityType.lot, null, Map.of()))
                    .as("code=%s", invalid)
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void generatedNonLotCodeKeepsExistingBehavior() {
        when(mdServiceShare.genCodeByRef(eq(1L), eq("tester"), anyMap(), eq(true)))
                .thenReturn(" gr code@01 ");

        String result = service.generateCode(
                context, ApplicationConstants.EntityType.inv_header, null, Map.of());

        assertThat(result).isEqualTo(" gr code@01 ");
    }

    @Test
    void generatedLotCodeBatchValidatesEveryCode() {
        when(mdServiceShare.genCodesByRef(
                eq(1L), eq("tester"), eq("scm-inv-service"), eq("autoCode"), eq("lot"), eq(2),
                anyMap(), anyMap(), eq(true)))
                .thenReturn(List.of("lot-01", "LOT 02"));

        assertThatThrownBy(() -> service.generateCodes(
                context, ApplicationConstants.EntityType.lot, Map.of(), 2))
                .isInstanceOf(BusinessException.class);
    }
}

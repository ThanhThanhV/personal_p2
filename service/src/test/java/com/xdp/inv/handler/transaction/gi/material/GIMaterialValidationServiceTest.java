package com.xdp.inv.handler.transaction.gi.material;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GIMaterialValidationServiceTest {
    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 1_001L;
    private static final Long ORDER_ID = 2_001L;
    private static final Long ITEM_ID = 3_001L;
    private static final Long SITE_ID = 4_001L;

    @Mock
    private InvTransactionRepo transactionRepo;
    @Mock
    private SharedPrdMatIssueAPI prdMatIssueAPI;
    @Mock
    private DataSource dataSource;
    @Mock
    private Connection connection;
    @Mock
    private PreparedStatement statement;

    private GIMaterialTransactionHandler handler;

    @BeforeEach
    void setUp() throws Exception {
        handler = new GIMaterialTransactionHandler(transactionRepo, prdMatIssueAPI, dataSource);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.empty());
        when(connection.prepareStatement(anyString())).thenReturn(statement);
    }

    @Test
    void validatesAgainstAvailabilityAndExcludesCurrentHeader() throws Exception {
        when(prdMatIssueAPI.calculateMatReqs(
                org.mockito.ArgumentMatchers.any(RequestContext.class),
                org.mockito.ArgumentMatchers.any(PrdOrdMatReq.class)))
                .thenReturn(List.of(requirement(new BigDecimal("6"))));

        assertThatCode(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID).build(),
                response(new BigDecimal("6")),
                Set.of(-1L)))
                .doesNotThrowAnyException();

        ArgumentCaptor<PrdOrdMatReq> request = ArgumentCaptor.forClass(PrdOrdMatReq.class);
        verify(prdMatIssueAPI).calculateMatReqs(
                org.mockito.ArgumentMatchers.any(RequestContext.class), request.capture());
        assertThat(request.getValue().getProductionOrderIds()).containsExactly(ORDER_ID);
        assertThat(request.getValue().getExcludeInventoryHeaderId()).isEqualTo(HEADER_ID);
        verify(statement).execute();
    }

    @Test
    void rejectsQuantityAboveRemainingProductionRequirement() {
        when(prdMatIssueAPI.calculateMatReqs(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(requirement(new BigDecimal("5"))));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID).build(),
                response(new BigDecimal("6")),
                Set.of()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsInventorySiteDifferentFromProductionSite() {
        PrdOrdMatReqDTO requirement = requirement(new BigDecimal("10"));
        requirement.setProductionSiteId(SITE_ID + 1);
        when(prdMatIssueAPI.calculateMatReqs(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(requirement));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID).build(),
                response(BigDecimal.ONE),
                Set.of()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("gi_material.validate.production_site.mismatch");
    }

    @Test
    void validatesFullDocumentWhenUserSavesAdditionalLinesLater() {
        InvTransaction persisted = InvTransaction.builder()
                .id(4_000L)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(ITEM_ID)
                .siteId(SITE_ID)
                .quantity(new BigDecimal("4"))
                .baseQuantity(new BigDecimal("4"))
                .build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(persisted));
        when(prdMatIssueAPI.calculateMatReqs(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(requirement(new BigDecimal("6"))));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID).build(),
                response(new BigDecimal("3")),
                Set.of()))
                .isInstanceOf(BusinessException.class);
    }

    private RefTransactionResponse response(BigDecimal quantity) {
        InvTransactionDTO line = InvTransactionDTO.builder()
                .id(4_001L)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(ITEM_ID)
                .itemCode("NVL-001")
                .siteId(SITE_ID)
                .siteCode("NM-001")
                .quantity(quantity)
                .baseQuantity(quantity)
                .build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setInvTransactionDTOMap(new ConcurrentHashMap<>(java.util.Map.of(line.getId(), line)));
        return response;
    }

    private PrdOrdMatReqDTO requirement(BigDecimal available) {
        return PrdOrdMatReqDTO.builder()
                .productionOrderId(ORDER_ID)
                .productionOrderCode("LSX-001")
                .productionSiteId(SITE_ID)
                .materials(List.of(PrdOrdMatReqLineDTO.builder()
                        .materialId(ITEM_ID)
                        .requiredQuantity(new BigDecimal("10"))
                        .reservedQuantity(new BigDecimal("3"))
                        .issuedQuantity(new BigDecimal("2"))
                        .availableQuantity(available)
                        .build()))
                .build();
    }
}

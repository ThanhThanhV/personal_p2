package com.xdp.inv.handler.transaction.gr.material;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.PrdMatCommitmentQueryService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GRMaterialTransactionHandlerTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 1_001L;
    private static final Long ORDER_ID = 2_001L;
    private static final Long ITEM_ID = 3_001L;
    private static final Long SITE_ID = 4_001L;

    @Mock
    private InvTransactionRepo transactionRepo;
    @Mock
    private PrdMatCommitmentQueryService commitmentQueryService;
    @Mock
    private SharedPrdMatIssueAPI prdMatIssueAPI;
    @Mock
    private DataSource dataSource;
    @Mock
    private Connection connection;
    @Mock
    private PreparedStatement statement;

    private GRMaterialTransactionHandler handler;

    @BeforeEach
    void setUp() throws Exception {
        handler = new GRMaterialTransactionHandler(
                transactionRepo, commitmentQueryService, prdMatIssueAPI, dataSource);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.empty());
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(prdMatIssueAPI.calculateMatReqs(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(requirement()));
    }

    @Test
    void acceptsReturnWithinNetIssuedQuantityAndExcludesCurrentHeader() throws Exception {
        when(commitmentQueryService.summarize(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(commitment("10", "3", "2")));

        assertThatCode(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response("5"),
                Set.of()))
                .doesNotThrowAnyException();

        ArgumentCaptor<PrdOrdMatReq> request = ArgumentCaptor.forClass(PrdOrdMatReq.class);
        verify(prdMatIssueAPI).calculateMatReqs(
                org.mockito.ArgumentMatchers.any(), request.capture());
        assertThat(request.getValue().getExcludeInventoryHeaderId()).isEqualTo(HEADER_ID);
        verify(statement).execute();
    }

    @Test
    void rejectsReturnWhenMaterialWasNeverIssued() {
        when(commitmentQueryService.summarize(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(commitment("0", "0", "0")));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response("1"),
                Set.of()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsReturnAboveIssuedMinusReturnedAndReserved() {
        when(commitmentQueryService.summarize(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(commitment("10", "3", "2")));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response("6"),
                Set.of()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void aggregatesPersistedAndChangedLinesBeforeValidation() {
        InvTransaction persisted = InvTransaction.builder()
                .id(4_000L)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(ITEM_ID)
                .siteId(SITE_ID)
                .baseQuantity(new BigDecimal("4"))
                .build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(persisted));
        when(commitmentQueryService.summarize(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(commitment("10", "3", "2")));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response("2"),
                Set.of()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsInventorySiteDifferentFromProductionSite() {
        PrdOrdMatReqDTO requirement = requirement();
        requirement.setProductionSiteId(SITE_ID + 1);
        when(prdMatIssueAPI.calculateMatReqs(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(requirement));
        when(commitmentQueryService.summarize(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(commitment("10", "0", "0")));

        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response("1"),
                Set.of()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("gi_material.validate.production_site.mismatch");
    }

    private InvHeader header() {
        return InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID).build();
    }

    private RefTransactionResponse response(String quantity) {
        InvTransactionDTO line = InvTransactionDTO.builder()
                .id(4_001L)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(ITEM_ID)
                .itemCode("NVL-001")
                .siteId(SITE_ID)
                .siteCode("NM-001")
                .baseQuantity(new BigDecimal(quantity))
                .build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setInvTransactionDTOMap(new ConcurrentHashMap<>(
                java.util.Map.of(line.getId(), line)));
        return response;
    }

    private PrdOrdMatReqDTO requirement() {
        return PrdOrdMatReqDTO.builder()
                .productionOrderId(ORDER_ID)
                .productionOrderCode("LSX-001")
                .productionSiteId(SITE_ID)
                .materials(List.of(PrdOrdMatReqLineDTO.builder()
                        .materialId(ITEM_ID)
                        .materialCode("NVL-001")
                        .build()))
                .build();
    }

    private PrdMatCommitmentDTO commitment(
            String issued,
            String returned,
            String returnReserved
    ) {
        return PrdMatCommitmentDTO.builder()
                .prdOrdId(ORDER_ID)
                .itemId(ITEM_ID)
                .issuedQuantity(new BigDecimal(issued))
                .returnedQuantity(new BigDecimal(returned))
                .returnReservedQuantity(new BigDecimal(returnReserved))
                .build();
    }
}

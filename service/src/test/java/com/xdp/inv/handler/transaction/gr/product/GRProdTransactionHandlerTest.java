package com.xdp.inv.handler.transaction.gr.product;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdProdReceiptAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptReq;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GRProdTransactionHandlerTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 1_001L;
    private static final Long ORDER_ID = 2_001L;
    private static final Long ITEM_ID = 3_001L;
    private static final Long SITE_ID = 4_001L;

    @Mock
    private InvTransactionRepo transactionRepo;
    @Mock
    private SharedPrdProdReceiptAPI receiptAPI;
    @Mock
    private DataSource dataSource;
    @Mock
    private Connection connection;
    @Mock
    private PreparedStatement statement;

    private GRProdTransactionHandler handler;

    @BeforeEach
    void setUp() throws Exception {
        handler = new GRProdTransactionHandler(transactionRepo, receiptAPI, dataSource);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.empty());
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(receiptAPI.calculateReceipts(any(), any())).thenReturn(List.of(requirement("5")));
    }

    @Test
    void acceptsProductReceiptWithinAvailabilityAndExcludesCurrentHeader() throws Exception {
        assertThatCode(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response(ITEM_ID, SITE_ID, "5"),
                Set.of())).doesNotThrowAnyException();

        ArgumentCaptor<PrdOrdReceiptReq> request = ArgumentCaptor.forClass(PrdOrdReceiptReq.class);
        verify(receiptAPI).calculateReceipts(any(), request.capture());
        assertThat(request.getValue().getExcludeInventoryHeaderId()).isEqualTo(HEADER_ID);
        verify(statement).execute();
    }

    @Test
    void rejectsProductReceiptAboveAvailability() {
        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response(ITEM_ID, SITE_ID, "6"),
                Set.of())).isInstanceOf(BusinessException.class);
    }

    @Test
    void acceptsScrapItemDifferentFromProductWithoutAvailabilityLimit() {
        assertThatCode(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response(ITEM_ID + 1, SITE_ID, "100"),
                Set.of())).doesNotThrowAnyException();
    }

    @Test
    void rejectsScrapItemOnSiteDifferentFromProductionSite() {
        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response(ITEM_ID + 1, SITE_ID + 1, "1"),
                Set.of())).isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsScrapItemOnUnknownProductionOrder() {
        when(receiptAPI.calculateReceipts(any(), any())).thenReturn(List.of());
        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response(ITEM_ID + 1, SITE_ID, "1"),
                Set.of())).isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsInventorySiteDifferentFromProductionSite() {
        assertThatThrownBy(() -> handler.validateBeforeCommit(
                RequestContext.of(COMPANY_ID, "tester"),
                connection,
                header(),
                response(ITEM_ID, SITE_ID + 1, "1"),
                Set.of())).isInstanceOf(BusinessException.class);
    }

    private InvHeader header() {
        return InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID).build();
    }

    private RefTransactionResponse response(Long itemId, Long siteId, String quantity) {
        InvTransactionDTO line = InvTransactionDTO.builder()
                .id(5_001L)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(itemId)
                .itemCode("TP-001")
                .siteId(siteId)
                .siteCode("NM-001")
                .unitBase("EA")
                .baseQuantity(new BigDecimal(quantity))
                .build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setInvTransactionDTOMap(new ConcurrentHashMap<>(
                java.util.Map.of(line.getId(), line)));
        return response;
    }

    private PrdOrdReceiptDTO requirement(String available) {
        return PrdOrdReceiptDTO.builder()
                .productionOrderId(ORDER_ID)
                .productionOrderCode("LSX-001")
                .productItemId(ITEM_ID)
                .productItemCode("TP-001")
                .productUnit("EA")
                .productionSiteId(SITE_ID)
                .availableQuantity(new BigDecimal(available))
                .build();
    }
}

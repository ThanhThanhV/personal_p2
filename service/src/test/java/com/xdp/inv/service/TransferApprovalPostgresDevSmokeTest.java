package com.xdp.inv.service;

import com.xdp.inv.Application;
import com.xdp.inv.controller.InvHeaderController;
import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.response.TransferSourceAvailabilityResponse;
import com.xdp.inv.handler.transaction.transfer.TransferSourceAvailabilityService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.workflow.sdk.service.WorkflowService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.clearInvocations;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Kiểm thử opt-in trên dev; toàn bộ thay đổi Inventory được rollback sau test. */
@SpringBootTest(classes = Application.class, properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "KAFKA_URL=127.0.0.1:19092",
        "spring.kafka.producer.bootstrap-servers=127.0.0.1:19092",
        "spring.kafka.listener.auto-startup=false",
        "nspace.jobs.defaults.enabled=false",
        "scm.job.execution-recovery-initial-delay-ms=86400000",
        "logging.level.org.apache.kafka.clients.NetworkClient=ERROR"
})
@ActiveProfiles("dev")
@Transactional
@Rollback
@EnabledIfEnvironmentVariable(named = "TRANSFER_APPROVAL_DEV_TEST", matches = "true")
class TransferApprovalPostgresDevSmokeTest {

    private static final long COMPANY_ID = 137L;
    private static final RequestContext CONTEXT = RequestContext.of(COMPANY_ID, "system");

    @Autowired TenantManager tenantManager;
    @Autowired InvHeaderController controller;
    @Autowired InvHeaderRepo headerRepo;
    @Autowired InvTransactionRepo transactionRepo;
    @Autowired LotTransactionRepo lotRepo;
    @Autowired TransferSourceAvailabilityService availabilityService;
    @Autowired EntityManager entityManager;

    @MockitoBean WorkflowService workflowService;
    @MockitoBean EventPublish eventPublish;

    private long testedHeaderId;
    private TransferSourceAvailabilityRequest sourceRequest;
    private TransferSourceAvailabilityRequest targetRequest;
    private BigDecimal sourceOnHandBefore;
    private BigDecimal targetOnHandBefore;

    @BeforeTransaction
    void selectDevTenant() throws Exception {
        tenantManager.setCurrentTenant(String.valueOf(COMPANY_ID));
    }

    @AfterEach
    void clearTenant() {
        tenantManager.clear();
    }

    @AfterTransaction
    void verifyRollbackRestoredDevData() throws Exception {
        if (sourceOnHandBefore == null) {
            return;
        }
        tenantManager.setCurrentTenant(String.valueOf(COMPANY_ID));
        try {
            assertThat(headerRepo.findByCompanyIdAndId(COMPANY_ID, testedHeaderId).orElseThrow().getStatus())
                    .isEqualTo(5);
            assertThat(availabilityService.getAvailability(CONTEXT, sourceRequest).getWarehouseOnHandBase())
                    .isEqualByComparingTo(sourceOnHandBefore);
            assertThat(availabilityService.getAvailability(CONTEXT, targetRequest).getWarehouseOnHandBase())
                    .isEqualByComparingTo(targetOnHandBefore);
        } finally {
            tenantManager.clear();
        }
    }

    @Test
    void transferApprovalMovesSourceAndTargetExactlyOnceWithoutWorkflow() throws Exception {
        long headerId = Long.parseLong(System.getenv("TRANSFER_APPROVAL_HEADER_ID"));
        InvHeader header = headerRepo.findByCompanyIdAndId(COMPANY_ID, headerId).orElseThrow();
        assertThat(header.getTransaction()).isEqualTo("TRANSFER");
        assertThat(header.getStatus()).isEqualTo(5);

        List<InvTransaction> lines;
        try (Stream<InvTransaction> rows = transactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, headerId)) {
            lines = rows.toList();
        }
        assertThat(lines).hasSize(1);
        InvTransaction line = lines.getFirst();
        BigDecimal quantity = line.getQuantity();
        TransferSourceAvailabilityRequest source = TransferSourceAvailabilityRequest.builder()
                .itemId(line.getItemId()).locationId(line.getLocationId()).unit(line.getUnit()).build();
        TransferSourceAvailabilityRequest target = TransferSourceAvailabilityRequest.builder()
                .itemId(line.getItemId()).locationId(line.getToLocationId()).unit(line.getUnit()).build();
        TransferSourceAvailabilityResponse sourceBefore = availabilityService.getAvailability(CONTEXT, source);
        TransferSourceAvailabilityResponse targetBefore = availabilityService.getAvailability(CONTEXT, target);
        testedHeaderId = headerId;
        sourceRequest = source;
        targetRequest = target;
        sourceOnHandBefore = sourceBefore.getWarehouseOnHandBase();
        targetOnHandBefore = targetBefore.getWarehouseOnHandBase();

        // Context startup có thể phát sự kiện chính sách; chỉ xét khoảng phê duyệt.
        clearInvocations(eventPublish);
        MockMvc api = MockMvcBuilders.standaloneSetup(controller).build();
        api.perform(put("/inv-header/start-request/{id}", headerId)
                        .header("cid", COMPANY_ID).header("uid", "system")
                        .header("Accept-Language", "vi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(workflowService).startRequest(any(), eq(headerId), any(), eq("TRANSFER"), any(), any());
        assertThat(headerRepo.findByCompanyIdAndId(COMPANY_ID, headerId).orElseThrow().getStatus()).isEqualTo(2);

        api.perform(post("/inv-header/finish-request").param("status", "1")
                        .header("cid", COMPANY_ID).header("uid", "system")
                        .contentType("application/json")
                        .content("{\"rootId\":" + headerId
                                + ",\"requestedBy\":\"system\",\"state\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        entityManager.clear();
        assertThat(headerRepo.findByCompanyIdAndId(COMPANY_ID, headerId).orElseThrow().getStatus()).isEqualTo(1);
        TransferSourceAvailabilityResponse sourceAfter = availabilityService.getAvailability(CONTEXT, source);
        TransferSourceAvailabilityResponse targetAfter = availabilityService.getAvailability(CONTEXT, target);
        assertThat(sourceAfter.getWarehouseOnHandBase())
                .isEqualByComparingTo(sourceBefore.getWarehouseOnHandBase().subtract(quantity));
        assertThat(targetAfter.getWarehouseOnHandBase())
                .isEqualByComparingTo(targetBefore.getWarehouseOnHandBase().add(quantity));

        List<LotTransaction> lotRows;
        try (Stream<LotTransaction> rows = lotRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, headerId)) {
            lotRows = rows.toList();
        }
        assertThat(lotRows).hasSize(2);
        assertThat(lotRows).filteredOn(row -> "target".equals(row.getRefType()))
                .singleElement().satisfies(row -> assertThat(row.getLotId()).isPositive());
        verifyNoInteractions(eventPublish);
    }
}

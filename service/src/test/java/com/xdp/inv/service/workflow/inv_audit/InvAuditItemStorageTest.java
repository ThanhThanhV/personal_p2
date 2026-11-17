package com.xdp.inv.service.workflow.inv_audit;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.support.AuditStorageValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvAuditItemStorageTest {

    private final InvAuditDetailRepo details = mock(InvAuditDetailRepo.class);
    private final LotMasterRepo lots = mock(LotMasterRepo.class);
    private final InvAuditScopeValidator validator = new InvAuditScopeValidator(details, lots,
            mock(MdInventoryCatalog.class), mock(AuditStorageValidator.class));
    private final RequestContext context = RequestContext.of(137L, "audit-storage-test");
    private final InvAudit audit = InvAudit.builder().id(10L).companyId(137L).code("AUDIT-10")
            .siteId(30L).warehouseId(40L).build();

    @Test
    void sameItemStorageIsDuplicateEvenWithDifferentLots() {
        assertDuplicate(() -> validator.validateLotScope(audit, List.of(lot(1, 70L), lot(2, 70L))));
        assertDuplicate(() -> validator.validateLotScope(audit, List.of(lot(1, null), lot(2, null))));
    }

    @Test
    void warehouseAndDifferentLocationsRemainIndependent() {
        assertThatCode(() -> validator.validateLotScope(audit, List.of(lot(1, null), lot(2, 70L), lot(3, 71L))))
                .doesNotThrowAnyException();
    }

    @Test
    void addingADifferentLotCannotDuplicateTheStoredBucketAndRetryIsIdempotent() {
        when(details.findByCompanyIdAndAuditIdOrderById(137L, 10L))
                .thenReturn(List.of(InvAuditDetail.builder().lotId(1L).build()));
        when(lots.findByCompanyIdAndIdIn(137L, Set.of(1L))).thenAnswer(call -> Stream.of(lot(1, 70L)));
        assertDuplicate(() -> validator.selectNewLots(context, audit, List.of(lot(2, 70L))));
        assertThat(validator.selectNewLots(context, audit, List.of(lot(1, 70L)))).isEmpty();
        assertThat(validator.selectNewLots(context, audit, List.of(lot(2, 71L)))).hasSize(1);
    }

    private LotMaster lot(long id, Long location) {
        return LotMaster.builder().id(id).companyId(137L).itemId(20L).code("LOT-" + id)
                .siteId(30L).warehouseId(40L).locationId(location).status(1).unit("EA")
                .unitCost(BigDecimal.ONE).available(BigDecimal.TEN).build();
    }

    private void assertDuplicate(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.inv_audit_duplicate_item_storage.getCode()));
    }
}

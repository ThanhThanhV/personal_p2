package com.xdp.inv.integration;

import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class IntegrationServiceAccountValidationTest {

    @Test
    void invalidAccountIsRejectedBeforeKafkaPublish() {
        IntegrationService service = new IntegrationService();
        service.accountUsageValidator = new AccountUsageValidator(null);
        service.eventPublish = mock(EventPublish.class);

        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).build();
        List<InvAccountingDTO> accounts = List.of(
                InvAccountingDTO.builder().accounting("111").build(),
                InvAccountingDTO.builder().accounting("999").build()
        );

        assertThrows(BusinessException.class, () -> service.syncErpGL(
                RequestContext.of(137L, "tester"),
                header,
                accounts,
                List.of(),
                Set.of("111")
        ));

        verifyNoInteractions(service.eventPublish);
    }
}

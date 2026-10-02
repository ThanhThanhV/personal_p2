package com.xdp.inv.controller;

import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Kiem tra binding JSON va validation HTTP; khong bo qua @Valid o bien API. */
class AuditAdjustmentOptionsApiTest {
    @Test
    void nhanNhieuMaKiemKeVaTenantTuHeader() throws Exception {
        var business = mock(AdjustAuditTransactionBusiness.class);
        when(business.findDetailOptions(any(), any())).thenReturn(List.of());
        var mvc = MockMvcBuilders.standaloneSetup(new AuditAdjustmentOptionsController(business))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
        mvc.perform(post("/audit/adjustment/details/search").header("cid", "137").header("uid", "tester")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"direction":"ADJ-OUT","auditCodes":["AUDIT-10","AUDIT-20"]}
                        """))
                .andExpect(status().isOk());
        verify(business).findDetailOptions(argThat(context -> context.getCompanyId().equals(137L)),
                argThat(request -> request.getAuditCodes().size() == 2));
    }

    @Test
    void chanBoLocSaiTruocKhiGoiBusiness() throws Exception {
        var business = mock(AdjustAuditTransactionBusiness.class);
        try (var validator = new LocalValidatorFactoryBean()) {
            validator.afterPropertiesSet();
            var mvc = MockMvcBuilders.standaloneSetup(new AuditAdjustmentOptionsController(business))
                    .setValidator(validator).setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
            for (String body : List.of("{}", "{\"direction\":\"ADJ\"}",
                    "{\"direction\":\"ADJ-IN\",\"auditCodes\":[\"\"]}")) {
                mvc.perform(post("/audit/adjustment/headers/search").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
            }
        }
        verifyNoInteractions(business);
    }
}

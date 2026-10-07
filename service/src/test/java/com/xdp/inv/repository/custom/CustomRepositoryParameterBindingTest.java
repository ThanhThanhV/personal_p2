package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.PreparedStatement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CustomRepositoryParameterBindingTest {

    private final RequestContext context = RequestContext.builder()
            .companyId(10L)
            .requester("tester")
            .build();

    @Test
    void invAccountingInsertAndUpdateBindEveryDeclaredColumn() throws Exception {
        InvAccountingCustomRepo repository = new InvAccountingCustomRepo();
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        InvAccountingDTO dto = new InvAccountingDTO();
        dto.setId(101L);
        dto.setInvTransactionId(102L);
        dto.setLotTransactionId(103L);

        PreparedStatement insert = mock(PreparedStatement.class);
        ReflectionTestUtils.invokeMethod(repository, "insertPrePared", insert, context, dto);

        assertThat(countPlaceholders(repository.getInsertSql())).isEqualTo(20);
        verify(insert).setObject(9, 102L);
        verify(insert).setObject(10, 103L);
        verify(insert).setObject(20, null);

        PreparedStatement update = mock(PreparedStatement.class);
        ReflectionTestUtils.invokeMethod(repository, "updatePrePared", update, context, dto);

        assertThat(countPlaceholders(repository.getUpdateSql())).isEqualTo(18);
        verify(update).setObject(5, 102L);
        verify(update).setObject(6, 103L);
        verify(update).setObject(18, 101L);
    }

    @Test
    void lotTransactionInsertAndUpdateBindStandardCostCreditAndDebit() throws Exception {
        LotTransactionCustomRepo repository = new LotTransactionCustomRepo(
                mock(NamedParameterJdbcTemplate.class));
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        LotTransactionDTO dto = new LotTransactionDTO();
        dto.setId(201L);
        dto.setCredit("CREDIT");
        dto.setDebit("DEBIT");

        PreparedStatement insert = mock(PreparedStatement.class);
        ReflectionTestUtils.invokeMethod(repository, "insertPrePared", insert, context, dto);

        assertThat(countPlaceholders(repository.getInsertSql())).isEqualTo(29);
        verify(insert).setObject(28, "CREDIT");
        verify(insert).setObject(29, "DEBIT");

        PreparedStatement update = mock(PreparedStatement.class);
        ReflectionTestUtils.invokeMethod(repository, "updatePrePared", update, context, dto);

        assertThat(countPlaceholders(repository.getUpdateSql())).isEqualTo(27);
        verify(update).setObject(24, "CREDIT");
        verify(update).setObject(25, "DEBIT");
        verify(update).setObject(27, 201L);
    }

    private long countPlaceholders(CharSequence sql) {
        return sql.toString().chars().filter(character -> character == '?').count();
    }
}

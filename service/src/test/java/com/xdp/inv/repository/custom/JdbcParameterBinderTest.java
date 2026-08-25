package com.xdp.inv.repository.custom;

import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.Types;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

class JdbcParameterBinderTest {

    @Test
    void shouldBindNormalNullAndTypedParametersInDeclarationOrder() throws Exception {
        PreparedStatement statement = mock(PreparedStatement.class);

        JdbcParameterBinder.bind(statement,
                "first",
                null,
                JdbcParameterBinder.typed("2026-08-25", Types.TIMESTAMP));

        var ordered = inOrder(statement);
        ordered.verify(statement).setObject(1, "first");
        ordered.verify(statement).setObject(2, null);
        ordered.verify(statement).setObject(3, "2026-08-25", Types.TIMESTAMP);
        ordered.verifyNoMoreInteractions();
    }

    @Test
    void cursorShouldKeepPositionAcrossConditionalBranches() throws Exception {
        PreparedStatement statement = mock(PreparedStatement.class);

        JdbcParameterBinder.Cursor parameters = JdbcParameterBinder.cursor(statement).bind(10L);
        parameters.bindNull(Types.ARRAY).bind("last");

        var ordered = inOrder(statement);
        ordered.verify(statement).setObject(1, 10L);
        ordered.verify(statement).setNull(2, Types.ARRAY);
        ordered.verify(statement).setObject(3, "last");
        ordered.verifyNoMoreInteractions();
    }
}

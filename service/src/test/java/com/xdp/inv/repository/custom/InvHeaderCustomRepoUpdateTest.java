package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvHeaderCustomRepoUpdateTest {

    private final InvHeaderCustomRepo repository = new InvHeaderCustomRepo();
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement statement = mock(PreparedStatement.class);

    @BeforeEach
    void setUp() throws Exception {
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        when(connection.prepareStatement(anyString())).thenReturn(statement);
    }

    @Test
    void capNhatKhongTrungBanGhiNaoPhaiBaoLoi() throws Exception {
        when(statement.executeUpdate()).thenReturn(0);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(677134909626880L)
                .version(1L)
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> repository.updateFields(
                        connection,
                        RequestContext.of(137L, "tester"),
                        header,
                        Map.of("status", ApplicationConstants.STATUS_APPROVED)
                )
        );

        assertEquals(
                ApplicationConstants.ValidationCode.inv_header_validate_update_failed.getCode(),
                exception.getCode()
        );
    }

    @Test
    void thieuDinhDanhHeaderPhaiBaoLoiChuan() {
        InvHeaderDTO header = InvHeaderDTO.builder()
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> repository.updateFields(
                        connection,
                        RequestContext.of(137L, "tester"),
                        header,
                        Map.of("status", ApplicationConstants.STATUS_APPROVED)
                )
        );

        assertEquals(
                ApplicationConstants.ValidationCode.inv_header_validate_update_invalid.getCode(),
                exception.getCode()
        );
    }
}

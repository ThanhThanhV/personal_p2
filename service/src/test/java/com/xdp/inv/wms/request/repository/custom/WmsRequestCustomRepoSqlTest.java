package com.xdp.inv.wms.request.repository.custom;

import com.xdp.inv.repository.custom.AbstractSqlProvider;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class WmsRequestCustomRepoSqlTest {

    @Test
    void requestHeaderSqlMustMatchAllEntityColumns() {
        assertSql(new WmsRequestHeaderCustomRepo(), 17, 15);
    }

    @Test
    void requestLineSqlMustMatchAllEntityColumns() {
        assertSql(new WmsRequestLineCustomRepo(), 32, 30);
    }

    private void assertSql(AbstractSqlProvider repo, int insertParameters, int updateParameters) {
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service");

        assertThat(countParameters(repo.getInsertSql())).isEqualTo(insertParameters);
        assertThat(countParameters(repo.getUpdateSql())).isEqualTo(updateParameters);
        assertThat(countParameters(repo.getDeleteSql())).isEqualTo(2);
        assertThat(repo.getInsertSql().toString()).doesNotContain("{db_schema}");
    }

    private long countParameters(StringBuilder sql) {
        return sql.chars().filter(character -> character == '?').count();
    }
}

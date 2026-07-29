package com.xdp.inv.wms.operation.repository.custom;

import com.xdp.inv.repository.custom.AbstractSqlProvider;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class WmsTaskCustomRepoSqlTest {

    @Test
    void taskSqlMustMatchAllEntityColumns() {
        assertSql(new WmsTaskCustomRepo(), 14, 12);
    }

    @Test
    void taskLineSqlMustMatchAllEntityColumns() {
        WmsTaskLineCustomRepo repo = new WmsTaskLineCustomRepo();
        assertSql(repo, 24, 22);
        assertThat(repo.getInsertSql().toString()).contains("ref_line_id");
        assertThat(repo.getUpdateSql().toString()).contains("ref_line_id = ?");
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
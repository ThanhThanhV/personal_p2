package com.xdp.inv.wms.repository.custom;

import com.xdp.inv.repository.custom.AbstractSqlProvider;
import com.xdp.inv.wms.operation.repository.custom.WmsTaskCustomRepo;
import com.xdp.inv.wms.operation.repository.custom.WmsTaskLineCustomRepo;
import com.xdp.inv.wms.request.repository.custom.WmsRequestHeaderCustomRepo;
import com.xdp.inv.wms.request.repository.custom.WmsRequestLineCustomRepo;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class WmsCustomRepoSqlTest {

    @Test
    void requestHeaderSqlMustMatchAllEntityColumns() {
        assertSql(new WmsRequestHeaderCustomRepo(), 17, 15);
    }

    @Test
    void requestLineSqlMustMatchAllEntityColumns() {
        assertSql(new WmsRequestLineCustomRepo(), 30, 28);
    }

    @Test
    void taskSqlMustMatchAllEntityColumns() {
        assertSql(new WmsTaskCustomRepo(), 13, 11);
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

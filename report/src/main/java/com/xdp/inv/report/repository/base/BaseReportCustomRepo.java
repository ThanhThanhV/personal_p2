package com.xdp.inv.report.repository.base;

import org.springframework.beans.factory.annotation.Value;
import com.xdp.lib.dto.RequestContext;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.util.Set;

public abstract class BaseReportCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    public abstract String getName();

    protected String withSchema(String sql) {
        return sql.replace("{{schema}}", dbSchema);
    }

    protected Set<String> valueOrPlaceholder(Set<String> values) {
        return values == null || values.isEmpty() ? Set.of("#") : values;
    }

    protected MapSqlParameterSource commonParameters(
            RequestContext context,
            ReportQuery query,
            Pageable pageable
    ) {
        return new MapSqlParameterSource()
                .addValue("companyId", context.getCompanyId())
                .addValue("startTime", query.startTime())
                .addValue("endTime", query.endTime())
                .addValue("filterItems", !query.itemCodes().isEmpty())
                .addValue("filterSites", !query.siteCodes().isEmpty())
                .addValue("filterWarehouses", !query.warehouseCodes().isEmpty())
                .addValue("itemCodes", valueOrPlaceholder(query.itemCodes()))
                .addValue("siteCodes", valueOrPlaceholder(query.siteCodes()))
                .addValue("warehouseCodes", valueOrPlaceholder(query.warehouseCodes()))
                .addValue("limit", pageable.getPageSize())
                .addValue("offset", pageable.getOffset());
    }
}

package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    public List<WarehouseDTO> getListBy(RequestContext context, WarehouseSearch search) {
        try {
            Set<Long> siteIds = search.resolveSiteIds();

            String sql = ("""
                      SELECT 
                          x.id,
                          x.status,
                          x.company_id,
                          x.code,
                          x.name,
                          x.type,
                          x.site_id,
                          x.site_code,
                          x.max_location_type,
                          x.modified_date,
                          0 AS parent_id,
                          x.create_date
                      FROM {db_schema}.warehouse x
                      WHERE x.company_id = :cid
                        AND (
                          LOWER(CONCAT(COALESCE(x.code, ''), COALESCE(x.name, ''))) LIKE
                          CONCAT('%%', LOWER(:keyword), '%%')
                              OR :keyword = '#'
                          )
                        AND (x.status = :status OR :status = -1)
                        AND (x.id = :id OR :id = -1)
                        AND (-1 IN (:siteIds) OR x.site_id IN (:siteIds))
                    
                      UNION ALL
                    
                      SELECT 
                          wl.id,
                          wl.status,
                          wl.company_id,
                          wl.code,
                          wl.name,
                          wl.type,
                          w.site_id,
                          w.site_code,
                          NULL AS max_location_type,
                          wl.modified_date,
                          COALESCE(wl.parent_id, wl.warehouse_id) AS parent_id,
                          wl.create_date
                      FROM {db_schema}.warehouse_location wl
                      INNER JOIN {db_schema}.warehouse w ON w.id = wl.warehouse_id
                      WHERE wl.company_id = :cid
                        AND (
                          LOWER(CONCAT(COALESCE(wl.code, ''), COALESCE(wl.name, ''))) LIKE
                          CONCAT('%%', LOWER(:keyword), '%%')
                              OR :keyword = '#'
                          )
                        AND (wl.status = :status OR :status = -1)
                        AND (wl.id = :id OR :id = -1)
                        AND (-1 IN (:siteIds) OR w.site_id IN (:siteIds))
                    
                      ORDER BY name, create_date DESC
                    """);

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("siteIds", siteIds);
            parameters.addValue("id", search.getId());
            parameters.addValue("status", search.getStatus());

            return jdbcTemplate.query(sql, parameters, (rs, rowNum) -> fromResultSet(rs));
        } catch (Exception e) {
            log.error("---> WarehouseCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    public static WarehouseDTO fromResultSet(ResultSet rs) throws SQLException {
        WarehouseDTO dto = new WarehouseDTO();

        dto.setId(rs.getLong("id"));
        dto.setCompanyId(rs.getLong("company_id"));
        dto.setStatus(rs.getInt("status"));
        dto.setCode(rs.getString("code"));
        dto.setName(rs.getString("name"));
        dto.setType(rs.getString("type"));
        dto.setSiteId(rs.getLong("site_id"));
        dto.setSiteCode(rs.getString("site_code"));
        dto.setMaxLocationType(rs.getString("max_location_type"));
        dto.setParentId(rs.getLong("parent_id"));
        dto.setModifiedDate(toInstant(rs, "modified_date"));

        return dto;
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp != null ? timestamp.toInstant() : null;
    }

}

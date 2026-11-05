package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemAttributeResponse;
import com.xdp.inv.model.ItemAttribute;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemAttributeRepo extends BaseRepo<ItemAttribute, Long> {

    Stream<ItemAttribute> findByCompanyIdAndItemId(Long cid, Long itemId);

    void deleteByCompanyIdAndItemIdAndIdIn(Long cid, Long itemId, List<Long> ids);

    @Query(
            value = """
                    SELECT
                        t.code,
                        t.data_type AS dataType,
                        array_agg(t.val ORDER BY t.sort_val) AS values
                    FROM (
                        SELECT DISTINCT
                            ia.code,
                            ia.data_type,
                            CASE
                                WHEN ia.data_type = 'NUMBER' THEN
                                    CASE
                                        WHEN jsonb_typeof(v.value) = 'number'
                                            THEN (v.value)::numeric::text
                                        ELSE
                                            (v.value #>> '{}')::numeric::text
                                    END
                                        
                                WHEN ia.data_type = 'DATE' THEN
                                    (((v.value #>> '{}')::timestamp)::date)::text
                                        
                                ELSE
                                    v.value #>> '{}'
                            END AS val,
                                        
                            CASE
                                WHEN ia.data_type = 'NUMBER' THEN
                                    CASE
                                        WHEN jsonb_typeof(v.value) = 'number'
                                            THEN (v.value)::numeric::text
                                        ELSE
                                            (v.value #>> '{}')::numeric::text
                                    END
                                        
                                WHEN ia.data_type = 'DATE' THEN
                                    (((v.value #>> '{}')::timestamp)::date)::text
                                        
                                ELSE
                                    v.value #>> '{}'
                            END AS sort_val
                                        
                        FROM {h-schema}item_attribute ia
                        CROSS JOIN LATERAL jsonb_array_elements(ia.values) AS v(value)
                        WHERE ia.company_id = :cid
                            AND v.value IS NOT NULL
                            AND (
                                ia.data_type NOT IN ('NUMBER', 'DATE')
                                OR (
                                    ia.data_type = 'NUMBER'
                                    AND (
                                        jsonb_typeof(v.value) = 'number'
                                        OR (v.value #>> '{}') ~ '^-?\\d+(\\.\\d+)?$'
                                    )
                                )
                                OR (
                                    ia.data_type = 'DATE'
                                    AND (v.value #>> '{}') ~ '^\\d{4}-\\d{2}-\\d{2}'
                                )
                            )
                    ) t
                    GROUP BY t.code, t.data_type;
                    """,
            nativeQuery = true
    )
    Stream<ItemAttributeResponse> findByCompanyId(@Param("cid") Long cid);

    @Query("""
            SELECT iat
            FROM ItemAttribute iat
            JOIN Item it ON it.id = iat.itemId AND it.companyId = iat.companyId
            WHERE iat.companyId = :cid
              AND (it.code IN :itemCodes)
            ORDER BY iat.createDate DESC
            """)
    Stream<ItemAttribute> findByItemCodes(Long cid, Set<String> itemCodes);

}

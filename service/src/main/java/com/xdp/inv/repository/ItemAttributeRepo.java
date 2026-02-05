package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemAttributeResponse;
import com.xdp.inv.model.ItemAttribute;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.stream.Stream;

public interface ItemAttributeRepo extends BaseRepo<ItemAttribute, Long> {

    Stream<ItemAttribute> findByCompanyIdAndItemId(Long cid, Long itemId);

    void deleteByCompanyIdAndItemIdAndIdIn(Long cid, Long itemId, List<Long> ids);

    @Query(
            value = """
                    SELECT
                     t.code,
                        t.data_type AS dataType,
                        jsonb_agg(t.val ORDER BY t.sort_val) AS values
                    FROM (
                        SELECT DISTINCT
                            ia.code,
                            ia.data_type,
                            CASE
                                WHEN ia.data_type = 'NUMBER'
                                    THEN to_jsonb(
                                        CASE
                                            WHEN jsonb_typeof(v.value) = 'number'
                                                THEN (v.value)::numeric
                                            ELSE
                                                (v.value ->> '')::numeric
                                        END
                                    )
                                ELSE
                                    v.value
                            END AS val,
                            CASE
                                WHEN ia.data_type = 'NUMBER'
                                    THEN (
                                        CASE
                                            WHEN jsonb_typeof(v.value) = 'number'
                                                THEN (v.value)::numeric
                                            ELSE
                                                (v.value ->> '')::numeric
                                        END
                                    )::text
                                ELSE
                                    v.value::text
                            END AS sort_val
                        FROM scm_inv_service.item_attribute ia
                        CROSS JOIN LATERAL jsonb_array_elements(ia.values) AS v(value)
                        WHERE ia.company_id = :cid
                            AND ia.code = :code
                            AND v.value IS NOT NULL
                            AND (
                                ia.data_type <> 'NUMBER'
                                OR (
                                    ia.data_type = 'NUMBER'
                                    AND (
                                        jsonb_typeof(v.value) = 'number'
                                        OR (v.value ->> '') ~ '^-?\\d+(\\.\\d+)?$'
                                    )
                                )
                            )
                    ) t
                    GROUP BY t.code, t.data_type;             
                    """,
            nativeQuery = true
    )
    Stream<ItemAttributeResponse> findByCompanyIdAndCode(@Param("cid") Long cid, @Param("code") String code);

}

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.system_sequence
        WHERE cid IS NOT NULL
          AND code IS NOT NULL
        GROUP BY cid, code
        HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION
            'Dung migration sequence: ton tai trung cap cid va code trong system_sequence';
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_system_sequence_cid_code
    ON scm_inv_service.system_sequence (cid, code);

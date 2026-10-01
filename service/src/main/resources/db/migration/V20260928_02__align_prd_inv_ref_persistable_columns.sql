/*
 * Dong bo schema prd_inv_ref voi PersistableEntity<Long>.
 * Migration V20260928_01 da duoc ap dung tren mot so moi truong nen khong sua lai file cu.
 */
ALTER TABLE scm_inv_service.prd_inv_ref
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS status INTEGER NOT NULL DEFAULT 1;

COMMENT ON COLUMN scm_inv_service.prd_inv_ref.version
    IS 'Phien ban optimistic locking ke thua tu PersistableEntity';
COMMENT ON COLUMN scm_inv_service.prd_inv_ref.status
    IS 'Trang thai ban ghi ke thua tu PersistableEntity; mac dinh dang hoat dong';

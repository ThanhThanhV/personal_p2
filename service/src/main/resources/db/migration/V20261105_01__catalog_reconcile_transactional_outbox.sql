-- Outbox do ns-kafka 4.2.16 sở hữu; không thêm bảng/repository danh mục riêng tại Kho.
-- Lưu catalog-reconcile cùng transaction ghi danh mục, relay gửi sau commit và retry khi lỗi Kafka.
SET LOCAL lock_timeout = '5s';

CREATE TABLE IF NOT EXISTS scm_inv_service.xdp_kafka_logs (
    id BIGINT PRIMARY KEY,
    message_id VARCHAR(36),
    topic VARCHAR(255) NOT NULL,
    msg_key VARCHAR(255),
    event VARCHAR(255),
    company_id BIGINT,
    payload BYTEA,
    headers TEXT,
    status VARCHAR(16) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP WITH TIME ZONE,
    locked_until TIMESTAMP WITH TIME ZONE,
    locked_by VARCHAR(36),
    error_code VARCHAR(32),
    error_message VARCHAR(2000),
    created_at TIMESTAMP WITH TIME ZONE,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    sent_at TIMESTAMP WITH TIME ZONE
);

CREATE UNIQUE INDEX IF NOT EXISTS xdp_kafka_logs_msg_uk
    ON scm_inv_service.xdp_kafka_logs (message_id);
CREATE INDEX IF NOT EXISTS xdp_kafka_logs_due_idx
    ON scm_inv_service.xdp_kafka_logs (status, next_retry_at);
CREATE INDEX IF NOT EXISTS xdp_kafka_logs_sent_idx
    ON scm_inv_service.xdp_kafka_logs (status, sent_at);
CREATE INDEX IF NOT EXISTS xdp_kafka_logs_key_idx
    ON scm_inv_service.xdp_kafka_logs (topic, msg_key, status, id);

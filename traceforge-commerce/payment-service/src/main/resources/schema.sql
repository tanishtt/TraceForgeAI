CREATE TABLE IF NOT EXISTS payments (
    order_id varchar(80) PRIMARY KEY,
    amount_cents bigint NOT NULL CHECK (amount_cents > 0)
);

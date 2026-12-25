CREATE TABLE IF NOT EXISTS orders (
    id varchar(80) PRIMARY KEY,
    request_key varchar(80) NOT NULL UNIQUE,
    sku varchar(80) NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    amount_cents bigint NOT NULL DEFAULT 0 CHECK (amount_cents >= 0),
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','RESERVED','COMPLETED','REJECTED','REVIEW'))
);

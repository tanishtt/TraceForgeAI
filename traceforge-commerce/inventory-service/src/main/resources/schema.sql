CREATE TABLE IF NOT EXISTS stock (
    sku varchar(80) PRIMARY KEY,
    quantity integer NOT NULL CHECK (quantity >= 0),
    price_cents bigint NOT NULL CHECK (price_cents BETWEEN 1 AND 1000000000)
);

CREATE TABLE IF NOT EXISTS reservations (
    order_id varchar(80) PRIMARY KEY,
    sku varchar(80) NOT NULL REFERENCES stock(sku),
    quantity integer NOT NULL CHECK (quantity > 0),
    price_cents bigint NOT NULL CHECK (price_cents > 0)
);

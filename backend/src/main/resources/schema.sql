CREATE TABLE IF NOT EXISTS gs_shops (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(150) NOT NULL);
CREATE TABLE IF NOT EXISTS gs_owners (id BIGINT AUTO_INCREMENT PRIMARY KEY, shop_id BIGINT NOT NULL, email VARCHAR(254) NOT NULL UNIQUE, password_hash VARCHAR(255) NOT NULL, FOREIGN KEY (shop_id) REFERENCES gs_shops(id));
CREATE TABLE IF NOT EXISTS gs_items (id BIGINT AUTO_INCREMENT PRIMARY KEY, shop_id BIGINT NOT NULL, name VARCHAR(150) NOT NULL, original_price INT NOT NULL, sale_price INT NOT NULL, quantity INT NOT NULL, deadline DATETIME NOT NULL, image MEDIUMBLOB, sold_out BOOLEAN NOT NULL DEFAULT FALSE, deleted BOOLEAN NOT NULL DEFAULT FALSE, FOREIGN KEY (shop_id) REFERENCES gs_shops(id));
CREATE TABLE IF NOT EXISTS gs_bookings (id BIGINT AUTO_INCREMENT PRIMARY KEY, item_id BIGINT NOT NULL, customer_token VARCHAR(64) NOT NULL, customer_name VARCHAR(150) NOT NULL, customer_email VARCHAR(254) NOT NULL, customer_phone VARCHAR(40) NOT NULL, quantity INT NOT NULL, unit_price INT NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED', created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY (item_id) REFERENCES gs_items(id));
CREATE TABLE IF NOT EXISTS gs_customers (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(150) NOT NULL, email VARCHAR(254) NOT NULL UNIQUE, password_hash VARCHAR(255) NOT NULL);
CREATE TABLE IF NOT EXISTS gs_customer_bookings (booking_id BIGINT PRIMARY KEY, customer_id BIGINT NOT NULL, FOREIGN KEY (booking_id) REFERENCES gs_bookings(id), FOREIGN KEY (customer_id) REFERENCES gs_customers(id));
CREATE TABLE IF NOT EXISTS gs_booking_notifications (id BIGINT AUTO_INCREMENT PRIMARY KEY, booking_id BIGINT NOT NULL, status VARCHAR(20) NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, read_at TIMESTAMP NULL, INDEX (booking_id, read_at), FOREIGN KEY (booking_id) REFERENCES gs_bookings(id));
CREATE TABLE IF NOT EXISTS gs_owner_booking_notifications (id BIGINT AUTO_INCREMENT PRIMARY KEY, booking_id BIGINT NOT NULL UNIQUE, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, read_at TIMESTAMP NULL, INDEX (read_at), FOREIGN KEY (booking_id) REFERENCES gs_bookings(id));
CREATE TABLE IF NOT EXISTS gs_remember_tokens (token_hash CHAR(64) PRIMARY KEY, role VARCHAR(16) NOT NULL, principal_id BIGINT NOT NULL, expires_at DATETIME NOT NULL, INDEX (expires_at));

-- Extra images use their own table so existing products do not need a migration.
CREATE TABLE IF NOT EXISTS gs_item_images (item_id BIGINT NOT NULL, position INT NOT NULL, image MEDIUMBLOB NOT NULL, PRIMARY KEY (item_id, position), FOREIGN KEY (item_id) REFERENCES gs_items(id));

-- New items keep their original upload time; old items remain unchanged.
CREATE TABLE IF NOT EXISTS gs_item_uploads (item_id BIGINT PRIMARY KEY, uploaded_at DATETIME(6) NOT NULL, FOREIGN KEY (item_id) REFERENCES gs_items(id));

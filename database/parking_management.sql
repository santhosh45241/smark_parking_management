-- Smart Parking Lot Management System
-- MySQL 8+ Database Initialization Script
-- Database: parking_management

CREATE DATABASE IF NOT EXISTS parking_management
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE parking_management;

-- 1. Admins Table
CREATE TABLE IF NOT EXISTS admins (
    admin_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'ADMIN',
    account_status ENUM('ACTIVE', 'INACTIVE') NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_admins_username (username)
) ENGINE=InnoDB;

-- 2. Employees Table
CREATE TABLE IF NOT EXISTS employees (
    employee_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    employee_name VARCHAR(100) NOT NULL,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role ENUM('ADMIN', 'OPERATOR') NOT NULL DEFAULT 'OPERATOR',
    contact_number VARCHAR(20) NOT NULL,
    account_status ENUM('ACTIVE', 'INACTIVE') NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_employees_username (username)
) ENGINE=InnoDB;

-- 3. Vehicles Table
CREATE TABLE IF NOT EXISTS vehicles (
    vehicle_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_number VARCHAR(20) NOT NULL,
    vehicle_type ENUM('TWO_WHEELER', 'CAR', 'BUS', 'OTHER', 'ELECTRIC_VEHICLE') NOT NULL,
    owner_name VARCHAR(100) NOT NULL,
    contact_number VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_vehicles_number (vehicle_number),
    INDEX idx_vehicles_type (vehicle_type)
) ENGINE=InnoDB;

-- 4. Parking Slots Table
CREATE TABLE IF NOT EXISTS parking_slots (
    slot_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    slot_number VARCHAR(20) NOT NULL,
    slot_type ENUM('TWO_WHEELER', 'CAR', 'BUS', 'EV', 'VIP') NOT NULL,
    slot_status ENUM('AVAILABLE', 'OCCUPIED', 'RESERVED', 'DISABLED') NOT NULL DEFAULT 'AVAILABLE',
    is_ev_slot TINYINT(1) NOT NULL DEFAULT 0,
    is_vip_slot TINYINT(1) NOT NULL DEFAULT 0,
    UNIQUE KEY uk_slot_number (slot_number),
    INDEX idx_slot_type_status (slot_type, slot_status)
) ENGINE=InnoDB;

-- 5. Parking Records Table
CREATE TABLE IF NOT EXISTS parking_records (
    record_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    ticket_id VARCHAR(64) NOT NULL,
    entry_time DATETIME NOT NULL,
    exit_time DATETIME NULL,
    parking_duration BIGINT NOT NULL DEFAULT 0,
    rate_block_minutes INT NOT NULL DEFAULT 60,
    applied_first_rate DECIMAL(10,2) NULL,
    applied_additional_rate DECIMAL(10,2) NULL,
    parking_fee DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    record_status ENUM('ACTIVE', 'COMPLETED', 'CANCELLED') NOT NULL DEFAULT 'ACTIVE',
    lost_ticket TINYINT(1) NOT NULL DEFAULT 0,
    lost_ticket_fee DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    replacement_ticket_id VARCHAR(64) NULL,
    active_vehicle_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN record_status = 'ACTIVE' THEN vehicle_id ELSE NULL END
    ) STORED,
    active_slot_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN record_status = 'ACTIVE' THEN slot_id ELSE NULL END
    ) STORED,
    UNIQUE KEY uk_ticket_id (ticket_id),
    UNIQUE KEY uk_active_vehicle (active_vehicle_id),
    UNIQUE KEY uk_active_slot (active_slot_id),
    INDEX idx_records_status_entry (record_status, entry_time),
    INDEX idx_records_exit (exit_time),
    CONSTRAINT fk_records_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles(vehicle_id),
    CONSTRAINT fk_records_slot FOREIGN KEY (slot_id) REFERENCES parking_slots(slot_id)
) ENGINE=InnoDB;

-- 6. Parking Rates Table
CREATE TABLE IF NOT EXISTS parking_rates (
    rate_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_type ENUM('TWO_WHEELER', 'CAR', 'BUS', 'OTHER', 'ELECTRIC_VEHICLE') NOT NULL,
    block_minutes INT NOT NULL DEFAULT 60,
    first_hour_rate DECIMAL(10,2) NOT NULL,
    additional_hour_rate DECIMAL(10,2) NOT NULL,
    UNIQUE KEY uk_rates_vehicle_type (vehicle_type)
) ENGINE=InnoDB;

-- 7. Payments Table
CREATE TABLE IF NOT EXISTS payments (
    payment_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    record_id BIGINT NOT NULL,
    receipt_number VARCHAR(64) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    payment_method ENUM('CASH', 'UPI', 'CARD') NOT NULL,
    payment_status ENUM('SUCCESS', 'FAILED', 'PENDING') NOT NULL,
    payment_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    transaction_ref VARCHAR(64) NOT NULL,
    paid_record_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN payment_status = 'SUCCESS' THEN record_id ELSE NULL END
    ) STORED,
    UNIQUE KEY uk_receipt_number (receipt_number),
    UNIQUE KEY uk_paid_record (paid_record_id),
    INDEX idx_payments_status_time (payment_status, payment_time),
    CONSTRAINT fk_payments_record FOREIGN KEY (record_id) REFERENCES parking_records(record_id)
) ENGINE=InnoDB;

-- 8. Reservations Table
CREATE TABLE IF NOT EXISTS reservations (
    reservation_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    reservation_start DATETIME NOT NULL,
    reservation_end DATETIME NOT NULL,
    reservation_status ENUM('PENDING_APPROVAL', 'CONFIRMED', 'ACTIVE', 'COMPLETED', 'CANCELLED', 'REJECTED', 'EXPIRED') NOT NULL DEFAULT 'CONFIRMED',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_res_slot_window (slot_id, reservation_status, reservation_start, reservation_end),
    INDEX idx_res_status_start (reservation_status, reservation_start),
    CONSTRAINT fk_res_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles(vehicle_id) ON UPDATE CASCADE,
    CONSTRAINT fk_res_slot FOREIGN KEY (slot_id) REFERENCES parking_slots(slot_id) ON UPDATE CASCADE
) ENGINE=InnoDB;

-- 9. EV Charging Sessions Table
CREATE TABLE IF NOT EXISTS ev_charging_sessions (
    session_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    charging_start DATETIME NOT NULL,
    charging_end DATETIME NULL,
    charging_status ENUM('CHARGING', 'COMPLETED', 'STOPPED') NOT NULL DEFAULT 'CHARGING',
    energy_kwh DECIMAL(8,2) NOT NULL DEFAULT 0.00,
    charging_fee DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    INDEX idx_ev_status (charging_status),
    CONSTRAINT fk_ev_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles(vehicle_id) ON UPDATE CASCADE,
    CONSTRAINT fk_ev_slot FOREIGN KEY (slot_id) REFERENCES parking_slots(slot_id) ON UPDATE CASCADE
) ENGINE=InnoDB;

-- 10. Notifications Table
CREATE TABLE IF NOT EXISTS notifications (
    notification_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    notification_message VARCHAR(500) NOT NULL,
    notification_type ENUM('INFO', 'WARNING', 'CRITICAL', 'ALERT') NOT NULL DEFAULT 'INFO',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    notification_status ENUM('UNREAD', 'READ') NOT NULL DEFAULT 'UNREAD',
    dedup_key VARCHAR(128) NULL,
    INDEX idx_notif_status_time (notification_status, created_at),
    INDEX idx_notif_dedup (dedup_key, created_at)
) ENGINE=InnoDB;

-- 11. Audit Logs Table
CREATE TABLE IF NOT EXISTS audit_logs (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    employee_id BIGINT NULL,
    actor_username VARCHAR(64) NOT NULL,
    action VARCHAR(80) NOT NULL,
    description VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_audit_time (created_at),
    CONSTRAINT fk_audit_employee FOREIGN KEY (employee_id) REFERENCES employees(employee_id) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB;

-- 12. System Settings Table
CREATE TABLE IF NOT EXISTS system_settings (
    setting_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    setting_name VARCHAR(80) NOT NULL,
    setting_value VARCHAR(255) NOT NULL,
    UNIQUE KEY uk_setting_name (setting_name)
) ENGINE=InnoDB;

-- 13. Mobile QR & Greeting Message Logs Table
CREATE TABLE IF NOT EXISTS message_logs (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_number VARCHAR(20) NOT NULL,
    mobile_number VARCHAR(20) NOT NULL,
    ticket_id VARCHAR(64) NOT NULL,
    greeting_message TEXT NOT NULL,
    qr_link VARCHAR(500) NOT NULL,
    delivery_channel VARCHAR(40) NOT NULL DEFAULT 'SMS_SIMULATED',
    delivery_status VARCHAR(80) NOT NULL,
    sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_msg_vehicle_time (vehicle_number, sent_at)
) ENGINE=InnoDB;

-- Default Parking Rates (Section 9)
INSERT IGNORE INTO parking_rates (vehicle_type, block_minutes, first_hour_rate, additional_hour_rate) VALUES
('TWO_WHEELER', 60, 10.00, 5.00),
('CAR', 60, 30.00, 20.00),
('BUS', 60, 50.00, 30.00),
('OTHER', 60, 20.00, 10.00),
('ELECTRIC_VEHICLE', 60, 20.00, 10.00);

-- Default System Settings
INSERT IGNORE INTO system_settings (setting_name, setting_value) VALUES
('parking_capacity', '36'),
('reservation_grace_minutes', '30'),
('max_parking_hours', '24'),
('ev_charging_hourly_rate', '40.00'),
('lost_ticket_fee', '100.00'),
('app_theme', 'LIGHT'),
('alerts_enabled', 'true'),
('occupancy_alert_threshold', '80'),
('mobile_greeting_enabled', 'true'),
('qr_portal_base_url', 'https://smark-parking-management.vercel.app/ticket'),
('sms_provider', 'NONE_DEMO'),
('sms_sender_number', ''),
('sms_account_id', ''),
('sms_webhook_url', ''),
('upi_vpa', 'smartparking@upi'),
('upi_payee_name', 'Smart City Parking');

-- Default Smart City Parking Slots (36 Slots across 5 Categories)
INSERT IGNORE INTO parking_slots (slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot) VALUES
('TW-01', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-02', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-03', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-04', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-05', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-06', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-07', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-08', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-09', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('TW-10', 'TWO_WHEELER', 'AVAILABLE', 0, 0),
('CAR-01', 'CAR', 'AVAILABLE', 0, 0),
('CAR-02', 'CAR', 'AVAILABLE', 0, 0),
('CAR-03', 'CAR', 'AVAILABLE', 0, 0),
('CAR-04', 'CAR', 'AVAILABLE', 0, 0),
('CAR-05', 'CAR', 'AVAILABLE', 0, 0),
('CAR-06', 'CAR', 'AVAILABLE', 0, 0),
('CAR-07', 'CAR', 'AVAILABLE', 0, 0),
('CAR-08', 'CAR', 'AVAILABLE', 0, 0),
('CAR-09', 'CAR', 'AVAILABLE', 0, 0),
('CAR-10', 'CAR', 'AVAILABLE', 0, 0),
('CAR-11', 'CAR', 'AVAILABLE', 0, 0),
('CAR-12', 'CAR', 'AVAILABLE', 0, 0),
('BUS-01', 'BUS', 'AVAILABLE', 0, 0),
('BUS-02', 'BUS', 'AVAILABLE', 0, 0),
('BUS-03', 'BUS', 'AVAILABLE', 0, 0),
('BUS-04', 'BUS', 'AVAILABLE', 0, 0),
('EV-01', 'EV', 'AVAILABLE', 1, 0),
('EV-02', 'EV', 'AVAILABLE', 1, 0),
('EV-03', 'EV', 'AVAILABLE', 1, 0),
('EV-04', 'EV', 'AVAILABLE', 1, 0),
('EV-05', 'EV', 'AVAILABLE', 1, 0),
('EV-06', 'EV', 'AVAILABLE', 1, 0),
('VIP-01', 'VIP', 'AVAILABLE', 0, 1),
('VIP-02', 'VIP', 'AVAILABLE', 0, 1),
('VIP-03', 'VIP', 'AVAILABLE', 0, 1),
('VIP-04', 'VIP', 'AVAILABLE', 0, 1);

-- Default Admin & Operator accounts are seeded with PBKDF2-HMAC-SHA256 salted hashes
-- Default Admin:    username = admin    | password = admin123
-- Default Operator: username = operator | password = operator123
-- (Hashes updated once generated or verified at startup by DatabaseInitializer)
INSERT IGNORE INTO admins (username, password_hash, role, account_status) VALUES
('admin', 'pbkdf2$65536$eGBQFE6l9IZIcWvixul2qw==$bizzDRseDioSvIzPnGq3GKVTRh9aIXSsKlCRfLpVNBY=', 'ADMIN', 'ACTIVE');

INSERT IGNORE INTO employees (employee_name, username, password_hash, role, contact_number, account_status) VALUES
('System Operator', 'operator', 'pbkdf2$65536$lJnkLYyUNAwVvGJ4dl1Nrg==$Hrbxt80IZ7vQ1VznXdbL9RD5aGZmFr9bz5oHlv4Bj0Y=', 'OPERATOR', '9876543210', 'ACTIVE');

const crypto = require("crypto");
const mysql = require("mysql2/promise");

const CATEGORY_SLOTS = {
  TWO_WHEELER: ["TWO_WHEELER"],
  CAR: ["CAR", "VIP"],
  BUS: ["BUS"],
  OTHER: ["CAR", "BUS", "VIP"],
  ELECTRIC_VEHICLE: ["EV"]
};

const SEED_SLOTS = [
  ...Array.from({ length: 10 }, (_, i) => [`TW-${String(i + 1).padStart(2, "0")}`, "TWO_WHEELER", 0, 0]),
  ...Array.from({ length: 12 }, (_, i) => [`CAR-${String(i + 1).padStart(2, "0")}`, "CAR", 0, 0]),
  ...Array.from({ length: 4 }, (_, i) => [`BUS-${String(i + 1).padStart(2, "0")}`, "BUS", 0, 0]),
  ...Array.from({ length: 6 }, (_, i) => [`EV-${String(i + 1).padStart(2, "0")}`, "EV", 1, 0]),
  ...Array.from({ length: 4 }, (_, i) => [`VIP-${String(i + 1).padStart(2, "0")}`, "VIP", 0, 1])
];

let pool = null;
let schemaInitialized = false;

function getDbConfigSummary() {
  const url = process.env.MYSQL_URL || process.env.DATABASE_URL || process.env.PARKING_DB_URL || "";
  const host = process.env.MYSQL_HOST || process.env.DB_HOST || process.env.PARKING_DB_HOST || "";
  const database = process.env.MYSQL_DATABASE || process.env.DB_NAME || process.env.PARKING_DB_NAME || "parking_management";
  const user = process.env.MYSQL_USER || process.env.DB_USER || process.env.PARKING_DB_USER || "";
  const password = process.env.MYSQL_PASSWORD ?? process.env.DB_PASSWORD ?? process.env.PARKING_DB_PASSWORD ?? "";
  const port = Number(process.env.MYSQL_PORT || process.env.DB_PORT || process.env.PARKING_DB_PORT || 3306);
  const configured = Boolean(url.trim() || host.trim());
  return { url: url.trim(), host: host.trim(), port, database, user, password, configured };
}

function isDbConfigured() {
  return getDbConfigSummary().configured;
}

function buildSslOption(host) {
  if (process.env.MYSQL_SSL === "false" || host === "localhost" || host === "127.0.0.1") {
    return undefined;
  }
  if (process.env.MYSQL_CA_CERT) {
    return { ca: process.env.MYSQL_CA_CERT, rejectUnauthorized: true, minVersion: "TLSv1.2" };
  }
  return {
    rejectUnauthorized: process.env.MYSQL_SSL_STRICT === "true",
    minVersion: "TLSv1.2"
  };
}

function getPool() {
  if (pool) return pool;
  const cfg = getDbConfigSummary();
  if (!cfg.configured) {
    throw new Error("Cloud MySQL is not configured. Set MYSQL_URL or MYSQL_HOST/MYSQL_USER/MYSQL_PASSWORD/MYSQL_DATABASE.");
  }

  if (cfg.url) {
    const parsed = new URL(cfg.url);
    const ssl = buildSslOption(parsed.hostname);
    pool = mysql.createPool({
      host: parsed.hostname,
      port: Number(parsed.port || 3306),
      user: decodeURIComponent(parsed.username),
      password: decodeURIComponent(parsed.password),
      database: (parsed.pathname || "/parking_management").replace(/^\//, "") || "parking_management",
      ssl,
      timezone: "+05:30",
      waitForConnections: true,
      connectionLimit: 5,
      enableKeepAlive: true
    });
  } else {
    pool = mysql.createPool({
      host: cfg.host,
      port: cfg.port,
      user: cfg.user,
      password: cfg.password,
      database: cfg.database,
      ssl: buildSslOption(cfg.host),
      timezone: "+05:30",
      waitForConnections: true,
      connectionLimit: 5,
      enableKeepAlive: true
    });
  }
  return pool;
}

async function ensureSchema() {
  const p = getPool();
  if (schemaInitialized) return p;

  const statements = [
    `CREATE TABLE IF NOT EXISTS admins (
      admin_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      username VARCHAR(64) NOT NULL,
      password_hash VARCHAR(255) NOT NULL,
      role VARCHAR(32) NOT NULL DEFAULT 'ADMIN',
      account_status ENUM('ACTIVE', 'INACTIVE') NOT NULL DEFAULT 'ACTIVE',
      created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
      UNIQUE KEY uk_admins_username (username)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS employees (
      employee_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      employee_name VARCHAR(100) NOT NULL,
      username VARCHAR(64) NOT NULL,
      password_hash VARCHAR(255) NOT NULL,
      role ENUM('ADMIN', 'OPERATOR') NOT NULL DEFAULT 'OPERATOR',
      contact_number VARCHAR(20) NOT NULL,
      account_status ENUM('ACTIVE', 'INACTIVE') NOT NULL DEFAULT 'ACTIVE',
      created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
      UNIQUE KEY uk_employees_username (username)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS vehicles (
      vehicle_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      vehicle_number VARCHAR(20) NOT NULL,
      vehicle_type ENUM('TWO_WHEELER', 'CAR', 'BUS', 'OTHER', 'ELECTRIC_VEHICLE') NOT NULL,
      owner_name VARCHAR(100) NOT NULL,
      contact_number VARCHAR(20) NOT NULL,
      created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
      UNIQUE KEY uk_vehicles_number (vehicle_number),
      INDEX idx_vehicles_type (vehicle_type)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS parking_slots (
      slot_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      slot_number VARCHAR(20) NOT NULL,
      slot_type ENUM('TWO_WHEELER', 'CAR', 'BUS', 'EV', 'VIP') NOT NULL,
      slot_status ENUM('AVAILABLE', 'OCCUPIED', 'RESERVED', 'DISABLED') NOT NULL DEFAULT 'AVAILABLE',
      is_ev_slot TINYINT(1) NOT NULL DEFAULT 0,
      is_vip_slot TINYINT(1) NOT NULL DEFAULT 0,
      UNIQUE KEY uk_slot_number (slot_number),
      INDEX idx_slot_type_status (slot_type, slot_status)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS parking_records (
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
      active_vehicle_id BIGINT GENERATED ALWAYS AS (CASE WHEN record_status = 'ACTIVE' THEN vehicle_id ELSE NULL END) STORED,
      active_slot_id BIGINT GENERATED ALWAYS AS (CASE WHEN record_status = 'ACTIVE' THEN slot_id ELSE NULL END) STORED,
      UNIQUE KEY uk_ticket_id (ticket_id),
      UNIQUE KEY uk_active_vehicle (active_vehicle_id),
      UNIQUE KEY uk_active_slot (active_slot_id),
      INDEX idx_records_status_entry (record_status, entry_time),
      INDEX idx_records_exit (exit_time),
      CONSTRAINT fk_records_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles(vehicle_id),
      CONSTRAINT fk_records_slot FOREIGN KEY (slot_id) REFERENCES parking_slots(slot_id)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS parking_rates (
      rate_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      vehicle_type ENUM('TWO_WHEELER', 'CAR', 'BUS', 'OTHER', 'ELECTRIC_VEHICLE') NOT NULL,
      block_minutes INT NOT NULL DEFAULT 60,
      first_hour_rate DECIMAL(10,2) NOT NULL,
      additional_hour_rate DECIMAL(10,2) NOT NULL,
      UNIQUE KEY uk_rates_vehicle_type (vehicle_type)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS payments (
      payment_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      record_id BIGINT NOT NULL,
      receipt_number VARCHAR(64) NOT NULL,
      amount DECIMAL(10,2) NOT NULL,
      payment_method ENUM('CASH', 'UPI', 'CARD') NOT NULL,
      payment_status ENUM('SUCCESS', 'FAILED', 'PENDING') NOT NULL,
      payment_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
      transaction_ref VARCHAR(64) NOT NULL,
      paid_record_id BIGINT GENERATED ALWAYS AS (CASE WHEN payment_status = 'SUCCESS' THEN record_id ELSE NULL END) STORED,
      UNIQUE KEY uk_receipt_number (receipt_number),
      UNIQUE KEY uk_paid_record (paid_record_id),
      INDEX idx_payments_status_time (payment_status, payment_time),
      CONSTRAINT fk_payments_record FOREIGN KEY (record_id) REFERENCES parking_records(record_id)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS reservations (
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
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS ev_charging_sessions (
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
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS notifications (
      notification_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      notification_message VARCHAR(500) NOT NULL,
      notification_type ENUM('INFO', 'WARNING', 'CRITICAL', 'ALERT') NOT NULL DEFAULT 'INFO',
      created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
      notification_status ENUM('UNREAD', 'READ') NOT NULL DEFAULT 'UNREAD',
      dedup_key VARCHAR(128) NULL,
      INDEX idx_notif_status_time (notification_status, created_at),
      INDEX idx_notif_dedup (dedup_key, created_at)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS audit_logs (
      log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      employee_id BIGINT NULL,
      actor_username VARCHAR(64) NOT NULL,
      action VARCHAR(80) NOT NULL,
      description VARCHAR(500) NOT NULL,
      created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
      INDEX idx_audit_time (created_at),
      CONSTRAINT fk_audit_employee FOREIGN KEY (employee_id) REFERENCES employees(employee_id) ON DELETE SET NULL ON UPDATE CASCADE
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS system_settings (
      setting_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      setting_name VARCHAR(80) NOT NULL,
      setting_value VARCHAR(255) NOT NULL,
      UNIQUE KEY uk_setting_name (setting_name)
    ) ENGINE=InnoDB`,
    `CREATE TABLE IF NOT EXISTS message_logs (
      log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
      vehicle_number VARCHAR(20) NOT NULL,
      mobile_number VARCHAR(20) NOT NULL,
      ticket_id VARCHAR(64) NOT NULL,
      greeting_message TEXT NOT NULL,
      qr_link VARCHAR(500) NOT NULL,
      delivery_channel VARCHAR(40) NOT NULL DEFAULT 'WHATSAPP_WEB',
      delivery_status VARCHAR(80) NOT NULL,
      sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
      INDEX idx_msg_vehicle_time (vehicle_number, sent_at)
    ) ENGINE=InnoDB`
  ];

  for (const sql of statements) {
    await p.query(sql);
  }

  // Upgrade pre-existing tables safely
  try {
    await p.query(
      "ALTER TABLE reservations MODIFY COLUMN reservation_status ENUM('PENDING_APPROVAL','CONFIRMED','ACTIVE','COMPLETED','CANCELLED','REJECTED','EXPIRED') NOT NULL DEFAULT 'CONFIRMED'"
    );
  } catch (_) {}

  // Default seed data (INSERT IGNORE so existing customizations are preserved)
  await p.query(
    `INSERT IGNORE INTO parking_rates (vehicle_type, block_minutes, first_hour_rate, additional_hour_rate) VALUES
     ('TWO_WHEELER', 60, 10.00, 5.00),
     ('CAR', 60, 30.00, 20.00),
     ('BUS', 60, 50.00, 30.00),
     ('OTHER', 60, 20.00, 10.00),
     ('ELECTRIC_VEHICLE', 60, 20.00, 10.00)`
  );

  await p.query(
    `INSERT IGNORE INTO system_settings (setting_name, setting_value) VALUES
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
     ('upi_vpa', 'smartparking@upi'),
     ('upi_payee_name', 'Smart City Parking')`
  );

  for (const [slotNum, slotType, isEv, isVip] of SEED_SLOTS) {
    await p.query(
      "INSERT IGNORE INTO parking_slots (slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot) VALUES (?, ?, 'AVAILABLE', ?, ?)",
      [slotNum, slotType, isEv, isVip]
    );
  }

  await p.query(
    "INSERT IGNORE INTO admins (username, password_hash, role, account_status) VALUES ('admin', ?, 'ADMIN', 'ACTIVE')",
    [hashPassword("admin123")]
  );
  await p.query(
    "INSERT IGNORE INTO employees (employee_name, username, password_hash, role, contact_number, account_status) VALUES ('System Operator', 'operator', ?, 'OPERATOR', '9876543210', 'ACTIVE')",
    [hashPassword("operator123")]
  );

  schemaInitialized = true;
  return p;
}

async function inTransaction(fn) {
  const p = await ensureSchema();
  const conn = await p.getConnection();
  try {
    await conn.beginTransaction();
    const res = await fn(conn);
    await conn.commit();
    return res;
  } catch (err) {
    try {
      await conn.rollback();
    } catch (_) {}
    throw err;
  } finally {
    conn.release();
  }
}

function hashPassword(rawPassword) {
  const salt = crypto.randomBytes(16);
  const iterations = 65536;
  const hash = crypto.pbkdf2Sync(String(rawPassword), salt, iterations, 32, "sha256");
  return `pbkdf2$${iterations}$${salt.toString("base64")}$${hash.toString("base64")}`;
}

function verifyPassword(rawPassword, storedHash) {
  if (!rawPassword || !storedHash) return false;
  const parts = String(storedHash).split("$");
  if (parts.length !== 4 || parts[0] !== "pbkdf2") return false;
  const iterations = Number(parts[1]);
  if (!Number.isFinite(iterations) || iterations <= 0) return false;
  try {
    const salt = Buffer.from(parts[2], "base64");
    const expected = Buffer.from(parts[3], "base64");
    const actual = crypto.pbkdf2Sync(String(rawPassword), salt, iterations, expected.length, "sha256");
    return expected.length === actual.length && crypto.timingSafeEqual(expected, actual);
  } catch (_) {
    return false;
  }
}

function getSigningSecret() {
  if (process.env.AUTH_SECRET && process.env.AUTH_SECRET.trim()) {
    return process.env.AUTH_SECRET.trim();
  }
  const cfg = getDbConfigSummary();
  return crypto.createHash("sha256").update(`splms:${cfg.url}:${cfg.host}:${cfg.user}:${cfg.password}`).digest("hex");
}

function createToken(user) {
  const payload = {
    username: user.username,
    displayName: user.displayName,
    role: user.role,
    employeeId: user.employeeId || null,
    exp: Date.now() + 12 * 3600 * 1000
  };
  const body = Buffer.from(JSON.stringify(payload), "utf8").toString("base64url");
  const sig = crypto.createHmac("sha256", getSigningSecret()).update(body).digest("base64url");
  return `${body}.${sig}`;
}

function verifyToken(req) {
  const auth = req.headers.authorization || "";
  const m = /^Bearer\s+(.+)$/i.exec(auth.trim());
  if (!m) return null;
  const parts = m[1].split(".");
  if (parts.length !== 2) return null;
  const [body, sig] = parts;
  const expectedSig = crypto.createHmac("sha256", getSigningSecret()).update(body).digest("base64url");
  try {
    const b1 = Buffer.from(sig);
    const b2 = Buffer.from(expectedSig);
    if (b1.length !== b2.length || !crypto.timingSafeEqual(b1, b2)) return null;
    const payload = JSON.parse(Buffer.from(body, "base64url").toString("utf8"));
    if (!payload.exp || Date.now() > payload.exp) return null;
    return payload;
  } catch (_) {
    return null;
  }
}

function toIstSqlDateTime(input) {
  const d = input ? new Date(input) : new Date();
  if (Number.isNaN(d.getTime())) throw new Error("Invalid timestamp");
  const ist = new Date(d.getTime() + 330 * 60000);
  return ist.toISOString().slice(0, 19).replace("T", " ");
}

function computeParkingFee(mins, blockMins, firstRate, extraRate) {
  const m = Math.max(0, Math.round(Number(mins) || 0));
  const b = Math.max(1, Math.round(Number(blockMins) || 60));
  let totalPaise = Math.round((Number(firstRate) || 0) * 100);
  if (m > b) {
    const blocks = Math.ceil((m - b) / b);
    totalPaise += blocks * Math.round((Number(extraRate) || 0) * 100);
  }
  return Number((totalPaise / 100).toFixed(2));
}

function sendJson(res, statusCode, body) {
  res.statusCode = statusCode;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  res.end(JSON.stringify(body));
}

async function readBody(req) {
  if (req.body && typeof req.body === "object") return req.body;
  return await new Promise((resolve, reject) => {
    let raw = "";
    req.on("data", (chunk) => {
      raw += chunk;
      if (raw.length > 1e6) reject(new Error("Payload too large"));
    });
    req.on("end", () => {
      try {
        resolve(raw ? JSON.parse(raw) : {});
      } catch (e) {
        reject(new Error("Invalid JSON body"));
      }
    });
    req.on("error", reject);
  });
}

module.exports = {
  CATEGORY_SLOTS,
  getDbConfigSummary,
  isDbConfigured,
  getPool,
  ensureSchema,
  inTransaction,
  hashPassword,
  verifyPassword,
  createToken,
  verifyToken,
  toIstSqlDateTime,
  computeParkingFee,
  sendJson,
  readBody
};

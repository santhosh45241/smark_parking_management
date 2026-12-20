const {
  CATEGORY_SLOTS,
  isDbConfigured,
  ensureSchema,
  inTransaction,
  hashPassword,
  verifyToken,
  toIstSqlDateTime,
  computeParkingFee,
  sendJson,
  readBody
} = require("./_lib/db");

async function loadPortalSnapshot(pool) {
  const [slotRows] = await pool.query(
    "SELECT slot_id, slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot FROM parking_slots ORDER BY slot_id ASC"
  );
  const [rateRows] = await pool.query(
    "SELECT vehicle_type, block_minutes, first_hour_rate, additional_hour_rate FROM parking_rates"
  );
  const [settingRows] = await pool.query("SELECT setting_name, setting_value FROM system_settings");
  const [recordRows] = await pool.query(
    `SELECT pr.record_id, pr.ticket_id, pr.entry_time, pr.exit_time, pr.parking_duration,
            pr.rate_block_minutes, pr.applied_first_rate, pr.applied_additional_rate,
            pr.parking_fee, pr.record_status, pr.lost_ticket, pr.lost_ticket_fee,
            v.vehicle_number, v.vehicle_type, v.owner_name, v.contact_number,
            ps.slot_number,
            p.receipt_number, p.payment_method, p.payment_status, p.amount AS paid_amount
     FROM parking_records pr
     JOIN vehicles v ON pr.vehicle_id = v.vehicle_id
     JOIN parking_slots ps ON pr.slot_id = ps.slot_id
     LEFT JOIN payments p ON pr.record_id = p.record_id AND p.payment_id = (
       SELECT MAX(p2.payment_id) FROM payments p2 WHERE p2.record_id = pr.record_id
     )
     ORDER BY pr.record_id DESC LIMIT 300`
  );
  const [resRows] = await pool.query(
    `SELECT r.reservation_id, r.reservation_start, r.reservation_end, r.reservation_status,
            v.vehicle_number, v.vehicle_type, v.owner_name, v.contact_number, ps.slot_number
     FROM reservations r
     JOIN vehicles v ON r.vehicle_id = v.vehicle_id
     JOIN parking_slots ps ON r.slot_id = ps.slot_id
     ORDER BY r.reservation_id DESC LIMIT 200`
  );
  const [evRows] = await pool.query(
    `SELECT ev.session_id, ev.charging_start, ev.charging_end, ev.charging_status, ev.energy_kwh, ev.charging_fee,
            v.vehicle_number, v.owner_name, ps.slot_number
     FROM ev_charging_sessions ev
     JOIN vehicles v ON ev.vehicle_id = v.vehicle_id
     JOIN parking_slots ps ON ev.slot_id = ps.slot_id
     ORDER BY ev.session_id DESC LIMIT 100`
  );
  const [notifRows] = await pool.query(
    "SELECT notification_id, notification_message, notification_type, notification_status, created_at FROM notifications ORDER BY notification_id DESC LIMIT 60"
  );
  const [empRows] = await pool.query(
    "SELECT employee_id, employee_name, username, role, contact_number, account_status FROM employees ORDER BY employee_id ASC"
  );
  const [auditRows] = await pool.query(
    "SELECT log_id, actor_username, action, description, created_at FROM audit_logs ORDER BY log_id DESC LIMIT 150"
  );
  const [waRows] = await pool.query(
    "SELECT log_id, vehicle_number, mobile_number, ticket_id, greeting_message, qr_link, delivery_channel, delivery_status, sent_at FROM message_logs ORDER BY log_id DESC LIMIT 100"
  );
  const [payRows] = await pool.query(
    `SELECT p.payment_id, p.record_id, p.receipt_number, p.amount, p.payment_method, p.payment_status, p.payment_time,
            pr.parking_duration, v.vehicle_number, ps.slot_number
     FROM payments p
     JOIN parking_records pr ON p.record_id = pr.record_id
     JOIN vehicles v ON pr.vehicle_id = v.vehicle_id
     JOIN parking_slots ps ON pr.slot_id = ps.slot_id
     ORDER BY p.payment_id DESC LIMIT 200`
  );

  const rates = {
    TWO_WHEELER: { mins: 60, first: 10, extra: 5 },
    CAR: { mins: 60, first: 30, extra: 20 },
    BUS: { mins: 60, first: 50, extra: 30 },
    OTHER: { mins: 60, first: 20, extra: 10 },
    ELECTRIC_VEHICLE: { mins: 60, first: 20, extra: 10 }
  };
  for (const r of rateRows) {
    rates[r.vehicle_type] = {
      mins: Number(r.block_minutes),
      first: Number(r.first_hour_rate),
      extra: Number(r.additional_hour_rate)
    };
  }

  const sMap = {};
  for (const s of settingRows) sMap[s.setting_name] = s.setting_value;

  return {
    slots: slotRows.map((s) => ({
      id: s.slot_number,
      slotDbId: s.slot_id,
      type: s.slot_type,
      status: s.slot_status,
      ev: Boolean(s.is_ev_slot),
      vip: Boolean(s.is_vip_slot)
    })),
    rates,
    settings: {
      upiVpa: sMap.upi_vpa || "smartparking@upi",
      upiPayee: sMap.upi_payee_name || "Smart City Parking",
      qrPortalUrl: sMap.qr_portal_base_url || "https://smark-parking-management.vercel.app/ticket",
      evHourlyRate: Number(sMap.ev_charging_hourly_rate || 40),
      lostTicketFee: Number(sMap.lost_ticket_fee || 100),
      occupancyThreshold: Number(sMap.occupancy_alert_threshold || 80),
      graceMinutes: Number(sMap.reservation_grace_minutes || 30),
      maxHours: Number(sMap.max_parking_hours || 24)
    },
    records: recordRows.map((r) => ({
      id: r.record_id,
      ticketId: r.ticket_id,
      vehicleNumber: r.vehicle_number,
      vehicleType: r.vehicle_type,
      ownerName: r.owner_name,
      contactNumber: r.contact_number,
      slotId: r.slot_number,
      entryTime: r.entry_time,
      exitTime: r.exit_time,
      durationMinutes: Number(r.parking_duration || 0),
      rateBlockMinutes: Number(r.rate_block_minutes || 60),
      firstRate: r.applied_first_rate != null ? Number(r.applied_first_rate) : rates[r.vehicle_type].first,
      extraRate: r.applied_additional_rate != null ? Number(r.applied_additional_rate) : rates[r.vehicle_type].extra,
      fee: Number(r.paid_amount != null ? r.paid_amount : (r.parking_fee || 0)),
      lostFee: Number(r.lost_ticket_fee || 0),
      status: r.record_status,
      receiptNumber: r.receipt_number || null,
      paymentMethod: r.payment_method || null,
      paymentStatus: r.payment_status || null,
      lostTicket: Boolean(r.lost_ticket)
    })),
    payments: payRows.map((p) => ({
      id: p.payment_id,
      receiptNo: p.receipt_number,
      recordId: p.record_id,
      vehicleNumber: p.vehicle_number,
      slotId: p.slot_number,
      amount: Number(p.amount || 0),
      method: p.payment_method,
      status: p.payment_status,
      time: p.payment_time,
      durationMinutes: Number(p.parking_duration || 0)
    })),
    reservations: resRows.map((r) => ({
      id: r.reservation_id,
      resCode: `RES-${r.reservation_id}`,
      vehicleNumber: r.vehicle_number,
      vehicleType: r.vehicle_type,
      ownerName: r.owner_name,
      contactNumber: r.contact_number,
      slotId: r.slot_number,
      start: r.reservation_start,
      end: r.reservation_end,
      status: r.reservation_status
    })),
    evSessions: evRows.map((e) => ({
      id: e.session_id,
      vehicleNumber: e.vehicle_number,
      ownerName: e.owner_name,
      slotId: e.slot_number,
      start: e.charging_start,
      end: e.charging_end,
      status: e.charging_status,
      kwh: Number(e.energy_kwh || 0),
      fee: Number(e.charging_fee || 0)
    })),
    notifications: notifRows.map((n) => ({
      id: n.notification_id,
      message: n.notification_message,
      type: n.notification_type,
      read: n.notification_status === "READ",
      time: n.created_at
    })),
    employees: empRows.map((e) => ({
      id: e.employee_id,
      name: e.employee_name,
      username: e.username,
      role: e.role,
      contact: e.contact_number,
      status: e.account_status
    })),
    auditLogs: auditRows.map((a) => ({
      id: a.log_id,
      actor: a.actor_username,
      action: a.action,
      description: a.description,
      time: a.created_at
    })),
    messages: waRows.map((w) => ({
      id: w.log_id,
      vehicleNumber: w.vehicle_number,
      mobile: w.mobile_number,
      ticketId: w.ticket_id,
      greetingMessage: w.greeting_message,
      channel: w.delivery_channel || "WHATSAPP_WEB",
      link: w.qr_link,
      status: w.delivery_status,
      time: w.sent_at
    }))
  };
}

async function upsertVehicle(conn, vehicleNumber, vehicleType, ownerName, contactNumber) {
  const [rows] = await conn.query("SELECT vehicle_id FROM vehicles WHERE vehicle_number = ? LIMIT 1", [vehicleNumber]);
  if (rows.length) {
    await conn.query(
      "UPDATE vehicles SET vehicle_type = ?, owner_name = ?, contact_number = ? WHERE vehicle_id = ?",
      [vehicleType, ownerName, contactNumber, rows[0].vehicle_id]
    );
    return rows[0].vehicle_id;
  }
  const [ins] = await conn.query(
    "INSERT INTO vehicles (vehicle_number, vehicle_type, owner_name, contact_number) VALUES (?, ?, ?, ?)",
    [vehicleNumber, vehicleType, ownerName, contactNumber]
  );
  return ins.insertId;
}

async function evaluateOccupancyAlert(conn) {
  const [counts] = await conn.query(
    `SELECT SUM(CASE WHEN slot_status <> 'DISABLED' THEN 1 ELSE 0 END) AS cap,
            SUM(CASE WHEN slot_status = 'OCCUPIED' THEN 1 ELSE 0 END) AS occ
     FROM parking_slots`
  );
  const cap = Number(counts[0].cap || 0);
  const occ = Number(counts[0].occ || 0);
  if (cap <= 0) return;
  const pct = (occ * 100) / cap;
  if (occ === cap) {
    await conn.query(
      "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES ('Parking lot is 100% FULL! No available slots.', 'CRITICAL', 'UNREAD')"
    );
  } else if (pct >= 80) {
    await conn.query(
      "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES (?, 'WARNING', 'UNREAD')",
      [`High occupancy alert: ${pct.toFixed(1)}% occupied.`]
    );
  }
}

function requireAdmin(user) {
  if (!user || user.role !== "ADMIN") {
    const err = new Error("Administrator privileges required.");
    err.statusCode = 403;
    throw err;
  }
}

module.exports = async function handler(req, res) {
  if (!isDbConfigured()) {
    return sendJson(res, 503, { error: "Cloud MySQL is not configured." });
  }
  const user = verifyToken(req);
  if (!user) {
    return sendJson(res, 401, { error: "Session expired or unauthorized. Please log in again." });
  }

  try {
    const pool = await ensureSchema();

    if (req.method === "GET") {
      const snapshot = await loadPortalSnapshot(pool);
      return sendJson(res, 200, snapshot);
    }

    if (req.method !== "POST") {
      return sendJson(res, 405, { error: "Method not allowed" });
    }

    const body = await readBody(req);
    const { action, payload = {} } = body;
    let actionResult = {};

    await inTransaction(async (conn) => {
      if (action === "entry") {
        const veh = String(payload.vehicleNumber || "").trim().replace(/[\s-]+/g, "").toUpperCase();
        const vt = String(payload.vehicleType || "CAR");
        const owner = String(payload.ownerName || "").trim();
        const phone = String(payload.contactNumber || "").trim().replace(/[\s-]+/g, "");
        if (!/^[A-Z0-9]{5,14}$/.test(veh) || !/[A-Z].*[A-Z]/.test(veh) || !/[0-9].*[0-9]/.test(veh)) {
          throw new Error("Invalid vehicle registration number (e.g. TN01AB1234).");
        }
        if (owner.length < 2) throw new Error("Owner name is required.");
        if (!/^\+?[0-9]{10,12}$/.test(phone)) throw new Error("Enter a valid 10-12 digit contact number.");

        const [dup] = await conn.query(
          `SELECT pr.record_id FROM parking_records pr
           JOIN vehicles v ON pr.vehicle_id = v.vehicle_id
           WHERE v.vehicle_number = ? AND pr.record_status = 'ACTIVE' LIMIT 1`,
          [veh]
        );
        if (dup.length) throw new Error(`Vehicle ${veh} is already actively parked!`);

        const compat = CATEGORY_SLOTS[vt];
        if (!compat) throw new Error("Invalid vehicle type.");
        let slotRow = null;
        if (!payload.slotMode || payload.slotMode === "AUTO") {
          const ph = compat.map(() => "?").join(",");
          const [avail] = await conn.query(
            `SELECT * FROM parking_slots WHERE slot_status = 'AVAILABLE' AND slot_type IN (${ph}) ORDER BY slot_id ASC LIMIT 1`,
            compat
          );
          if (!avail.length) throw new Error("No compatible slots currently available!");
          slotRow = avail[0];
        } else {
          const [sRows] = await conn.query("SELECT * FROM parking_slots WHERE slot_number = ? LIMIT 1", [payload.slotMode]);
          if (!sRows.length || sRows[0].slot_status !== "AVAILABLE") {
            throw new Error(`Slot ${payload.slotMode} is no longer available.`);
          }
          slotRow = sRows[0];
        }

        const vehicleId = await upsertVehicle(conn, veh, vt, owner, phone);
        const ticketId = payload.ticketId || `TKT-${Date.now().toString().slice(-8)}-${Math.random().toString(36).slice(2, 6).toUpperCase()}`;
        const entrySql = toIstSqlDateTime(payload.entryTime);
        const blockMins = Math.max(1, Number(payload.rateBlockMinutes) || 60);
        const firstRate = Number(payload.firstRate || 0);
        const extraRate = Number(payload.extraRate || 0);

        const [insRec] = await conn.query(
          `INSERT INTO parking_records
           (vehicle_id, slot_id, ticket_id, entry_time, rate_block_minutes, applied_first_rate, applied_additional_rate, record_status)
           VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE')`,
          [vehicleId, slotRow.slot_id, ticketId, entrySql, blockMins, firstRate, extraRate]
        );
        if (vt === "ELECTRIC_VEHICLE" && slotRow.is_ev_slot) {
          await conn.query(
            "INSERT INTO ev_charging_sessions (vehicle_id, slot_id, charging_start, charging_status) VALUES (?, ?, ?, 'CHARGING')",
            [vehicleId, slotRow.slot_id, entrySql]
          );
        }
        await conn.query("UPDATE parking_slots SET slot_status = 'OCCUPIED' WHERE slot_id = ?", [slotRow.slot_id]);
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'VEHICLE_ENTRY', ?)",
          [user.employeeId, user.username, `Vehicle ${veh} assigned to ${slotRow.slot_number} (${ticketId})`]
        );
        await evaluateOccupancyAlert(conn);
        actionResult = { recordId: insRec.insertId, ticketId, slotId: slotRow.slot_number };
      } else if (action === "exit") {
        const [rows] = await conn.query(
          `SELECT pr.*, ps.slot_number, v.vehicle_number FROM parking_records pr
           JOIN parking_slots ps ON pr.slot_id = ps.slot_id
           JOIN vehicles v ON pr.vehicle_id = v.vehicle_id
           WHERE pr.record_id = ? AND pr.record_status = 'ACTIVE' LIMIT 1`,
          [Number(payload.recordId)]
        );
        if (!rows.length) throw new Error("Active parking record not found.");
        const rec = rows[0];
        const entryMs = new Date(rec.entry_time).getTime();
        const exitDate = payload.exitTime ? new Date(payload.exitTime) : new Date();
        const mins = Math.max(1, Math.round((exitDate.getTime() - entryMs) / 60000));
        const baseFee = computeParkingFee(mins, rec.rate_block_minutes, rec.applied_first_rate, rec.applied_additional_rate);
        let evFee = 0;
        const [evRows] = await conn.query(
          "SELECT session_id FROM ev_charging_sessions WHERE vehicle_id = ? AND charging_status = 'CHARGING'",
          [rec.vehicle_id]
        );
        if (evRows.length) {
          const [evRateRow] = await conn.query(
            "SELECT setting_value FROM system_settings WHERE setting_name = 'ev_charging_hourly_rate' LIMIT 1"
          );
          const evHourly = Number(evRateRow[0]?.setting_value || 40);
          evFee = Math.max(1, Math.ceil(mins / 60)) * evHourly;
        }
        const lostFee = payload.lostTicket ? Number(payload.lostTicketFee || 100) : Number(rec.lost_ticket_fee || 0);
        const total = Number((baseFee + evFee + lostFee).toFixed(2));
        const method = payload.paymentMethod || "UPI";
        const receiptNumber = `RCP-${Date.now().toString().slice(-8)}`;
        const txRef = `TXN-${Date.now().toString().slice(-6)}`;

        if (payload.simulateFailure) {
          await conn.query(
            `INSERT INTO payments (record_id, receipt_number, amount, payment_method, payment_status, transaction_ref)
             VALUES (?, ?, ?, ?, 'FAILED', ?)`,
            [rec.record_id, receiptNumber, total, method, txRef]
          );
          await conn.query(
            "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES (?, 'ALERT', 'UNREAD')",
            [`Payment failure on ${rec.ticket_id} (${method}): slot ${rec.slot_number} remains occupied.`]
          );
          actionResult = { paid: false, amount: total, receiptNumber };
          return;
        }

        const exitSql = toIstSqlDateTime(exitDate);
        if (evRows.length) {
          const kwh = Number(((mins / 60) * 7.2).toFixed(2));
          await conn.query(
            "UPDATE ev_charging_sessions SET charging_end = ?, charging_status = 'COMPLETED', energy_kwh = ?, charging_fee = ? WHERE vehicle_id = ? AND charging_status = 'CHARGING'",
            [exitSql, kwh, evFee, rec.vehicle_id]
          );
        }
        await conn.query(
          `UPDATE parking_records
           SET exit_time = ?, parking_duration = ?, parking_fee = ?, record_status = 'COMPLETED',
               lost_ticket = ?, lost_ticket_fee = ?
           WHERE record_id = ?`,
          [exitSql, mins, total, payload.lostTicket || rec.lost_ticket ? 1 : 0, lostFee, rec.record_id]
        );
        await conn.query(
          `INSERT INTO payments (record_id, receipt_number, amount, payment_method, payment_status, transaction_ref)
           VALUES (?, ?, ?, ?, 'SUCCESS', ?)`,
          [rec.record_id, receiptNumber, total, method, txRef]
        );

        const [resCheck] = await conn.query(
          "SELECT COUNT(*) AS cnt FROM reservations WHERE slot_id = ? AND reservation_status = 'CONFIRMED'",
          [rec.slot_id]
        );
        const nextSlotStatus = Number(resCheck[0].cnt) > 0 ? "RESERVED" : "AVAILABLE";
        await conn.query("UPDATE parking_slots SET slot_status = ? WHERE slot_id = ?", [nextSlotStatus, rec.slot_id]);
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'VEHICLE_EXIT', ?)",
          [user.employeeId, user.username, `Completed exit for ${rec.vehicle_number} (${receiptNumber}, INR ${total.toFixed(2)})`]
        );
        actionResult = { paid: true, amount: total, receiptNumber, slotStatus: nextSlotStatus };
      } else if (action === "slotStatus") {
        requireAdmin(user);
        const [sRows] = await conn.query("SELECT * FROM parking_slots WHERE slot_number = ? LIMIT 1", [payload.slotId]);
        if (!sRows.length) throw new Error("Slot not found.");
        if (sRows[0].slot_status === "OCCUPIED") throw new Error("Cannot toggle an occupied slot.");
        const next = sRows[0].slot_status === "DISABLED" ? "AVAILABLE" : "DISABLED";
        await conn.query("UPDATE parking_slots SET slot_status = ? WHERE slot_id = ?", [next, sRows[0].slot_id]);
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'SLOT_STATUS', ?)",
          [user.employeeId, user.username, `Changed ${payload.slotId} to ${next}`]
        );
      } else if (action === "addSlot") {
        requireAdmin(user);
        const slotNum = String(payload.slotId || "").trim().toUpperCase();
        const slotType = String(payload.slotType || "CAR");
        if (!slotNum) throw new Error("Slot number is required.");
        await conn.query(
          "INSERT INTO parking_slots (slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot) VALUES (?, ?, 'AVAILABLE', ?, ?)",
          [slotNum, slotType, slotType === "EV" ? 1 : 0, slotType === "VIP" ? 1 : 0]
        );
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'SLOT_CREATE', ?)",
          [user.employeeId, user.username, `Added slot ${slotNum} (${slotType})`]
        );
      } else if (action === "resCreate") {
        const veh = String(payload.vehicleNumber || "").trim().replace(/[\s-]+/g, "").toUpperCase();
        const vt = String(payload.vehicleType || "CAR");
        const owner = String(payload.ownerName || "").trim();
        const phone = String(payload.contactNumber || "9876543210").trim();
        const [sRows] = await conn.query("SELECT * FROM parking_slots WHERE slot_number = ? LIMIT 1", [payload.slotId]);
        if (!sRows.length) throw new Error("Slot not found.");
        const slotRow = sRows[0];
        const startSql = toIstSqlDateTime(payload.start);
        const endSql = toIstSqlDateTime(payload.end);
        const [overlaps] = await conn.query(
          `SELECT COUNT(*) AS cnt FROM reservations
           WHERE slot_id = ? AND reservation_status IN ('CONFIRMED', 'ACTIVE')
             AND reservation_start < ? AND reservation_end > ?`,
          [slotRow.slot_id, endSql, startSql]
        );
        if (Number(overlaps[0].cnt) > 0) throw new Error("Slot already has an overlapping reservation.");

        const pendingOnly = user.role !== "ADMIN" || Boolean(payload.pendingOnly);
        const status = pendingOnly ? "PENDING_APPROVAL" : "CONFIRMED";
        const vehicleId = await upsertVehicle(conn, veh, vt, owner, phone);
        const [insRes] = await conn.query(
          `INSERT INTO reservations (vehicle_id, slot_id, reservation_start, reservation_end, reservation_status)
           VALUES (?, ?, ?, ?, ?)`,
          [vehicleId, slotRow.slot_id, startSql, endSql, status]
        );
        const resCode = `RES-${insRes.insertId}`;
        if (!pendingOnly && slotRow.slot_status === "AVAILABLE") {
          await conn.query("UPDATE parking_slots SET slot_status = 'RESERVED' WHERE slot_id = ?", [slotRow.slot_id]);
        }
        if (pendingOnly) {
          await conn.query(
            "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES (?, 'WARNING', 'UNREAD')",
            [`Reservation request ${resCode} (${veh} -> ${slotRow.slot_number}) submitted for Admin approval.`]
          );
        }
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, ?, ?)",
          [user.employeeId, user.username, pendingOnly ? "RESERVATION_REQUEST" : "RESERVATION_CREATE", `${status} ${resCode} for ${veh}`]
        );
        actionResult = { reservationId: insRes.insertId, resCode, status };
      } else if (action === "resApprove") {
        requireAdmin(user);
        const resId = Number(payload.reservationId);
        const [rows] = await conn.query(
          `SELECT r.*, ps.slot_number, ps.slot_status, v.vehicle_number FROM reservations r
           JOIN parking_slots ps ON r.slot_id = ps.slot_id
           JOIN vehicles v ON r.vehicle_id = v.vehicle_id
           WHERE r.reservation_id = ? LIMIT 1`,
          [resId]
        );
        if (!rows.length) throw new Error("Reservation not found.");
        const r = rows[0];
        if (r.reservation_status !== "PENDING_APPROVAL") throw new Error("Reservation is not pending approval.");
        if (r.slot_status === "DISABLED") throw new Error(`Slot ${r.slot_number} is disabled.`);

        const [overlaps] = await conn.query(
          `SELECT COUNT(*) AS cnt FROM reservations
           WHERE slot_id = ? AND reservation_id <> ? AND reservation_status IN ('CONFIRMED', 'ACTIVE')
             AND reservation_start < ? AND reservation_end > ?`,
          [r.slot_id, resId, toIstSqlDateTime(r.reservation_end), toIstSqlDateTime(r.reservation_start)]
        );
        if (Number(overlaps[0].cnt) > 0) throw new Error(`Slot ${r.slot_number} already has an overlapping confirmed booking.`);

        await conn.query("UPDATE reservations SET reservation_status = 'CONFIRMED' WHERE reservation_id = ?", [resId]);
        if (r.slot_status === "AVAILABLE") {
          await conn.query("UPDATE parking_slots SET slot_status = 'RESERVED' WHERE slot_id = ?", [r.slot_id]);
        }
        await conn.query(
          "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES (?, 'INFO', 'UNREAD')",
          [`Reservation RES-${resId} (${r.vehicle_number} -> ${r.slot_number}) APPROVED by Admin.`]
        );
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'RESERVATION_APPROVE', ?)",
          [user.employeeId, user.username, `Approved reservation RES-${resId} (${r.vehicle_number} -> ${r.slot_number})`]
        );
      } else if (action === "resReject") {
        requireAdmin(user);
        const resId = Number(payload.reservationId);
        const [rows] = await conn.query(
          `SELECT r.*, v.vehicle_number FROM reservations r JOIN vehicles v ON r.vehicle_id = v.vehicle_id WHERE r.reservation_id = ? LIMIT 1`,
          [resId]
        );
        if (!rows.length) throw new Error("Reservation not found.");
        if (rows[0].reservation_status !== "PENDING_APPROVAL") throw new Error("Only pending requests can be rejected.");
        await conn.query("UPDATE reservations SET reservation_status = 'REJECTED' WHERE reservation_id = ?", [resId]);
        await conn.query(
          "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES (?, 'WARNING', 'UNREAD')",
          [`Reservation RES-${resId} (${rows[0].vehicle_number}) REJECTED by Admin.`]
        );
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'RESERVATION_REJECT', ?)",
          [user.employeeId, user.username, `Rejected reservation RES-${resId} (${rows[0].vehicle_number})`]
        );
      } else if (action === "resCancel") {
        const resId = Number(payload.reservationId);
        const [rows] = await conn.query("SELECT * FROM reservations WHERE reservation_id = ? LIMIT 1", [resId]);
        if (!rows.length) throw new Error("Reservation not found.");
        const r = rows[0];
        await conn.query("UPDATE reservations SET reservation_status = 'CANCELLED' WHERE reservation_id = ?", [resId]);
        const [others] = await conn.query(
          "SELECT COUNT(*) AS cnt FROM reservations WHERE slot_id = ? AND reservation_id <> ? AND reservation_status = 'CONFIRMED'",
          [r.slot_id, resId]
        );
        if (Number(others[0].cnt) === 0) {
          await conn.query("UPDATE parking_slots SET slot_status = 'AVAILABLE' WHERE slot_id = ? AND slot_status = 'RESERVED'", [r.slot_id]);
        }
      } else if (action === "resCheckin") {
        const resId = Number(payload.reservationId);
        const [rows] = await conn.query(
          `SELECT r.*, ps.slot_number, v.vehicle_number, v.vehicle_type, v.owner_name, v.contact_number
           FROM reservations r
           JOIN parking_slots ps ON r.slot_id = ps.slot_id
           JOIN vehicles v ON r.vehicle_id = v.vehicle_id
           WHERE r.reservation_id = ? LIMIT 1`,
          [resId]
        );
        if (!rows.length || rows[0].reservation_status !== "CONFIRMED") {
          throw new Error("Only CONFIRMED reservations can be checked in.");
        }
        const r = rows[0];
        const [rateRows] = await conn.query("SELECT * FROM parking_rates WHERE vehicle_type = ? LIMIT 1", [r.vehicle_type]);
        const rate = rateRows[0] || { block_minutes: 60, first_hour_rate: 30, additional_hour_rate: 20 };
        const ticketId = `TKT-${Date.now().toString().slice(-8)}-${Math.random().toString(36).slice(2, 6).toUpperCase()}`;

        await conn.query("UPDATE reservations SET reservation_status = 'ACTIVE' WHERE reservation_id = ?", [resId]);
        await conn.query("UPDATE parking_slots SET slot_status = 'OCCUPIED' WHERE slot_id = ?", [r.slot_id]);
        await conn.query(
          `INSERT INTO parking_records (vehicle_id, slot_id, ticket_id, entry_time, rate_block_minutes, applied_first_rate, applied_additional_rate, record_status)
           VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE')`,
          [r.vehicle_id, r.slot_id, ticketId, toIstSqlDateTime(), rate.block_minutes, rate.first_hour_rate, rate.additional_hour_rate]
        );
      } else if (action === "evStart") {
        const veh = String(payload.vehicleNumber || "").trim().toUpperCase();
        const owner = String(payload.ownerName || "").trim();
        const [sRows] = await conn.query("SELECT * FROM parking_slots WHERE slot_number = ? LIMIT 1", [payload.slotId]);
        if (!sRows.length || sRows[0].slot_status === "DISABLED") throw new Error("Selected EV slot unavailable.");
        const vehicleId = await upsertVehicle(conn, veh, "ELECTRIC_VEHICLE", owner, "9876543210");
        await conn.query(
          "INSERT INTO ev_charging_sessions (vehicle_id, slot_id, charging_start, charging_status) VALUES (?, ?, ?, 'CHARGING')",
          [vehicleId, sRows[0].slot_id, toIstSqlDateTime()]
        );
      } else if (action === "evStop") {
        const sid = Number(payload.sessionId);
        const [rows] = await conn.query("SELECT * FROM ev_charging_sessions WHERE session_id = ? LIMIT 1", [sid]);
        if (!rows.length) throw new Error("EV session not found.");
        const [sSet] = await conn.query("SELECT setting_value FROM system_settings WHERE setting_name = 'ev_charging_hourly_rate' LIMIT 1");
        const evRate = Number(sSet[0]?.setting_value || 40);
        const mins = Math.max(15, Math.round((Date.now() - new Date(rows[0].charging_start).getTime()) / 60000));
        const hours = mins / 60;
        const kwh = Number((hours * 7.2).toFixed(2));
        const fee = Number((Math.max(1, hours) * evRate).toFixed(2));
        await conn.query(
          "UPDATE ev_charging_sessions SET charging_end = ?, charging_status = 'COMPLETED', energy_kwh = ?, charging_fee = ? WHERE session_id = ?",
          [toIstSqlDateTime(), kwh, fee, sid]
        );
      } else if (action === "notifReadAll") {
        await conn.query("UPDATE notifications SET notification_status = 'READ' WHERE notification_status = 'UNREAD'");
      } else if (action === "saveEmployee") {
        requireAdmin(user);
        const uname = String(payload.username || "").trim();
        const name = String(payload.name || "").trim();
        const role = payload.role === "ADMIN" ? "ADMIN" : "OPERATOR";
        const contact = String(payload.contact || "").trim();
        const pwd = String(payload.password || "");
        if (!uname || !name || !contact) throw new Error("Name, username, and contact are required.");

        const [exist] = await conn.query("SELECT employee_id FROM employees WHERE username = ? LIMIT 1", [uname]);
        if (exist.length) {
          if (pwd) {
            await conn.query(
              "UPDATE employees SET employee_name = ?, role = ?, contact_number = ?, password_hash = ? WHERE employee_id = ?",
              [name, role, contact, hashPassword(pwd), exist[0].employee_id]
            );
          } else {
            await conn.query(
              "UPDATE employees SET employee_name = ?, role = ?, contact_number = ? WHERE employee_id = ?",
              [name, role, contact, exist[0].employee_id]
            );
          }
          await conn.query(
            "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'EMP_UPDATE', ?)",
            [user.employeeId, user.username, `Updated employee ${uname}`]
          );
        } else {
          if (!pwd || pwd.length < 4) throw new Error("Password (min 4 chars) is required for a new employee.");
          await conn.query(
            "INSERT INTO employees (employee_name, username, password_hash, role, contact_number, account_status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
            [name, uname, hashPassword(pwd), role, contact]
          );
          await conn.query(
            "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'EMP_CREATE', ?)",
            [user.employeeId, user.username, `Created employee ${uname} (${role})`]
          );
        }
      } else if (action === "toggleEmployee") {
        requireAdmin(user);
        const eid = Number(payload.employeeId);
        const [rows] = await conn.query("SELECT * FROM employees WHERE employee_id = ? LIMIT 1", [eid]);
        if (!rows.length) throw new Error("Employee not found.");
        const next = rows[0].account_status === "ACTIVE" ? "INACTIVE" : "ACTIVE";
        await conn.query("UPDATE employees SET account_status = ? WHERE employee_id = ?", [next, eid]);
      } else if (action === "saveSettings") {
        requireAdmin(user);
        const s = payload.settings || {};
        const pairs = [
          ["upi_vpa", String(s.upiVpa || "smartparking@upi")],
          ["upi_payee_name", String(s.upiPayee || "Smart City Parking")],
          ["qr_portal_base_url", String(s.qrPortalUrl || "https://smark-parking-management.vercel.app/ticket")],
          ["ev_charging_hourly_rate", String(Number(s.evHourlyRate || 40))],
          ["lost_ticket_fee", String(Number(s.lostTicketFee || 100))]
        ];
        for (const [k, v] of pairs) {
          await conn.query(
            "INSERT INTO system_settings (setting_name, setting_value) VALUES (?, ?) ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value)",
            [k, v]
          );
        }
        const rates = payload.rates || {};
        for (const [vt, r] of Object.entries(rates)) {
          await conn.query(
            `INSERT INTO parking_rates (vehicle_type, block_minutes, first_hour_rate, additional_hour_rate)
             VALUES (?, ?, ?, ?)
             ON DUPLICATE KEY UPDATE block_minutes = VALUES(block_minutes), first_hour_rate = VALUES(first_hour_rate), additional_hour_rate = VALUES(additional_hour_rate)`,
            [vt, Math.max(1, Number(r.mins) || 60), Number(r.first || 0), Number(r.extra || 0)]
          );
        }
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'SETTINGS_UPDATE', 'Updated settings & parking tariffs via Web Portal')",
          [user.employeeId, user.username]
        );
      } else if (action === "lostTicket") {
        const veh = String(payload.vehicleNumber || "").trim().replace(/[\s-]+/g, "").toUpperCase();
        const owner = String(payload.ownerName || "").trim();
        const phone = String(payload.contactNumber || "").trim().replace(/[\s-]+/g, "");
        const [rows] = await conn.query(
          `SELECT pr.record_id, v.owner_name, v.contact_number
           FROM parking_records pr JOIN vehicles v ON pr.vehicle_id = v.vehicle_id
           WHERE v.vehicle_number = ? AND pr.record_status = 'ACTIVE' LIMIT 1`,
          [veh]
        );
        if (!rows.length) throw new Error(`No active vehicle found for ${veh}`);
        const rec = rows[0];
        if (rec.owner_name.toLowerCase() !== owner.toLowerCase() || rec.contact_number !== phone) {
          throw new Error("Verification failed! Owner name and registered contact must match.");
        }
        const [feeRows] = await conn.query("SELECT setting_value FROM system_settings WHERE setting_name = 'lost_ticket_fee' LIMIT 1");
        const lostFee = Number(feeRows[0]?.setting_value || 100);
        const replacement = `RPL-${Date.now().toString().slice(-8)}`;
        await conn.query(
          "UPDATE parking_records SET lost_ticket = 1, lost_ticket_fee = ?, replacement_ticket_id = ?, ticket_id = ? WHERE record_id = ?",
          [lostFee, replacement, replacement, rec.record_id]
        );
        await conn.query(
          "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'LOST_TICKET', ?)",
          [user.employeeId, user.username, `Issued replacement ${replacement} for ${veh}`]
        );
        actionResult = { recordId: rec.record_id, ticketId: replacement, lostFee };
      } else if (action === "waLog") {
        await conn.query(
          `INSERT INTO message_logs (vehicle_number, mobile_number, ticket_id, greeting_message, qr_link, delivery_channel, delivery_status)
           VALUES (?, ?, ?, ?, ?, ?, ?)`,
          [
            String(payload.vehicleNumber || ""),
            String(payload.mobileNumber || ""),
            String(payload.ticketId || ""),
            String(payload.greetingMessage || ""),
            String(payload.qrLink || ""),
            String(payload.channel || "WHATSAPP_WEB"),
            String(payload.status || "OPENED_WHATSAPP")
          ]
        );
      } else {
        throw new Error(`Unknown action: ${action}`);
      }
    });

    const snapshot = await loadPortalSnapshot(pool);
    return sendJson(res, 200, { ok: true, result: actionResult, state: snapshot });
  } catch (err) {
    const code = err.statusCode || 400;
    return sendJson(res, code, { error: err.message || "Operation failed" });
  }
};

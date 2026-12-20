const {
  CATEGORY_SLOTS,
  isDbConfigured,
  ensureSchema,
  inTransaction,
  toIstSqlDateTime,
  computeParkingFee,
  sendJson,
  readBody
} = require("./_lib/db");

function parseResNumericId(raw) {
  const s = String(raw || "").trim();
  const m = /^(?:RES-)?(\d+)$/i.exec(s);
  return m ? Number(m[1]) : null;
}

module.exports = async function handler(req, res) {
  if (!isDbConfigured()) {
    return sendJson(res, 503, { configured: false, error: "Cloud MySQL is not configured." });
  }

  const url = new URL(req.url, "http://localhost");
  const action = url.searchParams.get("action") || "info";

  try {
    const pool = await ensureSchema();

    if (req.method === "GET" && action === "info") {
      const [slotRows] = await pool.query(
        "SELECT slot_number, slot_type, slot_status FROM parking_slots ORDER BY slot_id ASC"
      );
      const [rateRows] = await pool.query(
        "SELECT vehicle_type, block_minutes, first_hour_rate, additional_hour_rate FROM parking_rates"
      );
      const [busyRows] = await pool.query(
        `SELECT ps.slot_number AS slotId, r.reservation_start AS start, r.reservation_end AS end, r.reservation_status AS status
         FROM reservations r
         JOIN parking_slots ps ON r.slot_id = ps.slot_id
         WHERE r.reservation_status IN ('CONFIRMED', 'ACTIVE')`
      );
      const rates = {};
      for (const r of rateRows) {
        rates[r.vehicle_type] = {
          mins: Number(r.block_minutes),
          first: Number(r.first_hour_rate),
          extra: Number(r.additional_hour_rate)
        };
      }
      return sendJson(res, 200, {
        configured: true,
        slots: slotRows.map((s) => ({
          id: s.slot_number,
          type: s.slot_type,
          status: s.slot_status
        })),
        rates,
        busyWindows: busyRows
      });
    }

    if (req.method === "POST" && action === "reserve") {
      const body = await readBody(req);
      const veh = String(body.vehicleNumber || "").trim().replace(/[\s-]+/g, "").toUpperCase();
      const vt = String(body.vehicleType || "CAR").trim();
      const owner = String(body.ownerName || "").trim();
      const phone = String(body.contactNumber || "").trim().replace(/[\s-]+/g, "");
      const preferredSlot = String(body.slotId || "AUTO").trim();
      const startDate = new Date(body.start);
      const endDate = new Date(body.end);

      if (!/^[A-Z0-9]{5,14}$/.test(veh) || !/[A-Z].*[A-Z]/.test(veh) || !/[0-9].*[0-9]/.test(veh)) {
        return sendJson(res, 400, { error: "Enter a valid vehicle registration number (e.g. TN01AB1234)." });
      }
      if (!CATEGORY_SLOTS[vt]) {
        return sendJson(res, 400, { error: "Invalid vehicle category." });
      }
      if (owner.length < 2) {
        return sendJson(res, 400, { error: "Please enter owner name." });
      }
      if (!/^\+?[0-9]{10,12}$/.test(phone)) {
        return sendJson(res, 400, { error: "Enter a valid 10-12 digit mobile number." });
      }
      if (Number.isNaN(startDate.getTime()) || Number.isNaN(endDate.getTime()) || endDate <= startDate) {
        return sendJson(res, 400, { error: "Departure time must be after arrival time." });
      }

      const startSql = toIstSqlDateTime(startDate);
      const endSql = toIstSqlDateTime(endDate);
      const compat = CATEGORY_SLOTS[vt];

      const result = await inTransaction(async (conn) => {
        let chosenSlot = null;
        if (preferredSlot === "AUTO") {
          const placeholders = compat.map(() => "?").join(",");
          const [candidates] = await conn.query(
            `SELECT ps.* FROM parking_slots ps
             WHERE ps.slot_status <> 'DISABLED'
               AND ps.slot_type IN (${placeholders})
               AND NOT EXISTS (
                 SELECT 1 FROM reservations r
                 WHERE r.slot_id = ps.slot_id
                   AND r.reservation_status IN ('CONFIRMED', 'ACTIVE')
                   AND r.reservation_start < ? AND r.reservation_end > ?
               )
             ORDER BY ps.slot_id ASC LIMIT 1`,
            [...compat, endSql, startSql]
          );
          if (!candidates.length) {
            throw new Error("No compatible slots available for the selected time window.");
          }
          chosenSlot = candidates[0];
        } else {
          const [slotRows] = await conn.query(
            "SELECT * FROM parking_slots WHERE slot_number = ? LIMIT 1",
            [preferredSlot]
          );
          if (!slotRows.length) throw new Error("Selected slot not found.");
          chosenSlot = slotRows[0];
          if (chosenSlot.slot_status === "DISABLED") throw new Error("Selected slot is disabled.");
          if (!compat.includes(chosenSlot.slot_type)) {
            throw new Error(`Slot ${chosenSlot.slot_number} is incompatible with selected vehicle type.`);
          }
          const [overlaps] = await conn.query(
            `SELECT COUNT(*) AS cnt FROM reservations
             WHERE slot_id = ? AND reservation_status IN ('CONFIRMED', 'ACTIVE')
               AND reservation_start < ? AND reservation_end > ?`,
            [chosenSlot.slot_id, endSql, startSql]
          );
          if (Number(overlaps[0].cnt) > 0) {
            throw new Error(`Slot ${chosenSlot.slot_number} already has a confirmed reservation in that time window.`);
          }
        }

        const [existingVeh] = await conn.query(
          "SELECT vehicle_id FROM vehicles WHERE vehicle_number = ? LIMIT 1",
          [veh]
        );
        let vehicleId;
        if (existingVeh.length) {
          vehicleId = existingVeh[0].vehicle_id;
          await conn.query(
            "UPDATE vehicles SET vehicle_type = ?, owner_name = ?, contact_number = ? WHERE vehicle_id = ?",
            [vt, owner, phone, vehicleId]
          );
        } else {
          const [insVeh] = await conn.query(
            "INSERT INTO vehicles (vehicle_number, vehicle_type, owner_name, contact_number) VALUES (?, ?, ?, ?)",
            [veh, vt, owner, phone]
          );
          vehicleId = insVeh.insertId;
        }

        const [insRes] = await conn.query(
          `INSERT INTO reservations (vehicle_id, slot_id, reservation_start, reservation_end, reservation_status)
           VALUES (?, ?, ?, ?, 'PENDING_APPROVAL')`,
          [vehicleId, chosenSlot.slot_id, startSql, endSql]
        );
        const reservationId = insRes.insertId;
        const resCode = `RES-${reservationId}`;

        await conn.query(
          "INSERT INTO notifications (notification_message, notification_type, notification_status) VALUES (?, 'WARNING', 'UNREAD')",
          [`New Online Reservation Request ${resCode}: ${veh} requests ${chosenSlot.slot_number} (${owner}) awaiting Admin approval.`]
        );

        const [rateRows] = await conn.query(
          "SELECT block_minutes, first_hour_rate, additional_hour_rate FROM parking_rates WHERE vehicle_type = ? LIMIT 1",
          [vt]
        );
        const rate = rateRows[0] || { block_minutes: 60, first_hour_rate: 30, additional_hour_rate: 20 };
        const mins = Math.max(1, Math.round((endDate - startDate) / 60000));
        const estimatedFee = computeParkingFee(mins, rate.block_minutes, rate.first_hour_rate, rate.additional_hour_rate);

        return {
          reservationId,
          resCode,
          slotId: chosenSlot.slot_number,
          status: "PENDING_APPROVAL",
          estimatedFee
        };
      });

      return sendJson(res, 200, result);
    }

    if (req.method === "GET" && action === "status") {
      const id = parseResNumericId(url.searchParams.get("id"));
      if (!id) return sendJson(res, 400, { error: "Invalid reservation ID." });
      const [rows] = await pool.query(
        `SELECT r.reservation_id, r.reservation_status, r.reservation_start, r.reservation_end,
                v.vehicle_number, v.vehicle_type, ps.slot_number
         FROM reservations r
         JOIN vehicles v ON r.vehicle_id = v.vehicle_id
         JOIN parking_slots ps ON r.slot_id = ps.slot_id
         WHERE r.reservation_id = ? LIMIT 1`,
        [id]
      );
      if (!rows.length) return sendJson(res, 404, { error: "Reservation not found." });
      const row = rows[0];
      return sendJson(res, 200, {
        reservationId: row.reservation_id,
        resCode: `RES-${row.reservation_id}`,
        vehicleNumber: row.vehicle_number,
        vehicleType: row.vehicle_type,
        slotId: row.slot_number,
        status: row.reservation_status,
        start: row.reservation_start,
        end: row.reservation_end
      });
    }

    if (req.method === "GET" && action === "ticket") {
      const code = String(url.searchParams.get("code") || "").trim();
      if (!code) return sendJson(res, 400, { error: "Ticket code required." });

      const resNum = parseResNumericId(code);
      if (resNum && /^RES-/i.test(code)) {
        const [rows] = await pool.query(
          `SELECT r.reservation_id, r.reservation_status, r.reservation_start,
                  v.vehicle_number, ps.slot_number
           FROM reservations r
           JOIN vehicles v ON r.vehicle_id = v.vehicle_id
           JOIN parking_slots ps ON r.slot_id = ps.slot_id
           WHERE r.reservation_id = ? LIMIT 1`,
          [resNum]
        );
        if (!rows.length) return sendJson(res, 404, { error: "Reservation pass not found." });
        return sendJson(res, 200, {
          code: `RES-${rows[0].reservation_id}`,
          vehicleNumber: rows[0].vehicle_number,
          slotId: rows[0].slot_number,
          time: rows[0].reservation_start,
          status: rows[0].reservation_status
        });
      }

      const [recRows] = await pool.query(
        `SELECT pr.ticket_id, pr.entry_time, pr.record_status, v.vehicle_number, ps.slot_number
         FROM parking_records pr
         JOIN vehicles v ON pr.vehicle_id = v.vehicle_id
         JOIN parking_slots ps ON pr.slot_id = ps.slot_id
         WHERE pr.ticket_id = ? LIMIT 1`,
        [code]
      );
      if (!recRows.length) return sendJson(res, 404, { error: "Ticket not found." });
      return sendJson(res, 200, {
        code: recRows[0].ticket_id,
        vehicleNumber: recRows[0].vehicle_number,
        slotId: recRows[0].slot_number,
        time: recRows[0].entry_time,
        status: recRows[0].record_status
      });
    }

    return sendJson(res, 400, { error: "Unsupported action" });
  } catch (err) {
    return sendJson(res, 400, { error: err.message || "Request failed" });
  }
};

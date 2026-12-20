(function () {
  const STORAGE_KEY = "splms_web_state_v1";

  const CATEGORIES = {
    TWO_WHEELER: { label: "Two-Wheeler", slots: ["TWO_WHEELER"], ev: false },
    CAR: { label: "Car", slots: ["CAR", "VIP"], ev: false },
    BUS: { label: "Bus", slots: ["BUS"], ev: false },
    OTHER: { label: "Other Vehicle", slots: ["CAR", "BUS", "VIP"], ev: false },
    ELECTRIC_VEHICLE: { label: "Electric Vehicle", slots: ["EV"], ev: true }
  };

  function defaultSlots() {
    const list = [];
    const pushRange = (prefix, count, type, ev = false, vip = false) => {
      for (let i = 1; i <= count; i++) {
        list.push({
          id: `${prefix}-${String(i).padStart(2, "0")}`,
          type,
          status: "AVAILABLE",
          ev,
          vip
        });
      }
    };
    pushRange("TW", 10, "TWO_WHEELER");
    pushRange("CAR", 12, "CAR");
    pushRange("BUS", 4, "BUS");
    pushRange("EV", 6, "EV", true, false);
    pushRange("VIP", 4, "VIP", false, true);
    return list;
  }

  function defaultState() {
    return {
      darkMode: false,
      settings: {
        capacity: 36,
        graceMinutes: 30,
        maxHours: 24,
        evHourlyRate: 40,
        lostTicketFee: 100,
        occupancyThreshold: 80,
        upiVpa: "smartparking@upi",
        upiPayee: "Smart City Parking",
        qrPortalUrl: `${window.location.origin}/ticket`
      },
      rates: {
        TWO_WHEELER: { mins: 60, first: 10, extra: 5 },
        CAR: { mins: 60, first: 30, extra: 20 },
        BUS: { mins: 60, first: 50, extra: 30 },
        OTHER: { mins: 60, first: 20, extra: 10 },
        ELECTRIC_VEHICLE: { mins: 60, first: 20, extra: 10 }
      },
      slots: defaultSlots(),
      records: [],
      payments: [],
      reservations: [],
      evSessions: [],
      messages: [],
      notifications: [],
      employees: [
        { id: 1, name: "Administrator", username: "admin", role: "ADMIN", contact: "9876543210", status: "ACTIVE" },
        { id: 2, name: "System Operator", username: "operator", role: "OPERATOR", contact: "9876543211", status: "ACTIVE" }
      ],
      auditLogs: []
    };
  }

  let state = loadState();
  let session = null;
  let authToken = null;
  let dbStatus = { configured: false, connected: false, mode: "DEMO_LOCAL" };
  let activePage = "dashboard";
  let lastEntryTicket = null;
  let selectedExitId = null;

  async function initDbHealth() {
    try {
      const r = await fetch("/api/health", { cache: "no-store" });
      if (r.ok) {
        dbStatus = await r.json();
      } else {
        dbStatus = { configured: true, connected: false, mode: "ERROR" };
      }
    } catch (_) {
      dbStatus = { configured: false, connected: false, mode: "DEMO_LOCAL" };
    }
    const hint = document.querySelector(".login-hint");
    if (hint) {
      if (dbStatus.mode === "CLOUD_MYSQL") {
        hint.innerHTML = `<span style="color:#059669;font-weight:700;">Cloud MySQL Connected</span> &bull; Admin: <b>admin</b> / <b>admin123</b> &bull; Operator: <b>operator</b> / <b>operator123</b>`;
      } else if (dbStatus.mode === "ERROR") {
        hint.innerHTML = `<span style="color:#dc2626;font-weight:700;">Cloud MySQL Error:</span> ${esc(dbStatus.error || "Check Vercel env vars")}`;
      }
    }
  }
  initDbHealth();

  function mergeServerSnapshot(srv) {
    if (!srv) return;
    state = {
      ...defaultState(),
      ...srv,
      darkMode: Boolean(state.darkMode)
    };
    saveState();
  }

  async function syncPortalFromServer() {
    if (dbStatus.mode !== "CLOUD_MYSQL" || !authToken) return false;
    const r = await fetch("/api/portal", {
      headers: { Authorization: `Bearer ${authToken}` },
      cache: "no-store"
    });
    const data = await r.json();
    if (!r.ok) throw new Error(data.error || "Failed to load database state");
    mergeServerSnapshot(data);
    return true;
  }

  async function apiAction(action, payload = {}) {
    const r = await fetch("/api/portal", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${authToken}`
      },
      body: JSON.stringify({ action, payload })
    });
    const data = await r.json();
    if (!r.ok) throw new Error(data.error || "Database operation failed");
    if (data.state) mergeServerSnapshot(data.state);
    return data.result || {};
  }

  function loadState() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) return { ...defaultState(), ...JSON.parse(raw) };
    } catch (_) {}
    return defaultState();
  }

  function saveState() {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
  }

  function esc(str) {
    return String(str ?? "").replace(/[&<>"']/g, (c) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
    }[c]));
  }

  function fmtDateTime(iso) {
    if (!iso) return "-";
    const d = new Date(iso);
    return Number.isNaN(d.getTime()) ? iso : d.toLocaleString();
  }

  function toLocalInputValue(date = new Date()) {
    const pad = (n) => String(n).padStart(2, "0");
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
  }

  function formatDuration(mins) {
    const m = Math.max(0, Math.round(mins));
    return `${Math.floor(m / 60)}h ${m % 60}m`;
  }

  function computeParkingFee(mins, blockMins, firstRate, extraRate) {
    const m = Math.max(0, mins);
    const b = Math.max(1, Number(blockMins) || 60);
    let total = Number(firstRate) || 0;
    if (m > b) {
      const extraBlocks = Math.ceil((m - b) / b);
      total += extraBlocks * (Number(extraRate) || 0);
    }
    return Number(total.toFixed(2));
  }

  function addAudit(action, description) {
    state.auditLogs.unshift({
      id: Date.now(),
      actor: session ? session.username : "system",
      action,
      description,
      time: new Date().toISOString()
    });
  }

  function addNotif(message, type = "INFO") {
    state.notifications.unshift({
      id: Date.now() + Math.random(),
      message,
      type,
      read: false,
      time: new Date().toISOString()
    });
    if (state.notifications.length > 50) state.notifications.length = 50;
  }

  function evaluateAlerts() {
    const activeCap = state.slots.filter((s) => s.status !== "DISABLED").length;
    const occ = state.slots.filter((s) => s.status === "OCCUPIED").length;
    const pct = activeCap > 0 ? (occ * 100) / activeCap : 0;
    if (activeCap > 0 && occ === activeCap) {
      addNotif("Parking lot is 100% FULL! No available slots.", "CRITICAL");
    } else if (pct >= state.settings.occupancyThreshold) {
      addNotif(`High occupancy alert: ${pct.toFixed(1)}% occupied.`, "WARNING");
    }
  }

  function applyTheme() {
    document.body.classList.toggle("dark", Boolean(state.darkMode));
    const btn = document.getElementById("themeBtn");
    if (btn) btn.textContent = state.darkMode ? "Light Mode" : "Dark Mode";
  }

  function openModal(html) {
    const box = document.getElementById("modalBox");
    box.innerHTML = html;
    document.getElementById("modalBackdrop").classList.remove("hidden");
  }

  function closeModal() {
    document.getElementById("modalBackdrop").classList.add("hidden");
  }
  document.getElementById("modalBackdrop").addEventListener("click", (e) => {
    if (e.target.id === "modalBackdrop") closeModal();
  });

  // Auth
  document.getElementById("loginForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const u = document.getElementById("loginUser").value.trim();
    const p = document.getElementById("loginPass").value;
    const errEl = document.getElementById("loginErr");
    errEl.textContent = "";

    if (dbStatus.mode === "CLOUD_MYSQL") {
      try {
        const res = await fetch("/api/auth", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ username: u, password: p })
        });
        const data = await res.json();
        if (!res.ok) {
          errEl.textContent = data.error || "Login failed.";
          return;
        }
        authToken = data.token;
        session = data.user;
        await syncPortalFromServer();
        await enterApp();
        return;
      } catch (err) {
        errEl.textContent = err.message || "Authentication error.";
        return;
      }
    }

    if ((u === "admin" && p === "admin123") || (u === "operator" && p === "operator123")) {
      const emp = state.employees.find((x) => x.username === u);
      if (emp && emp.status !== "ACTIVE") {
        errEl.textContent = "Account is deactivated.";
        return;
      }
      authToken = null;
      session = {
        username: u,
        displayName: u === "admin" ? "Administrator (admin)" : "System Operator (operator)",
        role: u === "admin" ? "ADMIN" : "OPERATOR"
      };
      errEl.textContent = "";
      addAudit("LOGIN", `Signed in as ${session.role}`);
      saveState();
      await enterApp();
    } else {
      errEl.textContent = "Invalid username or password. Try admin/admin123 or operator/operator123.";
    }
  });

  document.getElementById("logoutBtn").addEventListener("click", () => {
    if (!confirm("Sign out from Smart Parking Lot Management System?")) return;
    addAudit("LOGOUT", "User signed out");
    saveState();
    session = null;
    authToken = null;
    document.getElementById("appView").classList.add("hidden");
    document.getElementById("loginView").classList.remove("hidden");
  });

  document.getElementById("themeBtn").addEventListener("click", () => {
    state.darkMode = !state.darkMode;
    saveState();
    applyTheme();
  });

  const NAV_ITEMS = [
    ["dashboard", "Dashboard"],
    ["entry", "Vehicle Entry"],
    ["exit", "Vehicle Exit"],
    ["slots", "Parking Slots"],
    ["reservations", "Reservations"],
    ["qr", "QR Tickets"],
    ["ev", "EV Parking"],
    ["history", "Parking History"],
    ["payments", "Payments"],
    ["analytics", "Analytics & Reports"],
    ["employees", "Employee Management"],
    ["settings", "Settings"]
  ];

  // Capture deep-linked reservation approval token (?approve=<base64>)
  (() => {
    try {
      const q = new URLSearchParams(window.location.search).get("approve");
      if (q) sessionStorage.setItem("pending_approve_b64", q);
    } catch (_) {}
  })();

  async function enterApp() {
    if (dbStatus.mode === "CLOUD_MYSQL") {
      try { await syncPortalFromServer(); } catch (_) {}
    } else {
      state = loadState();
    }
    document.getElementById("loginView").classList.add("hidden");
    document.getElementById("appView").classList.remove("hidden");
    const dbBadge = dbStatus.mode === "CLOUD_MYSQL" ? "DB: Cloud MySQL" : "DB: Local Demo";
    document.getElementById("topbarMeta").textContent =
      `Signed in as: ${session.displayName}  |  Role: ${session.role}  |  ${dbBadge}  |  by hpy.sy`;
    applyTheme();
    renderNav();
    const importedReq = await importPendingApprovalFromUrlAsync();
    if (importedReq && session.role === "ADMIN") {
      navigate("reservations");
      openApprovalPrompt(importedReq);
    } else if (importedReq) {
      navigate("reservations");
      alert(`Reservation request ${importedReq.resCode} added as PENDING_APPROVAL. Admin sign-in is required to approve.`);
    } else {
      navigate("dashboard");
    }
  }

  async function importPendingApprovalFromUrlAsync() {
    const b64 = sessionStorage.getItem("pending_approve_b64");
    if (!b64) return null;
    sessionStorage.removeItem("pending_approve_b64");
    try {
      const json = decodeURIComponent(escape(atob(b64)));
      const req = JSON.parse(json);
      if (!req || !req.vehicleNumber || !req.slotId) return null;
      if (window.history && window.history.replaceState) {
        window.history.replaceState({}, document.title, window.location.pathname);
      }
      if (dbStatus.mode === "CLOUD_MYSQL") {
        let existing = state.reservations.find((r) =>
          (req.resCode && r.resCode === req.resCode) ||
          (r.vehicleNumber === req.vehicleNumber && r.slotId === req.slotId && r.status === "PENDING_APPROVAL")
        );
        if (existing) return existing;
        const created = await apiAction("resCreate", {
          vehicleNumber: req.vehicleNumber,
          vehicleType: req.vehicleType || "CAR",
          ownerName: req.ownerName || "Customer",
          contactNumber: req.contactNumber || "9876543210",
          slotId: req.slotId,
          start: req.start,
          end: req.end,
          pendingOnly: true
        });
        return state.reservations.find((r) => r.id === created.reservationId || r.resCode === created.resCode) || null;
      }
      let existing = state.reservations.find((r) =>
        (req.resCode && r.resCode === req.resCode) ||
        (r.vehicleNumber === req.vehicleNumber && r.slotId === req.slotId && r.start === req.start && r.status === "PENDING_APPROVAL")
      );
      if (!existing) {
        existing = {
          id: Date.now(),
          resCode: req.resCode || `RES-${Date.now().toString().slice(-6)}`,
          vehicleNumber: req.vehicleNumber,
          vehicleType: req.vehicleType || "CAR",
          ownerName: req.ownerName || "Customer",
          contactNumber: req.contactNumber || "",
          slotId: req.slotId,
          start: req.start,
          end: req.end,
          status: "PENDING_APPROVAL",
          requestedAt: new Date().toISOString()
        };
        state.reservations.unshift(existing);
        addNotif(`Incoming reservation request ${existing.resCode} (${existing.vehicleNumber} -> ${existing.slotId}) awaiting Admin approval.`, "WARNING");
        saveState();
      }
      return existing;
    } catch (_) {
      return null;
    }
  }

  function renderNav() {
    const nav = document.getElementById("navList");
    nav.innerHTML = NAV_ITEMS.map(([key, label]) =>
      `<button class="nav-btn ${activePage === key ? "active" : ""}" data-page="${key}">${label}</button>`
    ).join("");
    nav.querySelectorAll(".nav-btn").forEach((b) => {
      b.addEventListener("click", () => navigate(b.dataset.page));
    });
  }

  function navigate(page) {
    activePage = page;
    renderNav();
    const host = document.getElementById("pageContent");
    ({
      dashboard: renderDashboard,
      entry: renderEntry,
      exit: renderExit,
      slots: renderSlots,
      reservations: renderReservations,
      qr: renderQrTickets,
      ev: renderEvParking,
      history: renderHistory,
      payments: renderPayments,
      analytics: renderAnalytics,
      employees: renderEmployees,
      settings: renderSettings
    })[page](host);
  }

  function computeStats() {
    const total = state.slots.length;
    const available = state.slots.filter((s) => s.status === "AVAILABLE").length;
    const occupied = state.slots.filter((s) => s.status === "OCCUPIED").length;
    const reserved = state.slots.filter((s) => s.status === "RESERVED").length;
    const disabled = state.slots.filter((s) => s.status === "DISABLED").length;
    const activeCap = total - disabled;
    const occPct = activeCap > 0 ? (occupied * 100) / activeCap : 0;
    const todayStr = new Date().toISOString().slice(0, 10);
    const monthStr = todayStr.slice(0, 7);
    const todayEntries = state.records.filter((r) => r.entryTime.startsWith(todayStr)).length;
    const todayExits = state.records.filter((r) => r.exitTime && r.exitTime.startsWith(todayStr)).length;
    const todayRev = state.payments
      .filter((p) => p.status === "SUCCESS" && p.time.startsWith(todayStr))
      .reduce((s, p) => s + p.amount, 0);
    const monthRev = state.payments
      .filter((p) => p.status === "SUCCESS" && p.time.startsWith(monthStr))
      .reduce((s, p) => s + p.amount, 0);
    return {
      total, available, occupied, reserved, disabled,
      parkedNow: state.records.filter((r) => r.status === "ACTIVE").length,
      todayEntries, todayExits, todayRev, monthRev, occPct
    };
  }

  function renderDashboard(host) {
    const s = computeStats();
    const activeRecords = state.records.filter((r) => r.status === "ACTIVE").slice(0, 8);
    const recentPayments = state.payments.slice(0, 8);
    const catCounts = {};
    Object.keys(CATEGORIES).forEach((k) => { catCounts[k] = 0; });
    state.records.forEach((r) => { catCounts[r.vehicleType] = (catCounts[r.vehicleType] || 0) + 1; });

    host.innerHTML = `
      <div class="page-header">
        <div><h2>Smart City Parking Dashboard</h2><p>Real-time slot availability, revenue metrics, vehicle activity, and alerts</p></div>
        <button class="btn" id="dashRefresh">Refresh Live Data</button>
      </div>
      <div class="kpi-grid">
        <div class="kpi-card"><div class="kpi-top"><span>Total Slots</span><span class="dot" style="background:var(--emerald-dark)"></span></div><div class="kpi-val">${s.total}</div><div class="kpi-sub">Configured facility capacity</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Available Slots</span><span class="dot" style="background:var(--available)"></span></div><div class="kpi-val">${s.available}</div><div class="kpi-sub">Ready for entry</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Occupied Slots</span><span class="dot" style="background:var(--occupied)"></span></div><div class="kpi-val">${s.occupied}</div><div class="kpi-sub">Active parked bays</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Reserved / Disabled</span><span class="dot" style="background:var(--reserved)"></span></div><div class="kpi-val">${s.reserved} / ${s.disabled}</div><div class="kpi-sub">Advance / offline</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Vehicles Parked Now</span><span class="dot" style="background:var(--emerald)"></span></div><div class="kpi-val">${s.parkedNow}</div><div class="kpi-sub">Active records</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Today Entries / Exits</span><span class="dot" style="background:var(--emerald-dark)"></span></div><div class="kpi-val">${s.todayEntries} / ${s.todayExits}</div><div class="kpi-sub">Gate movements today</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Today's Revenue</span><span class="dot" style="background:var(--available)"></span></div><div class="kpi-val">&#8377;${s.todayRev.toFixed(2)}</div><div class="kpi-sub">Successful payments today</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Monthly Revenue</span><span class="dot" style="background:var(--emerald)"></span></div><div class="kpi-val">&#8377;${s.monthRev.toFixed(2)}</div><div class="kpi-sub">Current month collections</div></div>
      </div>

      <div class="card" style="margin-bottom:14px;">
        <div style="display:flex;justify-content:space-between;font-weight:700;font-size:0.9rem;">
          <span>Real-Time Parking Occupancy</span>
          <span style="color:var(--emerald-dark)">${s.occPct.toFixed(1)}% (${s.occupied} / ${s.total - s.disabled} active)</span>
        </div>
        <div class="progress-wrap"><div class="progress-fill" style="width:${Math.min(100, s.occPct)}%;background:${s.occPct >= 90 ? "var(--occupied)" : s.occPct >= 75 ? "var(--reserved)" : "var(--emerald)"}">${s.occPct.toFixed(1)}% Occupied</div></div>
      </div>

      <div class="two-col" style="margin-bottom:14px;">
        <div class="card">
          <h3 style="margin:0 0 10px;font-size:0.98rem;">Vehicle Category Distribution</h3>
          ${Object.entries(catCounts).map(([k, v]) => `
            <div style="display:flex;justify-content:space-between;padding:5px 0;border-bottom:1px solid var(--border);font-size:0.85rem;">
              <span>${CATEGORIES[k].label}</span><b>${v}</b>
            </div>
          `).join("")}
        </div>
        <div class="card">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
            <h3 style="margin:0;font-size:0.98rem;">Smart Alerts &amp; Notifications</h3>
            <button class="btn" id="markAlertsRead">Mark All Read</button>
          </div>
          ${state.notifications.length === 0 ? `<div class="alert-item">No active alerts. Operations normal.</div>` :
            state.notifications.slice(0, 6).map((n) => `<div class="alert-item">${n.read ? "" : "<b>[NEW]</b> "}[${esc(n.type)}] ${esc(n.message)}</div>`).join("")}
        </div>
      </div>

      <div class="two-col">
        <div class="card">
          <h3 style="margin:0 0 8px;font-size:0.98rem;">Active Parked Vehicles</h3>
          <table><thead><tr><th>Ticket</th><th>Vehicle</th><th>Slot</th><th>Entry</th></tr></thead><tbody>
            ${activeRecords.length ? activeRecords.map((r) => `<tr><td>${esc(r.ticketId)}</td><td>${esc(r.vehicleNumber)}</td><td>${esc(r.slotId)}</td><td>${esc(fmtDateTime(r.entryTime))}</td></tr>`).join("") : `<tr><td colspan="4" style="color:var(--muted)">No active vehicles parked.</td></tr>`}
          </tbody></table>
        </div>
        <div class="card">
          <h3 style="margin:0 0 8px;font-size:0.98rem;">Recent Payments</h3>
          <table><thead><tr><th>Receipt</th><th>Vehicle</th><th>Method</th><th>Amount</th></tr></thead><tbody>
            ${recentPayments.length ? recentPayments.map((p) => `<tr><td>${esc(p.receiptNo)}</td><td>${esc(p.vehicleNumber)}</td><td>${esc(p.method)}</td><td>&#8377;${p.amount.toFixed(2)}</td></tr>`).join("") : `<tr><td colspan="4" style="color:var(--muted)">No payment transactions yet.</td></tr>`}
          </tbody></table>
        </div>
      </div>`;
    document.getElementById("dashRefresh").addEventListener("click", async () => {
      if (dbStatus.mode === "CLOUD_MYSQL") {
        try { await syncPortalFromServer(); } catch (err) { alert(err.message); }
      }
      renderDashboard(host);
    });
    document.getElementById("markAlertsRead").addEventListener("click", async () => {
      if (dbStatus.mode === "CLOUD_MYSQL") {
        try {
          await apiAction("notifReadAll");
          renderDashboard(host);
        } catch (err) { alert(err.message); }
        return;
      }
      state.notifications.forEach((n) => { n.read = true; });
      saveState();
      renderDashboard(host);
    });
  }

  function renderEntry(host) {
    const rate = state.rates.CAR;
    host.innerHTML = `
      <div class="page-header">
        <div><h2>Vehicle Entry &amp; Smart Slot Allocation</h2><p>Editable tariff &amp; registration time, auto compatible slot allocation, and WhatsApp QR dispatch</p></div>
      </div>
      <div class="two-col">
        <form id="entryForm" class="card">
          <div class="form-row"><label>Vehicle Reg No *</label><input id="eVeh" placeholder="e.g. TN01AB1234" required /></div>
          <div class="form-row"><label>Vehicle Category *</label>
            <select id="eType">${Object.entries(CATEGORIES).map(([k, v]) => `<option value="${k}">${v.label}</option>`).join("")}</select>
          </div>
          <div class="form-row"><label>Owner Name *</label><input id="eOwner" placeholder="Full name" required /></div>
          <div class="form-row"><label>Contact Mobile *</label><input id="ePhone" placeholder="10-digit mobile e.g. 9876543210" required /></div>
          <div class="form-row"><label>Entry Time (Editable)</label><input id="eTime" type="datetime-local" value="${toLocalInputValue()}" required /></div>
          <div class="form-row"><label>Tariff (Editable)</label>
            <div style="display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px;">
              <input id="eMins" type="number" min="1" value="${rate.mins}" title="Minutes block" placeholder="Mins" required />
              <input id="eFirst" type="number" min="0" step="0.01" value="${rate.first}" title="First block ₹" placeholder="1st ₹" required />
              <input id="eExtra" type="number" min="0" step="0.01" value="${rate.extra}" title="Extra block ₹" placeholder="Extra ₹" required />
            </div>
          </div>
          <label style="display:flex;align-items:center;gap:8px;font-size:0.84rem;margin:10px 0;">
            <input id="eAutoWa" type="checkbox" checked style="width:auto;" /> Send Online QR &amp; Greeting via WhatsApp
          </label>
          <p id="eHint" style="color:var(--emerald-dark);font-weight:700;font-size:0.84rem;"></p>
          <button type="submit" class="btn btn-primary">Register &amp; Allocate Slot</button>
        </form>

        <div class="card">
          <h3 style="margin:0 0 10px;text-align:center;color:var(--emerald-dark);">Digital QR Parking Ticket</h3>
          <div id="eQrBox" class="qr-preview"><span style="color:var(--muted)">Register a vehicle to generate a digital QR parking ticket.</span></div>
          <div id="eTicketMeta" style="font-size:0.88rem;line-height:1.8;"></div>
          <div id="eTicketActions" class="btn-row" style="margin-top:10px;"></div>
        </div>
      </div>`;

    const typeSel = document.getElementById("eType");
    const syncDefaults = () => {
      const vt = typeSel.value;
      const r = state.rates[vt];
      document.getElementById("eMins").value = r.mins;
      document.getElementById("eFirst").value = r.first;
      document.getElementById("eExtra").value = r.extra;
      const compat = CATEGORIES[vt].slots;
      const avail = state.slots.filter((s) => s.status === "AVAILABLE" && compat.includes(s.type));
      const hint = document.getElementById("eHint");
      hint.style.color = avail.length ? "var(--emerald-dark)" : "var(--occupied)";
      hint.textContent = avail.length ? `${avail.length} compatible slot(s) available (Next: ${avail[0].id})` : "PARKING FULL for this category.";
    };
    typeSel.addEventListener("change", syncDefaults);
    syncDefaults();

    if (lastEntryTicket) showEntryTicketPreview(lastEntryTicket);

    document.getElementById("entryForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const veh = document.getElementById("eVeh").value.trim().replace(/[\s-]+/g, "").toUpperCase();
      const vt = typeSel.value;
      const owner = document.getElementById("eOwner").value.trim();
      const phone = document.getElementById("ePhone").value.trim().replace(/[\s-]+/g, "");
      const entryIso = new Date(document.getElementById("eTime").value).toISOString();
      const mins = Number(document.getElementById("eMins").value);
      const first = Number(document.getElementById("eFirst").value);
      const extra = Number(document.getElementById("eExtra").value);

      if (!/^[A-Z0-9]{5,14}$/.test(veh) || !/[A-Z].*[A-Z]/.test(veh) || !/[0-9].*[0-9]/.test(veh)) {
        return alert("Invalid vehicle registration number (expected 5-14 chars with letters & digits, e.g. TN01AB1234).");
      }
      if (!/^\+?[0-9]{10,12}$/.test(phone)) {
        return alert("Enter a valid 10-12 digit mobile number.");
      }

      let record = null;
      if (dbStatus.mode === "CLOUD_MYSQL") {
        try {
          const res = await apiAction("entry", {
            vehicleNumber: veh,
            vehicleType: vt,
            ownerName: owner,
            contactNumber: phone,
            entryTime: entryIso,
            rateBlockMinutes: mins,
            firstRate: first,
            extraRate: extra,
            slotMode: "AUTO"
          });
          record = state.records.find((r) => r.ticketId === res.ticketId) || state.records[0];
        } catch (err) {
          return alert(err.message);
        }
      } else {
        if (state.records.some((r) => r.status === "ACTIVE" && r.vehicleNumber === veh)) {
          return alert(`Vehicle ${veh} is already parked inside the facility.`);
        }
        const compat = CATEGORIES[vt].slots;
        const slot = state.slots.find((s) => s.status === "AVAILABLE" && compat.includes(s.type));
        if (!slot) {
          return alert(`Parking is full for ${CATEGORIES[vt].label}.`);
        }
        slot.status = "OCCUPIED";
        const ticketId = `TKT-${Date.now().toString().slice(-8)}`;
        record = {
          id: Date.now(),
          ticketId,
          vehicleNumber: veh,
          vehicleType: vt,
          ownerName: owner,
          contactNumber: phone,
          slotId: slot.id,
          entryTime: entryIso,
          exitTime: null,
          durationMinutes: 0,
          rateBlockMinutes: mins,
          firstRate: first,
          extraRate: extra,
          fee: 0,
          lostTicket: false,
          lostFee: 0,
          status: "ACTIVE"
        };
        state.records.unshift(record);
        if (vt === "ELECTRIC_VEHICLE" && slot.ev) {
          state.evSessions.unshift({
            id: Date.now(),
            vehicleNumber: veh,
            slotId: slot.id,
            start: entryIso,
            end: null,
            kwh: 0,
            fee: 0,
            status: "CHARGING"
          });
        }
      }

      const ticketId = record.ticketId;
      const slotId = record.slotId;
      const qrLink = `${state.settings.qrPortalUrl}?ticket=${encodeURIComponent(ticketId)}&vehicle=${encodeURIComponent(veh)}&slot=${encodeURIComponent(slotId)}`;
      const greeting = `Hello ${owner}! Welcome to Smart City Automated Parking.\nYour vehicle (${veh}) is checked in at Slot ${slotId}.\nTicket: ${ticketId}\nOnline QR Ticket: ${qrLink}`;
      const digits = phone.replace(/[^0-9]/g, "");
      const waDigits = digits.length === 10 ? "91" + digits : digits;
      const waUri = `https://wa.me/${waDigits}?text=${encodeURIComponent(greeting)}`;

      if (dbStatus.mode === "CLOUD_MYSQL") {
        apiAction("waLog", { vehicleNumber: veh, mobileNumber: phone, ticketId, greetingMessage: greeting, qrLink, channel: "WHATSAPP_WEB", status: "READY" }).catch(() => {});
      } else {
        state.messages.unshift({ id: Date.now(), vehicleNumber: veh, mobile: phone, ticketId, channel: "WHATSAPP_WEB", link: qrLink, time: new Date().toISOString() });
        addAudit("VEHICLE_ENTRY", `Registered ${veh} at ${slotId} (${ticketId})`);
        evaluateAlerts();
        saveState();
      }

      lastEntryTicket = { record, qrLink, waUri, greeting };
      showEntryTicketPreview(lastEntryTicket);
      syncDefaults();
      e.target.reset();
      document.getElementById("eTime").value = toLocalInputValue();
      syncDefaults();

      if (document.getElementById("eAutoWa").checked) {
        openModal(`
          <h3 style="margin-top:0;">Vehicle Checked In &amp; Online QR Ready</h3>
          <p><b>${esc(veh)}</b> assigned to <b>${esc(slotId)}</b> (${esc(ticketId)})</p>
          <textarea rows="5" readonly style="margin-bottom:12px;">${esc(greeting)}</textarea>
          <div class="btn-row" style="justify-content:flex-end;">
            <a class="btn btn-primary" href="${waUri}" target="_blank" rel="noopener">Send via WhatsApp</a>
            <a class="btn" href="${qrLink}" target="_blank" rel="noopener">Open Online QR</a>
            <button class="btn" onclick="document.getElementById('modalBackdrop').classList.add('hidden')">Done</button>
          </div>
        `);
      }
    });
  }

  function renderQrInto(el, data, size = 200) {
    if (!el || typeof QRCode === "undefined") return;
    QRCode.toString(data, { type: "svg", width: size, margin: 1 }, (err, svg) => {
      if (!err) el.innerHTML = svg;
    });
  }

  function showEntryTicketPreview(info) {
    const { record, qrLink, waUri } = info;
    const payload = `SPLMS|TKT:${record.ticketId}|VEH:${record.vehicleNumber}|SLOT:${record.slotId}`;
    renderQrInto(document.getElementById("eQrBox"), payload, 200);
    document.getElementById("eTicketMeta").innerHTML = `
      <div><b>Ticket ID:</b> ${esc(record.ticketId)}</div>
      <div><b>Vehicle:</b> ${esc(record.vehicleNumber)} (${esc(CATEGORIES[record.vehicleType].label)})</div>
      <div><b>Assigned Slot:</b> <span style="color:var(--emerald-dark);font-weight:700;">${esc(record.slotId)}</span></div>
      <div><b>Tariff:</b> &#8377;${record.firstRate} / ${record.rateBlockMinutes}m + &#8377;${record.extraRate} / ${record.rateBlockMinutes}m</div>
      <div><b>Entry Time:</b> ${esc(fmtDateTime(record.entryTime))}</div>
    `;
    document.getElementById("eTicketActions").innerHTML = `
      <a class="btn btn-primary" href="${waUri}" target="_blank" rel="noopener">Send via WhatsApp</a>
      <a class="btn" href="${qrLink}" target="_blank" rel="noopener">View Online QR</a>
      <button class="btn" onclick="window.print()">Print Ticket</button>
    `;
  }

  function renderExit(host) {
    const active = state.records.filter((r) => r.status === "ACTIVE");
    const rec = active.find((r) => r.id === selectedExitId) || active[0] || null;
    if (rec) selectedExitId = rec.id;

    host.innerHTML = `
      <div class="page-header">
        <div><h2>Vehicle Exit &amp; Billing Settlement</h2><p>Calculate exact Registration-to-Exit fee, send UPI payment link via WhatsApp, and release slot</p></div>
        <button class="btn" id="lostTicketBtn">Lost Parking Ticket Recovery</button>
      </div>
      <div class="two-col">
        <div class="card">
          <h3 style="margin:0 0 10px;">Active Parked Vehicles (Click to load)</h3>
          <table><thead><tr><th>Ticket</th><th>Vehicle</th><th>Slot</th><th>Entry</th></tr></thead><tbody>
            ${active.length ? active.map((r) => `
              <tr data-rec="${r.id}" style="cursor:pointer;${rec && rec.id === r.id ? "background:rgba(16,185,129,0.12);" : ""}">
                <td>${esc(r.ticketId)}</td><td><b>${esc(r.vehicleNumber)}</b></td><td>${esc(r.slotId)}</td><td>${esc(fmtDateTime(r.entryTime))}</td>
              </tr>`).join("") : `<tr><td colspan="4" style="color:var(--muted)">No active vehicles parked right now.</td></tr>`}
          </tbody></table>
        </div>
        <div class="card" id="exitDetailCard"></div>
      </div>`;

    host.querySelectorAll("tr[data-rec]").forEach((tr) => {
      tr.addEventListener("click", () => {
        selectedExitId = Number(tr.dataset.rec);
        renderExit(host);
      });
    });

    document.getElementById("lostTicketBtn").addEventListener("click", () => openLostTicketModal(host));
    renderExitDetail(document.getElementById("exitDetailCard"), rec, host);
  }

  function renderExitDetail(card, rec, host) {
    if (!rec) {
      card.innerHTML = `<p style="color:var(--muted)">Select an active vehicle from the left table to calculate exit charges.</p>`;
      return;
    }
    const exitInit = toLocalInputValue();
    card.innerHTML = `
      <h3 style="margin:0 0 10px;">Exit Breakdown: ${esc(rec.vehicleNumber)}</h3>
      <div class="form-row"><label>Owner / Mobile</label><div>${esc(rec.ownerName)} (${esc(rec.contactNumber)})</div></div>
      <div class="form-row"><label>Slot / Entry Time</label><div><b>${esc(rec.slotId)}</b> &bull; ${esc(fmtDateTime(rec.entryTime))}</div></div>
      <div class="form-row"><label>Exit Time (Editable)</label><input id="xExitTime" type="datetime-local" value="${exitInit}" /></div>
      <div class="form-row"><label>Applied Tariff</label><div>&#8377;${rec.firstRate} / ${rec.rateBlockMinutes}m + &#8377;${rec.extraRate} / ${rec.rateBlockMinutes}m</div></div>
      <div class="form-row"><label>Duration (Reg &rarr; Exit)</label><div id="xDur">-</div></div>
      <div class="form-row"><label>Total Amount Due</label><div id="xTotal" style="font-size:1.3rem;font-weight:800;color:var(--emerald-dark);">&#8377;0.00</div></div>
      <div class="form-row"><label>Payment Method</label>
        <select id="xMethod"><option value="UPI">UPI (Demo)</option><option value="CASH">Cash</option><option value="CARD">Card (Demo)</option></select>
      </div>
      <p style="font-size:0.78rem;color:var(--muted);">Receiving UPI: <b>${esc(state.settings.upiVpa)}</b> (Change in Settings). Settlement confirmation is demonstration mode.</p>
      <div class="btn-row">
        <button class="btn" id="xSendUpiBtn">Send UPI Pay Link &amp; QR via WhatsApp</button>
        <button class="btn btn-primary" id="xConfirmBtn">Confirm Payment &amp; Release Slot</button>
      </div>`;

    const calc = () => {
      const exitDt = new Date(document.getElementById("xExitTime").value);
      const entryDt = new Date(rec.entryTime);
      const mins = Math.max(0, Math.round((exitDt - entryDt) / 60000));
      const baseFee = computeParkingFee(mins, rec.rateBlockMinutes, rec.firstRate, rec.extraRate);
      let evFee = 0;
      const evS = state.evSessions.find((s) => s.status === "CHARGING" && s.vehicleNumber === rec.vehicleNumber);
      if (evS) {
        const hrs = Math.max(1, Math.ceil(mins / 60));
        evFee = hrs * Number(state.settings.evHourlyRate);
      }
      const total = baseFee + evFee + (rec.lostFee || 0);
      document.getElementById("xDur").textContent = `${formatDuration(mins)}${evFee ? ` (+ EV ₹${evFee})` : ""}${rec.lostFee ? ` (+ Lost Fee ₹${rec.lostFee})` : ""}`;
      document.getElementById("xTotal").textContent = `₹${total.toFixed(2)}`;
      return { exitDt, mins, total, evFee };
    };
    document.getElementById("xExitTime").addEventListener("change", calc);
    calc();

    document.getElementById("xSendUpiBtn").addEventListener("click", () => {
      const { mins, total } = calc();
      const upiLink = `upi://pay?pa=${encodeURIComponent(state.settings.upiVpa)}&pn=${encodeURIComponent(state.settings.upiPayee)}&am=${total.toFixed(2)}&cu=INR&tn=${encodeURIComponent("Parking " + rec.vehicleNumber + " " + rec.ticketId)}`;
      const msg = `Hello ${rec.ownerName}!\nExit Summary for ${rec.vehicleNumber} (Slot ${rec.slotId}):\nDuration: ${formatDuration(mins)}\nTotal Due: INR ${total.toFixed(2)}\nPay via UPI (${state.settings.upiVpa}): ${upiLink}`;
      const digits = rec.contactNumber.replace(/[^0-9]/g, "");
      const waDigits = digits.length === 10 ? "91" + digits : digits;
      const waUri = `https://wa.me/${waDigits}?text=${encodeURIComponent(msg)}`;
      if (dbStatus.mode === "CLOUD_MYSQL") {
        apiAction("waLog", { vehicleNumber: rec.vehicleNumber, mobileNumber: rec.contactNumber, ticketId: "EXIT-" + rec.ticketId, greetingMessage: msg, qrLink: upiLink, channel: "UPI_WHATSAPP", status: "READY" }).catch(() => {});
      } else {
        state.messages.unshift({ id: Date.now(), vehicleNumber: rec.vehicleNumber, mobile: rec.contactNumber, ticketId: "EXIT-" + rec.ticketId, channel: "UPI_WHATSAPP", link: upiLink, time: new Date().toISOString() });
        saveState();
      }
      openModal(`
        <h3 style="margin-top:0;">UPI Payment Link &amp; QR (${esc(rec.vehicleNumber)})</h3>
        <div style="text-align:center;margin:10px 0;">
          <div id="modalUpiQr" style="display:inline-block;"></div>
          <div style="font-size:1.3rem;font-weight:800;color:var(--emerald-dark);margin-top:6px;">INR ${total.toFixed(2)}</div>
          <div style="font-size:0.82rem;color:var(--muted);">UPI ID: ${esc(state.settings.upiVpa)}</div>
        </div>
        <textarea rows="4" readonly style="margin-bottom:12px;">${esc(msg)}</textarea>
        <div class="btn-row" style="justify-content:flex-end;">
          <a class="btn btn-primary" href="${waUri}" target="_blank" rel="noopener">Open WhatsApp</a>
          <button class="btn" onclick="navigator.clipboard.writeText('${upiLink.replace(/'/g, "\\'")}');alert('UPI link copied!')">Copy UPI Link</button>
          <button class="btn" onclick="document.getElementById('modalBackdrop').classList.add('hidden')">Close</button>
        </div>
      `);
      renderQrInto(document.getElementById("modalUpiQr"), upiLink, 200);
    });

    document.getElementById("xConfirmBtn").addEventListener("click", async () => {
      const { exitDt, mins, total, evFee } = calc();
      if (exitDt < new Date(rec.entryTime)) return alert("Exit time cannot be earlier than entry time.");
      const method = document.getElementById("xMethod").value;
      let receiptNo;
      let finalTotal = total;

      if (dbStatus.mode === "CLOUD_MYSQL") {
        try {
          const res = await apiAction("exit", {
            recordId: rec.id,
            exitTime: exitDt.toISOString(),
            paymentMethod: method,
            lostTicket: Boolean(rec.lostTicket),
            lostTicketFee: rec.lostFee || state.settings.lostTicketFee
          });
          receiptNo = res.receiptNumber;
          finalTotal = Number(res.amount || total);
          selectedExitId = null;
        } catch (err) {
          return alert(err.message);
        }
      } else {
        rec.exitTime = exitDt.toISOString();
        rec.durationMinutes = mins;
        rec.fee = total;
        rec.status = "COMPLETED";
        const slot = state.slots.find((s) => s.id === rec.slotId);
        if (slot) slot.status = "AVAILABLE";
        const evS = state.evSessions.find((s) => s.status === "CHARGING" && s.vehicleNumber === rec.vehicleNumber);
        if (evS) {
          evS.end = rec.exitTime;
          evS.kwh = Number(((mins / 60) * 7.2).toFixed(2));
          evS.fee = evFee;
          evS.status = "COMPLETED";
        }
        receiptNo = `RCP-${Date.now().toString().slice(-8)}`;
        const receipt = {
          id: Date.now(),
          receiptNo,
          recordId: rec.id,
          vehicleNumber: rec.vehicleNumber,
          slotId: rec.slotId,
          amount: total,
          method,
          status: "SUCCESS",
          time: rec.exitTime,
          durationMinutes: mins
        };
        state.payments.unshift(receipt);
        addAudit("VEHICLE_EXIT", `Exit ${rec.vehicleNumber}, Receipt ${receiptNo}, INR ${total.toFixed(2)}`);
        selectedExitId = null;
        saveState();
      }
      renderExit(host);
      openModal(`
        <h3 style="margin-top:0;">Official Parking Receipt</h3>
        <pre style="background:var(--bg);padding:12px;border-radius:10px;border:1px solid var(--border);font-size:0.84rem;white-space:pre-wrap;">
SMART PARKING LOT MANAGEMENT SYSTEM
Receipt No   : ${esc(receiptNo)}
Vehicle No   : ${esc(rec.vehicleNumber)}
Parking Slot : ${esc(rec.slotId)}
Duration     : ${formatDuration(mins)}
Method       : ${esc(method)} (Demo)
Status       : SUCCESS
TOTAL PAID   : INR ${finalTotal.toFixed(2)}
        </pre>
        <div class="btn-row" style="justify-content:flex-end;">
          <button class="btn btn-primary" onclick="window.print()">Print Receipt</button>
          <button class="btn" onclick="document.getElementById('modalBackdrop').classList.add('hidden')">Close</button>
        </div>
      `);
    });
  }

  function openLostTicketModal(host) {
    openModal(`
      <h3 style="margin-top:0;">Lost Parking Ticket Recovery</h3>
      <form id="lostForm">
        <div class="form-row"><label>Vehicle No *</label><input id="lVeh" required /></div>
        <div class="form-row"><label>Owner Name (Verify) *</label><input id="lOwner" required /></div>
        <div class="form-row"><label>Mobile (Verify) *</label><input id="lPhone" required /></div>
        <p style="font-size:0.8rem;color:var(--muted);">Configured lost-ticket fee: &#8377;${state.settings.lostTicketFee}</p>
        <div class="btn-row" style="justify-content:flex-end;">
          <button type="submit" class="btn btn-primary">Verify &amp; Issue Replacement</button>
          <button type="button" class="btn" onclick="document.getElementById('modalBackdrop').classList.add('hidden')">Cancel</button>
        </div>
      </form>
    `);
    document.getElementById("lostForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const veh = document.getElementById("lVeh").value.trim().replace(/[\s-]+/g, "").toUpperCase();
      const owner = document.getElementById("lOwner").value.trim();
      const phone = document.getElementById("lPhone").value.trim().replace(/[\s-]+/g, "");
      if (dbStatus.mode === "CLOUD_MYSQL") {
        try {
          const res = await apiAction("lostTicket", { vehicleNumber: veh, ownerName: owner, contactNumber: phone });
          closeModal();
          selectedExitId = res.recordId;
          renderExit(host);
        } catch (err) {
          alert(err.message);
        }
        return;
      }
      const rec = state.records.find((r) => r.status === "ACTIVE" && r.vehicleNumber === veh);
      if (!rec) return alert("No active vehicle found for " + veh);
      if (rec.ownerName.toLowerCase() !== owner.toLowerCase() || rec.contactNumber !== phone) {
        return alert("Verification failed! Owner name and registered contact must match.");
      }
      rec.lostTicket = true;
      rec.lostFee = Number(state.settings.lostTicketFee);
      rec.ticketId = `RPL-${Date.now().toString().slice(-8)}`;
      addAudit("LOST_TICKET", `Replacement ticket ${rec.ticketId} for ${veh}`);
      saveState();
      closeModal();
      selectedExitId = rec.id;
      renderExit(host);
    });
  }

  function renderSlots(host) {
    host.innerHTML = `
      <div class="page-header">
        <div><h2>Smart Parking Slot Layout</h2><p>Green = Available, Red = Occupied, Orange = Reserved, Grey = Disabled</p></div>
        ${session.role === "ADMIN" ? `<button class="btn btn-primary" id="addSlotBtn">+ Add New Slot</button>` : ""}
      </div>
      <div class="card" style="margin-bottom:14px;">
        <div class="btn-row">
          <input id="slotSearch" placeholder="Search slot or vehicle..." style="max-width:240px;" />
          <select id="slotCat" style="max-width:180px;">
            <option value="ALL">All Categories</option>
            <option value="TWO_WHEELER">Two-Wheeler</option>
            <option value="CAR">Car</option>
            <option value="BUS">Bus</option>
            <option value="EV">EV Charging</option>
            <option value="VIP">VIP</option>
          </select>
        </div>
      </div>
      <div class="slot-grid" id="slotGrid"></div>`;

    const draw = () => {
      const q = document.getElementById("slotSearch").value.trim().toUpperCase();
      const cat = document.getElementById("slotCat").value;
      const grid = document.getElementById("slotGrid");
      const items = state.slots.filter((s) => {
        if (cat !== "ALL" && s.type !== cat) return false;
        const activeRec = state.records.find((r) => r.status === "ACTIVE" && r.slotId === s.id);
        if (q && !s.id.includes(q) && !(activeRec && activeRec.vehicleNumber.includes(q))) return false;
        return true;
      });
      grid.innerHTML = items.map((s) => {
        const activeRec = state.records.find((r) => r.status === "ACTIVE" && r.slotId === s.id);
        const sub = activeRec ? activeRec.vehicleNumber : s.status;
        return `<button class="slot-tile slot-${s.status}" data-slot="${s.id}">
          <b style="font-size:1.05rem;">${esc(s.id)}</b>
          <span style="font-size:0.75rem;opacity:0.9;">${esc(s.type)}</span>
          <span style="font-size:0.8rem;margin-top:4px;">${esc(sub)}</span>
        </button>`;
      }).join("");
      grid.querySelectorAll(".slot-tile").forEach((b) => {
        b.addEventListener("click", () => {
          const s = state.slots.find((x) => x.id === b.dataset.slot);
          const activeRec = state.records.find((r) => r.status === "ACTIVE" && r.slotId === s.id);
          openModal(`
            <h3 style="margin-top:0;">Slot Details: ${esc(s.id)}</h3>
            <p><b>Category:</b> ${esc(s.type)}<br><b>Status:</b> ${esc(s.status)}<br><b>Parked Vehicle:</b> ${activeRec ? esc(activeRec.vehicleNumber) + " (" + esc(activeRec.ownerName) + ")" : "None"}</p>
            <div class="btn-row" style="justify-content:flex-end;">
              ${session.role === "ADMIN" && s.status === "AVAILABLE" ? `<button class="btn" id="togSlot">Disable Slot</button>` : ""}
              ${session.role === "ADMIN" && s.status === "DISABLED" ? `<button class="btn btn-primary" id="togSlot">Enable Slot</button>` : ""}
              <button class="btn" onclick="document.getElementById('modalBackdrop').classList.add('hidden')">Close</button>
            </div>
          `);
          const tog = document.getElementById("togSlot");
          if (tog) {
            tog.addEventListener("click", async () => {
              if (dbStatus.mode === "CLOUD_MYSQL") {
                try {
                  await apiAction("slotStatus", { slotId: s.id });
                  closeModal();
                  draw();
                } catch (err) { alert(err.message); }
                return;
              }
              s.status = s.status === "AVAILABLE" ? "DISABLED" : "AVAILABLE";
              saveState();
              closeModal();
              draw();
            });
          }
        });
      });
    };

    document.getElementById("slotSearch").addEventListener("input", draw);
    document.getElementById("slotCat").addEventListener("change", draw);
    if (document.getElementById("addSlotBtn")) {
      document.getElementById("addSlotBtn").addEventListener("click", async () => {
        const num = prompt("Enter new Slot ID (e.g. CAR-13):")?.trim().toUpperCase();
        if (!num) return;
        const type = num.startsWith("EV") ? "EV" : num.startsWith("BUS") ? "BUS" : num.startsWith("TW") ? "TWO_WHEELER" : num.startsWith("VIP") ? "VIP" : "CAR";
        if (dbStatus.mode === "CLOUD_MYSQL") {
          try {
            await apiAction("addSlot", { slotId: num, slotType: type });
            draw();
          } catch (err) { alert(err.message); }
          return;
        }
        if (state.slots.some((s) => s.id === num)) return alert("Slot already exists.");
        state.slots.push({ id: num, type, status: "AVAILABLE", ev: type === "EV", vip: type === "VIP" });
        saveState();
        draw();
      });
    }
    draw();
  }

  function buildWaPhoneUrl(phone, text) {
    const d = String(phone || "").replace(/[^0-9]/g, "");
    const target = d.length === 10 ? `91${d}` : d;
    return target ? `https://wa.me/${target}?text=${encodeURIComponent(text)}` : `https://wa.me/?text=${encodeURIComponent(text)}`;
  }

  async function approveReservationById(id) {
    if (session.role !== "ADMIN") {
      alert("Only Admin can approve reservation requests.");
      return false;
    }
    const r = state.reservations.find((x) => x.id === id);
    if (!r || r.status !== "PENDING_APPROVAL") return false;
    if (dbStatus.mode === "CLOUD_MYSQL") {
      try {
        await apiAction("resApprove", { reservationId: id });
      } catch (err) {
        alert(err.message);
        return false;
      }
    } else {
      const overlap = state.reservations.some((o) =>
        o.id !== r.id && o.slotId === r.slotId && (o.status === "CONFIRMED" || o.status === "ACTIVE") &&
        o.start < r.end && o.end > r.start
      );
      if (overlap) {
        alert(`Cannot approve: slot ${r.slotId} already has an overlapping confirmed/active booking.`);
        return false;
      }
      const slot = state.slots.find((s) => s.id === r.slotId);
      if (!slot || slot.status === "DISABLED") {
        alert(`Cannot approve: slot ${r.slotId} is disabled or missing.`);
        return false;
      }
      if (slot.status === "AVAILABLE") slot.status = "RESERVED";
      r.status = "CONFIRMED";
      r.approvedBy = session.username;
      r.approvedAt = new Date().toISOString();
      addAudit("RESERVATION_APPROVE", `Approved reservation ${r.resCode || r.id} for ${r.vehicleNumber} (${r.slotId})`);
      addNotif(`Reservation ${r.resCode || r.id} (${r.vehicleNumber} -> ${r.slotId}) APPROVED by Admin.`, "INFO");
      saveState();
    }

    const ticketUrl = `${window.location.origin}/ticket?ticket=${encodeURIComponent(r.resCode || `RES-${r.id}`)}&vehicle=${encodeURIComponent(r.vehicleNumber)}&slot=${encodeURIComponent(r.slotId)}`;
    const waText = `Smart Parking Reservation APPROVED!\nReservation ID: ${r.resCode || r.id}\nVehicle: ${r.vehicleNumber}\nAssigned Slot: ${r.slotId}\nArrival: ${fmtDateTime(r.start)}\nPass: ${ticketUrl}`;
    const waHref = buildWaPhoneUrl(r.contactNumber, waText);
    openModal(`
      <h3 style="margin-top:0;color:var(--emerald-dark);">Reservation Approved</h3>
      <p>Slot <strong>${esc(r.slotId)}</strong> is now locked for <strong>${esc(r.vehicleNumber)}</strong>.</p>
      <div class="btn-row" style="margin-top:12px;">
        <a class="btn btn-primary" href="${waHref}" target="_blank" rel="noopener">Notify Customer on WhatsApp</a>
        <button class="btn" id="closeApprModal">Close</button>
      </div>
    `);
    document.getElementById("closeApprModal").addEventListener("click", closeModal);
    return true;
  }

  async function rejectReservationById(id) {
    if (session.role !== "ADMIN") {
      alert("Only Admin can reject reservation requests.");
      return false;
    }
    const r = state.reservations.find((x) => x.id === id);
    if (!r || r.status !== "PENDING_APPROVAL") return false;
    if (dbStatus.mode === "CLOUD_MYSQL") {
      try {
        await apiAction("resReject", { reservationId: id });
        return true;
      } catch (err) {
        alert(err.message);
        return false;
      }
    }
    r.status = "REJECTED";
    r.rejectedBy = session.username;
    addAudit("RESERVATION_REJECT", `Rejected reservation ${r.resCode || r.id} for ${r.vehicleNumber}`);
    addNotif(`Reservation ${r.resCode || r.id} (${r.vehicleNumber}) REJECTED by Admin.`, "WARNING");
    saveState();
    return true;
  }

  function openApprovalPrompt(r) {
    openModal(`
      <h3 style="margin-top:0;">Incoming Reservation Request</h3>
      <p style="color:var(--muted);margin-top:0;">Review customer request before reserving the slot:</p>
      <div class="card" style="margin-bottom:12px;padding:12px;">
        <div><strong>Code:</strong> ${esc(r.resCode || `#${r.id}`)}</div>
        <div><strong>Vehicle:</strong> ${esc(r.vehicleNumber)} (${esc(r.vehicleType)})</div>
        <div><strong>Owner:</strong> ${esc(r.ownerName)} ${r.contactNumber ? `(${esc(r.contactNumber)})` : ""}</div>
        <div><strong>Requested Slot:</strong> ${esc(r.slotId)}</div>
        <div><strong>Window:</strong> ${esc(fmtDateTime(r.start))} &rarr; ${esc(fmtDateTime(r.end))}</div>
      </div>
      <div class="btn-row">
        <button class="btn btn-primary" id="modalApproveBtn">Approve &amp; Reserve Slot</button>
        <button class="btn btn-danger" id="modalRejectBtn">Reject Request</button>
        <button class="btn" id="modalDismissBtn">Later</button>
      </div>
    `);
    document.getElementById("modalApproveBtn").addEventListener("click", async () => {
      closeModal();
      await approveReservationById(r.id);
      navigate("reservations");
    });
    document.getElementById("modalRejectBtn").addEventListener("click", async () => {
      closeModal();
      await rejectReservationById(r.id);
      navigate("reservations");
    });
    document.getElementById("modalDismissBtn").addEventListener("click", closeModal);
  }

  function renderReservations(host) {
    if (dbStatus.mode !== "CLOUD_MYSQL") state = loadState();
    const isAdmin = session.role === "ADMIN";
    const pendingCount = state.reservations.filter((r) => r.status === "PENDING_APPROVAL").length;
    const reserveUrl = `${window.location.origin}/reserve`;
    host.innerHTML = `
      <div class="page-header">
        <div><h2>Advance Parking Reservations</h2><p>Customer requests require Admin approval before locking slots</p></div>
        <button class="btn" id="copyReserveUrlBtn">Copy User Booking Link (/reserve)</button>
      </div>
      ${pendingCount > 0 ? `<div class="card" style="margin-bottom:14px;border-left:4px solid #d97706;background:rgba(245,158,11,0.12);"><strong>${pendingCount} Pending Reservation Request(s)</strong> awaiting Admin approval.</div>` : ""}
      <form id="resForm" class="card" style="margin-bottom:14px;">
        <div class="two-col">
          <div>
            <div class="form-row"><label>Vehicle No *</label><input id="rVeh" placeholder="TN01AB1234" required /></div>
            <div class="form-row"><label>Category *</label><select id="rType">${Object.entries(CATEGORIES).map(([k, v]) => `<option value="${k}">${v.label}</option>`).join("")}</select></div>
            <div class="form-row"><label>Owner Name *</label><input id="rOwner" required /></div>
            <div class="form-row"><label>Contact Mobile</label><input id="rPhone" placeholder="10-digit mobile" /></div>
          </div>
          <div>
            <div class="form-row"><label>Slot *</label><select id="rSlot">${state.slots.filter((s) => s.status === "AVAILABLE").map((s) => `<option value="${s.id}">${s.id} (${s.type})</option>`).join("")}</select></div>
            <div class="form-row"><label>Arrival *</label><input id="rStart" type="datetime-local" value="${toLocalInputValue(new Date(Date.now() + 900000))}" required /></div>
            <div class="form-row"><label>Departure *</label><input id="rEnd" type="datetime-local" value="${toLocalInputValue(new Date(Date.now() + 7200000))}" required /></div>
            <div class="form-row"><label>Approval Mode</label><label style="display:flex;align-items:center;gap:6px;font-weight:400;"><input id="rPending" type="checkbox" ${isAdmin ? "" : "checked disabled"} /> Submit as Pending Request (Admin Approval)</label></div>
          </div>
        </div>
        <button type="submit" class="btn btn-primary">${isAdmin ? "Create Reservation" : "Send Reservation Request to Admin"}</button>
      </form>
      <div class="card">
        <table><thead><tr><th>Code</th><th>Vehicle</th><th>Owner / Mobile</th><th>Slot</th><th>Arrival</th><th>Departure</th><th>Status</th><th>Actions</th></tr></thead><tbody>
          ${state.reservations.length ? state.reservations.map((r) => {
            let actions = "-";
            if (r.status === "PENDING_APPROVAL") {
              actions = isAdmin
                ? `<button class="btn btn-primary" data-approve="${r.id}">Approve</button> <button class="btn btn-danger" data-reject="${r.id}">Reject</button>`
                : `<span style="color:#d97706;font-weight:600;">Awaiting Admin</span>`;
            } else if (r.status === "CONFIRMED") {
              actions = `<button class="btn btn-primary" data-checkin="${r.id}">Check-In</button> <button class="btn" data-wares="${r.id}">WhatsApp</button> <button class="btn btn-danger" data-cancel="${r.id}">Cancel</button>`;
            }
            return `
            <tr>
              <td>${esc(r.resCode || `#${r.id.toString().slice(-5)}`)}</td>
              <td>${esc(r.vehicleNumber)}</td>
              <td>${esc(r.ownerName)}${r.contactNumber ? `<br><small style="color:var(--muted)">${esc(r.contactNumber)}</small>` : ""}</td>
              <td>${esc(r.slotId)}</td>
              <td>${esc(fmtDateTime(r.start))}</td>
              <td>${esc(fmtDateTime(r.end))}</td>
              <td>${esc(r.status)}</td>
              <td>${actions}</td>
            </tr>`;
          }).join("") : `<tr><td colspan="8" style="color:var(--muted)">No reservations yet.</td></tr>`}
        </tbody></table>
      </div>`;

    document.getElementById("copyReserveUrlBtn").addEventListener("click", () => {
      navigator.clipboard.writeText(reserveUrl);
      alert("Customer Reservation Booking Link copied:\n" + reserveUrl);
    });

    document.getElementById("resForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const slotId = document.getElementById("rSlot").value;
      const start = new Date(document.getElementById("rStart").value).toISOString();
      const end = new Date(document.getElementById("rEnd").value).toISOString();
      if (end <= start) return alert("Departure must be after arrival.");
      const pendingOnly = !isAdmin || document.getElementById("rPending").checked;
      const vehNo = document.getElementById("rVeh").value.trim().toUpperCase();
      if (dbStatus.mode === "CLOUD_MYSQL") {
        try {
          await apiAction("resCreate", {
            vehicleNumber: vehNo,
            vehicleType: document.getElementById("rType").value,
            ownerName: document.getElementById("rOwner").value.trim(),
            contactNumber: document.getElementById("rPhone").value.trim() || "9876543210",
            slotId,
            start,
            end,
            pendingOnly
          });
          renderReservations(host);
        } catch (err) { alert(err.message); }
        return;
      }
      const overlap = state.reservations.some((r) => r.slotId === slotId && (r.status === "CONFIRMED" || r.status === "ACTIVE") && r.start < end && r.end > start);
      if (overlap) return alert("Slot already has an overlapping reservation.");
      const resCode = `RES-${Date.now().toString().slice(-6)}`;
      if (!pendingOnly) {
        const slot = state.slots.find((s) => s.id === slotId);
        if (slot) slot.status = "RESERVED";
      }
      state.reservations.unshift({
        id: Date.now(),
        resCode,
        vehicleNumber: vehNo,
        vehicleType: document.getElementById("rType").value,
        ownerName: document.getElementById("rOwner").value.trim(),
        contactNumber: document.getElementById("rPhone").value.trim(),
        slotId, start, end,
        status: pendingOnly ? "PENDING_APPROVAL" : "CONFIRMED"
      });
      if (pendingOnly) {
        addNotif(`Reservation request ${resCode} (${vehNo} -> ${slotId}) submitted for Admin approval.`, "WARNING");
        addAudit("RESERVATION_REQUEST", `Submitted reservation request ${resCode} (${vehNo})`);
      } else {
        addAudit("RESERVATION_CREATE", `Created confirmed reservation ${resCode} (${vehNo})`);
      }
      saveState();
      renderReservations(host);
    });

    host.querySelectorAll("[data-approve]").forEach((b) => {
      b.addEventListener("click", async () => {
        if (await approveReservationById(Number(b.dataset.approve))) renderReservations(host);
      });
    });

    host.querySelectorAll("[data-reject]").forEach((b) => {
      b.addEventListener("click", async () => {
        if (await rejectReservationById(Number(b.dataset.reject))) renderReservations(host);
      });
    });

    host.querySelectorAll("[data-wares]").forEach((b) => {
      b.addEventListener("click", () => {
        const r = state.reservations.find((x) => x.id === Number(b.dataset.wares));
        if (!r) return;
        const ticketUrl = `${window.location.origin}/ticket?ticket=${encodeURIComponent(r.resCode || `RES-${r.id}`)}&vehicle=${encodeURIComponent(r.vehicleNumber)}&slot=${encodeURIComponent(r.slotId)}`;
        const txt = `Smart Parking Reservation Confirmed!\nReservation ID: ${r.resCode || r.id}\nVehicle: ${r.vehicleNumber}\nSlot: ${r.slotId}\nArrival: ${fmtDateTime(r.start)}\nPass: ${ticketUrl}`;
        window.open(buildWaPhoneUrl(r.contactNumber, txt), "_blank", "noopener");
      });
    });

    host.querySelectorAll("[data-cancel]").forEach((b) => {
      b.addEventListener("click", async () => {
        const id = Number(b.dataset.cancel);
        if (dbStatus.mode === "CLOUD_MYSQL") {
          try {
            await apiAction("resCancel", { reservationId: id });
            renderReservations(host);
          } catch (err) { alert(err.message); }
          return;
        }
        const r = state.reservations.find((x) => x.id === id);
        if (r) {
          r.status = "CANCELLED";
          const slot = state.slots.find((s) => s.id === r.slotId);
          if (slot && slot.status === "RESERVED") slot.status = "AVAILABLE";
          saveState();
          renderReservations(host);
        }
      });
    });

    host.querySelectorAll("[data-checkin]").forEach((b) => {
      b.addEventListener("click", async () => {
        const id = Number(b.dataset.checkin);
        if (dbStatus.mode === "CLOUD_MYSQL") {
          try {
            await apiAction("resCheckin", { reservationId: id });
            renderReservations(host);
          } catch (err) { alert(err.message); }
          return;
        }
        const r = state.reservations.find((x) => x.id === id);
        if (!r) return;
        const slot = state.slots.find((s) => s.id === r.slotId);
        if (slot) slot.status = "OCCUPIED";
        r.status = "ACTIVE";
        const rate = state.rates[r.vehicleType];
        state.records.unshift({
          id: Date.now(),
          ticketId: `TKT-${Date.now().toString().slice(-8)}`,
          vehicleNumber: r.vehicleNumber,
          vehicleType: r.vehicleType,
          ownerName: r.ownerName,
          contactNumber: r.contactNumber || "9876543210",
          slotId: r.slotId,
          entryTime: new Date().toISOString(),
          exitTime: null,
          durationMinutes: 0,
          rateBlockMinutes: rate.mins,
          firstRate: rate.first,
          extraRate: rate.extra,
          fee: 0,
          status: "ACTIVE"
        });
        saveState();
        renderReservations(host);
      });
    });
  }

  function renderQrTickets(host) {
    const active = state.records.filter((r) => r.status === "ACTIVE");
    host.innerHTML = `
      <div class="page-header"><div><h2>QR Digital Tickets &amp; Mobile Logs</h2><p>Active QR tickets and WhatsApp/UPI dispatch records</p></div></div>
      <div class="two-col">
        <div class="card">
          <h3>Active Tickets</h3>
          <table><thead><tr><th>Ticket ID</th><th>Vehicle</th><th>Slot</th><th>View QR</th></tr></thead><tbody>
            ${active.length ? active.map((r) => {
              const url = `/ticket?ticket=${encodeURIComponent(r.ticketId)}&vehicle=${encodeURIComponent(r.vehicleNumber)}&slot=${encodeURIComponent(r.slotId)}`;
              return `<tr><td>${esc(r.ticketId)}</td><td>${esc(r.vehicleNumber)}</td><td>${esc(r.slotId)}</td><td><a class="btn" href="${url}" target="_blank" rel="noopener">Open QR</a></td></tr>`;
            }).join("") : `<tr><td colspan="4" style="color:var(--muted)">No active tickets.</td></tr>`}
          </tbody></table>
        </div>
        <div class="card">
          <h3>Mobile Message &amp; UPI Link Logs</h3>
          <table><thead><tr><th>Vehicle</th><th>Mobile</th><th>Channel</th><th>Time</th></tr></thead><tbody>
            ${state.messages.length ? state.messages.slice(0, 20).map((m) => `<tr><td>${esc(m.vehicleNumber)}</td><td>${esc(m.mobile)}</td><td>${esc(m.channel)}</td><td>${esc(fmtDateTime(m.time))}</td></tr>`).join("") : `<tr><td colspan="4" style="color:var(--muted)">No messages dispatched yet.</td></tr>`}
          </tbody></table>
        </div>
      </div>`;
  }

  function renderEvParking(host) {
    const evSlots = state.slots.filter((s) => s.ev);
    host.innerHTML = `
      <div class="page-header"><div><h2>Electric Vehicle (EV) Parking</h2><p>Dedicated EV charging bays and software-simulated 7.2 kW AC charging sessions</p></div></div>
      <div class="two-col">
        <div class="card">
          <h3>EV Slots (${evSlots.filter((s) => s.status === "AVAILABLE").length} / ${evSlots.length} Available)</h3>
          <table><thead><tr><th>Slot</th><th>Status</th></tr></thead><tbody>
            ${evSlots.map((s) => `<tr><td>${esc(s.id)}</td><td>${esc(s.status)}</td></tr>`).join("")}
          </tbody></table>
        </div>
        <div class="card">
          <h3>Charging Sessions (Simulated)</h3>
          <table><thead><tr><th>Vehicle</th><th>Slot</th><th>kWh</th><th>Fee</th><th>Status</th></tr></thead><tbody>
            ${state.evSessions.length ? state.evSessions.map((e) => `<tr><td>${esc(e.vehicleNumber)}</td><td>${esc(e.slotId)}</td><td>${e.kwh}</td><td>&#8377;${e.fee}</td><td>${esc(e.status)}</td></tr>`).join("") : `<tr><td colspan="5" style="color:var(--muted)">No EV charging sessions yet.</td></tr>`}
          </tbody></table>
        </div>
      </div>`;
  }

  function renderHistory(host) {
    host.innerHTML = `
      <div class="page-header"><div><h2>Parking Transaction History</h2><p>Searchable archive of active and completed parking stays</p></div></div>
      <div class="card">
        <input id="hSearch" placeholder="Search by vehicle number or ticket ID..." style="max-width:320px;margin-bottom:12px;" />
        <table><thead><tr><th>Ticket</th><th>Vehicle</th><th>Category</th><th>Slot</th><th>Entry</th><th>Exit</th><th>Duration</th><th>Fee</th><th>Status</th></tr></thead>
        <tbody id="hBody"></tbody></table>
      </div>`;
    const draw = () => {
      const q = document.getElementById("hSearch").value.trim().toUpperCase();
      const rows = state.records.filter((r) => !q || r.vehicleNumber.includes(q) || r.ticketId.toUpperCase().includes(q));
      document.getElementById("hBody").innerHTML = rows.length ? rows.map((r) => `
        <tr><td>${esc(r.ticketId)}</td><td>${esc(r.vehicleNumber)}</td><td>${esc(CATEGORIES[r.vehicleType].label)}</td><td>${esc(r.slotId)}</td><td>${esc(fmtDateTime(r.entryTime))}</td><td>${esc(fmtDateTime(r.exitTime))}</td><td>${formatDuration(r.durationMinutes)}</td><td>&#8377;${Number(r.fee || 0).toFixed(2)}</td><td>${esc(r.status)}</td></tr>`
      ).join("") : `<tr><td colspan="9" style="color:var(--muted)">No matching records.</td></tr>`;
    };
    document.getElementById("hSearch").addEventListener("input", draw);
    draw();
  }

  function renderPayments(host) {
    host.innerHTML = `
      <div class="page-header"><div><h2>Payments &amp; Receipts</h2><p>Demonstration payment ledger</p></div></div>
      <div class="card">
        <table><thead><tr><th>Receipt No</th><th>Vehicle</th><th>Slot</th><th>Method</th><th>Status</th><th>Amount</th><th>Time</th></tr></thead><tbody>
          ${state.payments.length ? state.payments.map((p) => `<tr><td>${esc(p.receiptNo)}</td><td>${esc(p.vehicleNumber)}</td><td>${esc(p.slotId)}</td><td>${esc(p.method)}</td><td>${esc(p.status)}</td><td>&#8377;${p.amount.toFixed(2)}</td><td>${esc(fmtDateTime(p.time))}</td></tr>`).join("") : `<tr><td colspan="7" style="color:var(--muted)">No payments recorded yet.</td></tr>`}
        </tbody></table>
      </div>`;
  }

  function renderAnalytics(host) {
    const totalRev = state.payments.filter((p) => p.status === "SUCCESS").reduce((s, p) => s + p.amount, 0);
    const completed = state.records.filter((r) => r.status === "COMPLETED");
    const avgDur = completed.length ? completed.reduce((s, r) => s + r.durationMinutes, 0) / completed.length : 0;

    host.innerHTML = `
      <div class="page-header">
        <div><h2>Smart Analytics &amp; Reports</h2><p>Live operational metrics and downloadable CSV / printable reports</p></div>
        <div class="btn-row">
          <button class="btn btn-primary" id="csvExportBtn">Export Parking CSV</button>
          <button class="btn" onclick="window.print()">Print Report</button>
        </div>
      </div>
      <div class="kpi-grid">
        <div class="kpi-card"><div class="kpi-top"><span>Total Revenue</span></div><div class="kpi-val">&#8377;${totalRev.toFixed(2)}</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Total Visits</span></div><div class="kpi-val">${state.records.length}</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Average Duration</span></div><div class="kpi-val">${formatDuration(avgDur)}</div></div>
        <div class="kpi-card"><div class="kpi-top"><span>Total Payments</span></div><div class="kpi-val">${state.payments.length}</div></div>
      </div>
      <div class="card">
        <h3>Vehicle Category Breakdown</h3>
        <table><thead><tr><th>Category</th><th>Visits</th><th>Revenue</th></tr></thead><tbody>
          ${Object.entries(CATEGORIES).map(([k, v]) => {
            const recs = state.records.filter((r) => r.vehicleType === k);
            const rev = recs.reduce((s, r) => s + (r.fee || 0), 0);
            return `<tr><td>${v.label}</td><td>${recs.length}</td><td>&#8377;${rev.toFixed(2)}</td></tr>`;
          }).join("")}
        </tbody></table>
      </div>`;

    document.getElementById("csvExportBtn").addEventListener("click", () => {
      const lines = [["Ticket", "Vehicle", "Category", "Slot", "Entry", "Exit", "Duration(m)", "Fee", "Status"].join(",")];
      state.records.forEach((r) => {
        lines.push([r.ticketId, r.vehicleNumber, r.vehicleType, r.slotId, r.entryTime, r.exitTime || "", r.durationMinutes, r.fee, r.status].map((v) => `"${String(v).replace(/"/g, '""')}"`).join(","));
      });
      const blob = new Blob([lines.join("\n")], { type: "text/csv" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = "smart_parking_report.csv";
      a.click();
    });
  }

  function renderEmployees(host) {
    if (session.role !== "ADMIN") {
      host.innerHTML = `<div class="card"><h3>Access Restricted</h3><p>Only Administrators can manage employees or view security audit logs.</p></div>`;
      return;
    }
    host.innerHTML = `
      <div class="page-header"><div><h2>Employee Management &amp; Audit Logs</h2><p>Manage parking operators and review operational audit trail</p></div></div>
      <div class="two-col">
        <div class="card">
          <h3>Parking Staff</h3>
          <table><thead><tr><th>Name</th><th>Username</th><th>Role</th><th>Status</th></tr></thead><tbody>
            ${state.employees.map((e) => `<tr><td>${esc(e.name)}</td><td>${esc(e.username)}</td><td>${esc(e.role)}</td><td>${esc(e.status)}</td></tr>`).join("")}
          </tbody></table>
        </div>
        <div class="card">
          <h3>Audit Logs</h3>
          <table><thead><tr><th>Actor</th><th>Action</th><th>Description</th></tr></thead><tbody>
            ${state.auditLogs.slice(0, 20).map((l) => `<tr><td>${esc(l.actor)}</td><td>${esc(l.action)}</td><td>${esc(l.description)}</td></tr>`).join("")}
          </tbody></table>
        </div>
      </div>`;
  }

  function renderSettings(host) {
    const isAdmin = session.role === "ADMIN";
    host.innerHTML = `
      <div class="page-header"><div><h2>System Settings &amp; Tariff Configuration</h2><p>Configure receiving UPI ID, default tariff time blocks, fees, and portal preferences</p></div></div>
      <form id="settingsForm" class="two-col">
        <div class="card">
          <h3 style="margin-top:0;">Operational &amp; UPI Settings</h3>
          <div class="form-row"><label>Merchant UPI ID (VPA)</label><input id="sUpi" value="${esc(state.settings.upiVpa)}" ${isAdmin ? "" : "disabled"} /></div>
          <div class="form-row"><label>UPI Payee Name</label><input id="sPayee" value="${esc(state.settings.upiPayee)}" ${isAdmin ? "" : "disabled"} /></div>
          <div class="form-row"><label>Online QR Portal URL</label><input id="sPortal" value="${esc(state.settings.qrPortalUrl)}" ${isAdmin ? "" : "disabled"} /></div>
          <div class="form-row"><label>EV Rate (INR/hr)</label><input id="sEv" type="number" value="${state.settings.evHourlyRate}" ${isAdmin ? "" : "disabled"} /></div>
          <div class="form-row"><label>Lost Ticket Fee (INR)</label><input id="sLost" type="number" value="${state.settings.lostTicketFee}" ${isAdmin ? "" : "disabled"} /></div>
          <div class="btn-row">
            ${isAdmin ? `<button type="submit" class="btn btn-primary">Save Settings</button>` : ""}
            <button type="button" id="resetDemoBtn" class="btn btn-danger">Reset Web Demo Data</button>
          </div>
        </div>
        <div class="card">
          <h3 style="margin-top:0;">Default Tariff Rates &amp; Time Block</h3>
          <table><thead><tr><th>Category</th><th>Mins</th><th>1st &#8377;</th><th>Extra &#8377;</th></tr></thead><tbody>
            ${Object.entries(CATEGORIES).map(([k, v]) => `
              <tr>
                <td>${v.label}</td>
                <td><input data-rate-mins="${k}" type="number" min="1" value="${state.rates[k].mins}" ${isAdmin ? "" : "disabled"} /></td>
                <td><input data-rate-first="${k}" type="number" min="0" value="${state.rates[k].first}" ${isAdmin ? "" : "disabled"} /></td>
                <td><input data-rate-extra="${k}" type="number" min="0" value="${state.rates[k].extra}" ${isAdmin ? "" : "disabled"} /></td>
              </tr>`).join("")}
          </tbody></table>
        </div>
      </form>`;

    document.getElementById("settingsForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      if (!isAdmin) return;
      const newSettings = {
        ...state.settings,
        upiVpa: document.getElementById("sUpi").value.trim(),
        upiPayee: document.getElementById("sPayee").value.trim(),
        qrPortalUrl: document.getElementById("sPortal").value.trim(),
        evHourlyRate: Number(document.getElementById("sEv").value),
        lostTicketFee: Number(document.getElementById("sLost").value)
      };
      const newRates = {};
      Object.keys(CATEGORIES).forEach((k) => {
        newRates[k] = {
          mins: Number(host.querySelector(`[data-rate-mins="${k}"]`).value),
          first: Number(host.querySelector(`[data-rate-first="${k}"]`).value),
          extra: Number(host.querySelector(`[data-rate-extra="${k}"]`).value)
        };
      });
      if (dbStatus.mode === "CLOUD_MYSQL") {
        try {
          await apiAction("saveSettings", { settings: newSettings, rates: newRates });
          alert("Settings & Tariffs saved to Cloud MySQL.");
          renderSettings(host);
        } catch (err) {
          alert(err.message);
        }
        return;
      }
      state.settings = newSettings;
      state.rates = newRates;
      addAudit("SETTINGS_UPDATE", "Updated web portal settings & tariffs");
      saveState();
      alert("Settings saved.");
    });

    document.getElementById("resetDemoBtn").addEventListener("click", () => {
      if (!confirm("Reset all demo data in browser storage?")) return;
      state = defaultState();
      saveState();
      navigate("settings");
    });
  }
})();

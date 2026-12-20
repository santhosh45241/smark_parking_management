const { ensureSchema, isDbConfigured, verifyPassword, createToken, sendJson, readBody } = require("./_lib/db");

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    return sendJson(res, 405, { error: "Method not allowed" });
  }
  if (!isDbConfigured()) {
    return sendJson(res, 503, { error: "Cloud MySQL is not configured on Vercel." });
  }

  try {
    const { username, password } = await readBody(req);
    const uname = String(username || "").trim();
    const pwd = String(password || "");
    if (!uname || !pwd) {
      return sendJson(res, 400, { error: "Username and password are required." });
    }

    const pool = await ensureSchema();

    const [admins] = await pool.query(
      "SELECT admin_id, username, password_hash, role, account_status FROM admins WHERE username = ? LIMIT 1",
      [uname]
    );
    if (admins.length > 0) {
      const a = admins[0];
      if (a.account_status !== "ACTIVE") {
        return sendJson(res, 403, { error: "Administrator account is deactivated." });
      }
      if (!verifyPassword(pwd, a.password_hash)) {
        return sendJson(res, 401, { error: "Invalid username or password." });
      }
      const user = {
        username: a.username,
        displayName: `Administrator (${a.username})`,
        role: "ADMIN",
        employeeId: null
      };
      await pool.query(
        "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (NULL, ?, 'LOGIN', 'Signed in via Vercel Web Portal')",
        [a.username]
      );
      return sendJson(res, 200, { token: createToken(user), user });
    }

    const [emps] = await pool.query(
      "SELECT employee_id, employee_name, username, password_hash, role, account_status FROM employees WHERE username = ? LIMIT 1",
      [uname]
    );
    if (emps.length > 0) {
      const e = emps[0];
      if (e.account_status !== "ACTIVE") {
        return sendJson(res, 403, { error: "Account is deactivated. Contact administrator." });
      }
      if (!verifyPassword(pwd, e.password_hash)) {
        return sendJson(res, 401, { error: "Invalid username or password." });
      }
      const user = {
        username: e.username,
        displayName: `${e.employee_name} (${e.username})`,
        role: e.role === "ADMIN" ? "ADMIN" : "OPERATOR",
        employeeId: e.employee_id
      };
      await pool.query(
        "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, 'LOGIN', 'Signed in via Vercel Web Portal')",
        [e.employee_id, e.username]
      );
      return sendJson(res, 200, { token: createToken(user), user });
    }

    return sendJson(res, 401, { error: "Invalid username or password." });
  } catch (err) {
    return sendJson(res, 500, { error: err.message || "Authentication failed" });
  }
};

const { isDbConfigured, ensureSchema, sendJson } = require("./_lib/db");

module.exports = async function handler(req, res) {
  if (!isDbConfigured()) {
    return sendJson(res, 200, {
      configured: false,
      connected: false,
      mode: "DEMO_LOCAL",
      message: "Set MYSQL_URL (or MYSQL_HOST/MYSQL_USER/MYSQL_PASSWORD/MYSQL_DATABASE) in Vercel Environment Variables to enable live Cloud MySQL sync."
    });
  }

  try {
    const pool = await ensureSchema();
    await pool.query("SELECT 1");
    return sendJson(res, 200, {
      configured: true,
      connected: true,
      mode: "CLOUD_MYSQL"
    });
  } catch (err) {
    return sendJson(res, 500, {
      configured: true,
      connected: false,
      mode: "ERROR",
      error: err.message || "Database connection failed"
    });
  }
};

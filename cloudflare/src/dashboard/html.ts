export function renderObservabilityDashboardHtml(): string {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>Mnemo Observability — Aggregate Intelligence</title>
<style>
  :root {
    --bg: #f6f4ff;
    --surface: #ffffff;
    --surface-elevated: #efeafc;
    --border: #e4e0f7;
    --text: #241b4b;
    --muted: #6f6a8f;
    --primary: #7c5cff;
    --secondary: #c77dff;
    --accent: #ff8fb8;
    --emerald: #16a34a;
    --rose: #e11d48;
  }
  @media (prefers-color-scheme: dark) {
    :root {
      --bg: #141122;
      --surface: #1d1830;
      --surface-elevated: #282142;
      --border: #39305c;
      --text: #f4f1ff;
      --muted: #b3abd0;
      --primary: #9d85ff;
    }
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
    background: var(--bg);
    color: var(--text);
    min-height: 100vh;
    padding: 20px;
  }
  .wrap { max-width: 1280px; margin: 0 auto; display: flex; flex-direction: column; gap: 16px; }
  header {
    display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px;
    padding: 18px 22px; border-radius: 22px;
    background: var(--surface); border: 1px solid var(--border);
  }
  .brand h1 { font-size: 1.25rem; font-weight: 700; color: var(--text); }
  .brand p { font-size: 0.82rem; color: var(--muted); margin-top: 4px; }
  .privacy-banner {
    padding: 12px 18px; border-radius: 16px; font-size: 0.83rem; font-weight: 500;
    background: var(--surface-elevated); border: 1px solid var(--border); color: var(--text);
  }
  .controls { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
  .pill-group { display: inline-flex; background: var(--surface-elevated); border-radius: 999px; padding: 3px; border: 1px solid var(--border); }
  .pill {
    border: none; background: transparent; color: var(--muted); font-size: 0.78rem; font-weight: 600;
    padding: 6px 12px; border-radius: 999px; cursor: pointer;
  }
  .pill.active { background: var(--primary); color: #ffffff; }
  .conn {
    display: inline-flex; align-items: center; gap: 7px; font-size: 0.78rem; font-weight: 600;
    padding: 6px 12px; border-radius: 999px; border: 1px solid var(--border); background: var(--surface);
  }
  .dot { width: 8px; height: 8px; border-radius: 50%; background: var(--emerald); }
  .dot.reconnecting { background: #d97706; }
  .dot.disconnected { background: var(--rose); }
  .grid-kpi { display: grid; grid-template-columns: repeat(auto-fit, minmax(175px, 1fr)); gap: 12px; }
  .card {
    background: var(--surface); border: 1px solid var(--border);
    border-radius: 20px; padding: 16px;
  }
  .kpi-label { font-size: 0.72rem; text-transform: uppercase; letter-spacing: 0.05em; color: var(--muted); font-weight: 600; }
  .kpi-val { font-size: 1.5rem; font-weight: 700; margin-top: 6px; font-variant-numeric: tabular-nums; }
  .kpi-sub { font-size: 0.75rem; color: var(--muted); margin-top: 4px; }
  .pri { color: var(--primary); }
  .emerald { color: var(--emerald); }
  .rose { color: var(--rose); }
  .grid-charts { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 14px; }
  .card-title { font-size: 0.9rem; font-weight: 700; margin-bottom: 10px; display: flex; justify-content: space-between; align-items: center; }
  .chart-box { width: 100%; height: 170px; position: relative; }
  svg.chart { width: 100%; height: 100%; overflow: visible; }
  .grid-bottom { display: grid; grid-template-columns: 1fr 1.2fr; gap: 14px; }
  @media (max-width: 960px) { .grid-bottom { grid-template-columns: 1fr; } }
  table { width: 100%; border-collapse: collapse; font-size: 0.8rem; }
  th, td { text-align: left; padding: 8px 6px; border-bottom: 1px solid var(--border); }
  th { color: var(--muted); font-weight: 600; font-size: 0.72rem; text-transform: uppercase; }
  .badge { display: inline-block; padding: 2px 8px; border-radius: 999px; font-size: 0.7rem; font-weight: 600; }
  .b-ok { background: rgba(22,163,74,0.12); color: var(--emerald); }
  .b-err { background: rgba(225,29,72,0.12); color: var(--rose); }
  .b-http { background: rgba(124,92,255,0.14); color: var(--primary); }
  .b-loc { background: var(--surface-elevated); color: var(--muted); }
  .empty { color: var(--muted); font-size: 0.84rem; text-align: center; padding: 34px 12px; }
  .logs-scroll { max-height: 310px; overflow-y: auto; }
</style>
</head>
<body>
<div class="wrap">
  <header>
    <div class="brand">
      <h1>Mnemo Observability — Aggregate Intelligence</h1>
      <p id="metaSub">Zero-PII opt-in aggregate telemetry · Last updated: —</p>
    </div>
    <div class="controls">
      <div class="pill-group" id="windowGroup">
        <button class="pill" data-win="1m">1m</button>
        <button class="pill" data-win="5m">5m</button>
        <button class="pill active" data-win="15m">15m</button>
        <button class="pill" data-win="1h">1h</button>
        <button class="pill" data-win="24h">24h</button>
      </div>
      <div class="conn"><span class="dot" id="connDot"></span><span id="connText">Connecting…</span></div>
    </div>
  </header>

  <div class="privacy-banner">
    Your private information never leaves your device. This dashboard displays strictly anonymous, coarse-bucketed aggregate metrics only.
  </div>

  <section class="grid-kpi">
    <div class="card"><div class="kpi-label">HTTP Requests / Min</div><div class="kpi-val pri" id="kRpm">—</div><div class="kpi-sub" id="kOpsMin">All Ops/min: —</div></div>
    <div class="card"><div class="kpi-label">Total Cloud Requests</div><div class="kpi-val" id="kHttpTotal">—</div><div class="kpi-sub" id="kTotalAll">Local + Cloud: —</div></div>
    <div class="card"><div class="kpi-label">Successful</div><div class="kpi-val emerald" id="kSuccess">—</div><div class="kpi-sub" id="kHttpSucc">HTTP OK: —</div></div>
    <div class="card"><div class="kpi-label">Failed</div><div class="kpi-val rose" id="kFailed">—</div><div class="kpi-sub" id="kHttpFail">HTTP Fail: —</div></div>
    <div class="card"><div class="kpi-label">Error Rate</div><div class="kpi-val" id="kErrRate">—</div><div class="kpi-sub" id="kHttpErr">HTTP err rate: —</div></div>
    <div class="card"><div class="kpi-label">Avg Latency</div><div class="kpi-val pri" id="kAvgLat">—</div><div class="kpi-sub" id="kHttpAvg">HTTP avg: —</div></div>
    <div class="card"><div class="kpi-label">P95 Latency</div><div class="kpi-val emerald" id="kP95Lat">—</div><div class="kpi-sub" id="kHttpP95">HTTP P95: —</div></div>
    <div class="card"><div class="kpi-label">D1 Encrypted Archives</div><div class="kpi-val pri" id="kSyncCount">—</div><div class="kpi-sub" id="kSyncSub">Zero plaintext stored</div></div>
  </section>

  <section class="grid-charts">
    <div class="card">
      <div class="card-title"><span>Operations Over Time (Cloud vs Local)</span><span class="kpi-sub">Violet: Cloud · Pink: Local</span></div>
      <div class="chart-box" id="chartTraffic"><div class="empty">No Data</div></div>
    </div>
    <div class="card">
      <div class="card-title"><span>Success vs Failed Outcomes</span><span class="kpi-sub">Green: OK · Rose: Fail</span></div>
      <div class="chart-box" id="chartOutcome"><div class="empty">No Data</div></div>
    </div>
    <div class="card">
      <div class="card-title"><span>Latency Trend (Avg ms)</span><span class="kpi-sub">Coarse aggregate ms</span></div>
      <div class="chart-box" id="chartLatency"><div class="empty">No Data</div></div>
    </div>
  </section>

  <section class="grid-bottom">
    <div class="card">
      <div class="card-title"><span>Operations Breakdown</span><span class="kpi-sub" id="opCountSub">—</span></div>
      <div class="logs-scroll" id="breakdownBox"><div class="empty">No Data</div></div>
    </div>
    <div class="card">
      <div class="card-title"><span>Aggregate Event Categories</span><span class="kpi-sub" id="errPanelSub">Errors: 0</span></div>
      <div class="logs-scroll" id="logsBox"><div class="empty">No Data</div></div>
    </div>
  </section>
</div>

<script>
(() => {
  let activeWindow = "15m";
  const authHeader = new URLSearchParams(location.search).get("token");
  const reqHeaders = authHeader ? { "Authorization": "Bearer " + authHeader } : {};

  document.querySelectorAll("#windowGroup .pill").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("#windowGroup .pill").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      activeWindow = btn.dataset.win || "15m";
      refresh();
    });
  });

  function setConn(state) {
    const dot = document.getElementById("connDot");
    const txt = document.getElementById("connText");
    dot.className = "dot" + (state === "reconnecting" ? " reconnecting" : state === "disconnected" ? " disconnected" : "");
    txt.textContent = state === "live" ? "Live" : state === "reconnecting" ? "Refreshing" : "Disconnected";
  }

  function renderLineSvg(containerId, series, extractorA, extractorB, colorA, colorB) {
    const el = document.getElementById(containerId);
    if (!series || series.length === 0) {
      el.innerHTML = '<div class="empty">No Data</div>';
      return;
    }
    const valsA = series.map(extractorA);
    const valsB = extractorB ? series.map(extractorB) : [];
    const maxV = Math.max(1, ...valsA.filter((v) => v != null), ...valsB.filter((v) => v != null));
    const w = 520, h = 150, pad = 16;
    const stepX = series.length > 1 ? (w - pad * 2) / (series.length - 1) : 0;

    function poly(vals, color) {
      const pts = vals.map((v, i) => {
        const x = pad + i * stepX;
        const val = v == null ? 0 : v;
        const y = h - pad - (val / maxV) * (h - pad * 2);
        return x.toFixed(1) + "," + y.toFixed(1);
      }).join(" ");
      return '<polyline fill="none" stroke="' + color + '" stroke-width="2.4" stroke-linejoin="round" points="' + pts + '" />';
    }

    el.innerHTML = '<svg class="chart" viewBox="0 0 ' + w + ' ' + h + '" preserveAspectRatio="none">' +
      '<line x1="' + pad + '" y1="' + (h - pad) + '" x2="' + (w - pad) + '" y2="' + (h - pad) + '" stroke="rgba(111,106,143,0.22)" />' +
      poly(valsA, colorA) +
      (extractorB ? poly(valsB, colorB) : "") +
      '<text x="' + pad + '" y="14" fill="#6f6a8f" font-size="10">Peak: ' + maxV + '</text>' +
      '</svg>';
  }

  function escapeHtml(s) {
    return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  let hasLoadedOnce = false;
  async function refresh() {
    if (!hasLoadedOnce) setConn("reconnecting");
    try {
      const [mRes, tRes, lRes] = await Promise.all([
        fetch("/api/observability/metrics?window=" + encodeURIComponent(activeWindow), { headers: reqHeaders }),
        fetch("/api/observability/timeseries?window=" + encodeURIComponent(activeWindow), { headers: reqHeaders }),
        fetch("/api/observability/logs?window=" + encodeURIComponent(activeWindow) + "&limit=40", { headers: reqHeaders })
      ]);
      if (!mRes.ok || !tRes.ok || !lRes.ok) throw new Error("HTTP error");

      const m = await mRes.json();
      const t = await tRes.json();
      const l = await lRes.json();
      hasLoadedOnce = true;
      setConn("live");

      document.getElementById("metaSub").textContent =
        "Anonymous aggregate metrics · Window: " + m.window + " · Updated: " + new Date(m.generatedAt).toLocaleTimeString();

      if (!m.hasData) {
        ["kRpm","kHttpTotal","kSuccess","kFailed","kErrRate","kAvgLat","kP95Lat"].forEach((id) => {
          document.getElementById(id).textContent = "No Data";
        });
      } else {
        document.getElementById("kRpm").textContent = String(m.requestsPerMinute);
        document.getElementById("kHttpTotal").textContent = String(m.httpTotalRequests);
        document.getElementById("kSuccess").textContent = String(m.successfulRequests);
        document.getElementById("kFailed").textContent = String(m.failedRequests);
        document.getElementById("kErrRate").textContent = m.errorRatePercent + "%";
        document.getElementById("kAvgLat").textContent = m.avgLatencyMs != null ? m.avgLatencyMs + " ms" : "No Data";
        document.getElementById("kP95Lat").textContent = m.p95LatencyMs != null ? m.p95LatencyMs + " ms" : "No Data";
      }

      document.getElementById("kOpsMin").textContent = "All Ops/min: " + m.allOperationsPerMinute;
      document.getElementById("kTotalAll").textContent = "All Ops: " + m.totalRequests + " (Local: " + m.localOperationsCount + ")";
      document.getElementById("kHttpSucc").textContent = "HTTP OK: " + m.httpSuccessfulRequests;
      document.getElementById("kHttpFail").textContent = "HTTP Fail: " + m.httpFailedRequests;
      document.getElementById("kHttpErr").textContent = "HTTP Err: " + m.httpErrorRatePercent + "%";
      document.getElementById("kHttpAvg").textContent = "HTTP avg: " + (m.httpAvgLatencyMs != null ? m.httpAvgLatencyMs + " ms" : "—");
      document.getElementById("kHttpP95").textContent = "HTTP P95: " + (m.httpP95LatencyMs != null ? m.httpP95LatencyMs + " ms" : "—");

      const cs = m.cloudSyncStatus || {};
      document.getElementById("kSyncCount").textContent = (cs.archivedObjectsTotal || 0) + " objs";
      document.getElementById("kSyncSub").textContent =
        "D1 bytes: " + Math.round((cs.archivedBytesTotal || 0) / 1024) + " KB · Sync OK: " + (cs.syncedEvents || 0);

      if (!t.hasData) {
        document.getElementById("chartTraffic").innerHTML = '<div class="empty">No Data</div>';
        document.getElementById("chartOutcome").innerHTML = '<div class="empty">No Data</div>';
        document.getElementById("chartLatency").innerHTML = '<div class="empty">No Data</div>';
      } else {
        renderLineSvg("chartTraffic", t.series, (b) => b.httpRequests, (b) => b.localOperations, "#7c5cff", "#ff8fb8");
        renderLineSvg("chartOutcome", t.series, (b) => b.successCount, (b) => b.failedCount, "#16a34a", "#e11d48");
        renderLineSvg("chartLatency", t.series, (b) => b.avgLatencyMs ?? 0, null, "#7c5cff", null);
      }

      const bBox = document.getElementById("breakdownBox");
      document.getElementById("opCountSub").textContent = m.operationsBreakdown.length + " ops";
      if (!m.operationsBreakdown || m.operationsBreakdown.length === 0) {
        bBox.innerHTML = '<div class="empty">No Data</div>';
      } else {
        bBox.innerHTML = "<table><thead><tr><th>Operation</th><th>Type</th><th>OK/Total</th><th>Avg</th></tr></thead><tbody>" +
          m.operationsBreakdown.map((op) =>
            "<tr><td>" + escapeHtml(op.operationName) + "</td>" +
            '<td><span class="badge ' + (op.eventType === "HTTP_REQUEST" ? "b-http" : "b-loc") + '">' + escapeHtml(op.eventType === "HTTP_REQUEST" ? "CLOUD" : "LOCAL") + "</span></td>" +
            "<td>" + op.successCount + "/" + op.totalCount + (op.failedCount > 0 ? ' <span class="rose">(' + op.failedCount + " err)</span>" : "") + "</td>" +
            "<td>" + op.avgLatencyMs + " ms</td></tr>"
          ).join("") +
          "</tbody></table>";
      }

      const lBox = document.getElementById("logsBox");
      const logs = l.logs || [];
      const errCount = logs.filter((x) => !x.success).length;
      document.getElementById("errPanelSub").textContent = "Recent failures: " + errCount;
      if (logs.length === 0) {
        lBox.innerHTML = '<div class="empty">No Data</div>';
      } else {
        lBox.innerHTML = "<table><thead><tr><th>Bucket</th><th>Operation</th><th>Status</th><th>Latency</th><th>Category</th></tr></thead><tbody>" +
          logs.map((ev) =>
            "<tr><td>" + new Date(ev.completedAt).toLocaleTimeString() + "</td>" +
            "<td>" + escapeHtml(ev.operationName) + "</td>" +
            '<td><span class="badge ' + (ev.success ? "b-ok" : "b-err") + '">' + (ev.success ? "OK" : "FAIL") + (ev.httpStatus ? " " + ev.httpStatus : "") + "</span></td>" +
            "<td>" + ev.durationMs + " ms</td>" +
            "<td>" + escapeHtml(ev.errorCategory !== "NONE" ? ev.errorCategory : ev.appFlavor) + "</td></tr>"
          ).join("") +
          "</tbody></table>";
      }
    } catch {
      setConn("disconnected");
    }
  }

  refresh();
  setInterval(refresh, 5000);
})();
</script>
</body>
</html>`;
}

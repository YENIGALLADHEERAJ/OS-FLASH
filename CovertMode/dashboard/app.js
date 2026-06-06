/* ─────────────────────────────────────────────────────────────────────────────
   CovertMode Dashboard – app.js
   Pure vanilla JS, no external libraries (Leaflet loaded via CDN in HTML).
   JWT is stored in memory only – never written to localStorage or sessionStorage.
   ───────────────────────────────────────────────────────────────────────────── */

'use strict';

// ─────────────────────────────────────────────────────────────────────────────
// State
// ─────────────────────────────────────────────────────────────────────────────

/** In-memory JWT. Never persisted to any storage API. */
let authToken   = null;
let currentDeviceId = null;
let refreshTimer    = null;
let map             = null;
let deviceMarker    = null;
let historyPolyline = null;

const API_BASE = window.location.origin; // same origin as the dashboard

// ─────────────────────────────────────────────────────────────────────────────
// DOM references
// ─────────────────────────────────────────────────────────────────────────────

const loginOverlay    = document.getElementById('login-overlay');
const loginForm       = document.getElementById('login-form');
const loginError      = document.getElementById('login-error');
const dashboard       = document.getElementById('dashboard');

const statDeviceId    = document.getElementById('stat-device-id');
const statLastSeen    = document.getElementById('stat-last-seen');
const statBattery     = document.getElementById('stat-battery');
const batteryBar      = document.getElementById('battery-bar');
const statTier        = document.getElementById('stat-tier');
const statCoords      = document.getElementById('stat-coords');
const statPings       = document.getElementById('stat-pings');

const btnAlert        = document.getElementById('btn-alert');
const alertMsg        = document.getElementById('alert-msg');
const btnLogout       = document.getElementById('btn-logout');
const deviceIdInput   = document.getElementById('device-id-input');
const btnLoad         = document.getElementById('btn-load');

// ─────────────────────────────────────────────────────────────────────────────
// Map initialisation
// ─────────────────────────────────────────────────────────────────────────────

function initMap() {
  if (map) return;
  map = L.map('map').setView([20, 0], 2);

  L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_matter/{z}/{x}/{y}{r}.png', {
    attribution: '&copy; <a href="https://carto.com/">CartoDB</a>',
    subdomains: 'abcd',
    maxZoom: 19
  }).addTo(map);
}

// ─────────────────────────────────────────────────────────────────────────────
// Auth
// ─────────────────────────────────────────────────────────────────────────────

loginForm.addEventListener('submit', async (e) => {
  e.preventDefault();
  const email    = document.getElementById('email').value.trim();
  const password = document.getElementById('password').value;

  loginError.textContent = '';
  loginError.classList.add('hidden');

  try {
    const res = await fetch(`${API_BASE}/api/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password })
    });
    const data = await res.json();

    if (!res.ok) {
      showLoginError(data.error || 'Login failed');
      return;
    }

    authToken = data.token; // stored in memory only
    showDashboard();
  } catch (err) {
    showLoginError('Network error – is the server running?');
  }
});

function showLoginError(msg) {
  loginError.textContent = msg;
  loginError.classList.remove('hidden');
}

function showDashboard() {
  loginOverlay.classList.add('hidden');
  dashboard.classList.remove('hidden');
  initMap();
  startAutoRefresh();
}

btnLogout.addEventListener('click', () => {
  authToken = null;
  currentDeviceId = null;
  stopAutoRefresh();
  dashboard.classList.add('hidden');
  loginOverlay.classList.remove('hidden');
  loginForm.reset();
});

// ─────────────────────────────────────────────────────────────────────────────
// Load device
// ─────────────────────────────────────────────────────────────────────────────

btnLoad.addEventListener('click', () => {
  const id = deviceIdInput.value.trim();
  if (!id) return;
  currentDeviceId = id;
  refresh();
});

// ─────────────────────────────────────────────────────────────────────────────
// Auto-refresh
// ─────────────────────────────────────────────────────────────────────────────

function startAutoRefresh() {
  refresh();
  refreshTimer = setInterval(refresh, 30_000);
}

function stopAutoRefresh() {
  if (refreshTimer) { clearInterval(refreshTimer); refreshTimer = null; }
}

async function refresh() {
  if (!currentDeviceId || !authToken) return;
  await Promise.all([fetchLatestLocation(), fetchLocationHistory()]);
}

// ─────────────────────────────────────────────────────────────────────────────
// API calls
// ─────────────────────────────────────────────────────────────────────────────

async function fetchLatestLocation() {
  try {
    const res = await authFetch(`/api/latest/${encodeURIComponent(currentDeviceId)}`);
    if (!res.ok) return;
    const data = await res.json();
    updateMap(data.latitude, data.longitude);
    updateStatusCard(data);
  } catch (err) {
    console.error('fetchLatestLocation:', err);
  }
}

async function fetchLocationHistory() {
  try {
    const res = await authFetch(`/api/locations/${encodeURIComponent(currentDeviceId)}?limit=50`);
    if (!res.ok) return;
    const data = await res.json();
    updatePolyline(data.locations || []);
    statPings.textContent = data.count || 0;
  } catch (err) {
    console.error('fetchLocationHistory:', err);
  }
}

async function sendAlert() {
  if (!currentDeviceId || !authToken) return;
  try {
    const res = await authFetch(`/api/alert/${encodeURIComponent(currentDeviceId)}`, {
      method: 'POST'
    });
    const data = await res.json();
    if (res.ok && data.alert) {
      alertMsg.textContent = '✅ Alert sent to device!';
      alertMsg.classList.remove('hidden');
      setTimeout(() => alertMsg.classList.add('hidden'), 4000);
    }
  } catch (err) {
    console.error('sendAlert:', err);
  }
}

btnAlert.addEventListener('click', sendAlert);

function authFetch(path, options = {}) {
  return fetch(`${API_BASE}${path}`, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${authToken}`,
      ...(options.headers || {})
    }
  });
}

// ─────────────────────────────────────────────────────────────────────────────
// Map updates
// ─────────────────────────────────────────────────────────────────────────────

function updateMap(lat, lng) {
  if (!map || lat == null || lng == null) return;

  const latlng = [lat, lng];

  if (!deviceMarker) {
    const icon = L.divIcon({
      className: 'device-marker-icon',
      iconSize: [16, 16],
      iconAnchor: [8, 8]
    });
    deviceMarker = L.marker(latlng, { icon }).addTo(map);
  } else {
    deviceMarker.setLatLng(latlng);
  }

  map.setView(latlng, Math.max(map.getZoom(), 14));
}

function updatePolyline(locations) {
  if (!map || !locations.length) return;

  // Oldest first for correct polyline direction.
  const coords = locations
    .slice()
    .sort((a, b) => new Date(a.timestamp) - new Date(b.timestamp))
    .map(loc => [loc.latitude, loc.longitude]);

  if (historyPolyline) {
    historyPolyline.setLatLngs(coords);
  } else {
    historyPolyline = L.polyline(coords, { color: '#00d4ff', weight: 2, opacity: 0.7 })
      .addTo(map);
  }
}

// ─────────────────────────────────────────────────────────────────────────────
// Status card update
// ─────────────────────────────────────────────────────────────────────────────

function updateStatusCard(data) {
  statDeviceId.textContent = data.deviceId || '—';
  statLastSeen.textContent = data.timestamp ? formatTimestamp(data.timestamp) : '—';
  statBattery.textContent  = data.batteryLevel != null ? `${data.batteryLevel}%` : '—';
  statCoords.textContent   = (data.latitude != null && data.longitude != null)
    ? `${data.latitude.toFixed(6)}, ${data.longitude.toFixed(6)}`
    : '—';

  // Battery bar
  const pct = data.batteryLevel || 0;
  batteryBar.style.setProperty('--pct', `${pct}%`);

  // Tier badge
  const tierLabel = getTierLabel(data.tier);
  statTier.textContent = tierLabel;
  statTier.className   = 'tier-badge ' + getTierClass(data.tier);
}

// ─────────────────────────────────────────────────────────────────────────────
// Helpers
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Formats an ISO-8601 timestamp into a human-readable local string.
 * @param {string|Date} ts
 */
function formatTimestamp(ts) {
  const d = new Date(ts);
  if (isNaN(d.getTime())) return String(ts);
  return d.toLocaleString();
}

/**
 * Returns a CSS colour string based on battery percentage.
 * @param {number} pct
 */
function getBatteryColor(pct) {
  if (pct > 50) return '#3fb950';  // green
  if (pct > 20) return '#e3b341';  // yellow
  return '#f85149';                // red
}

/**
 * Returns a human-readable tier label.
 * @param {string} tier
 */
function getTierLabel(tier) {
  switch (tier) {
    case 'TIER_1':   return 'Tier 1 — Full';
    case 'TIER_2':   return 'Tier 2 — Reduced';
    case 'TIER_3':   return 'Tier 3 — BLE Only';
    case 'CRITICAL': return 'Critical';
    default:         return tier || '—';
  }
}

/**
 * Returns the CSS class for the tier badge.
 * @param {string} tier
 */
function getTierClass(tier) {
  switch (tier) {
    case 'TIER_1':   return 'tier-1';
    case 'TIER_2':   return 'tier-2';
    case 'TIER_3':   return 'tier-3';
    case 'CRITICAL': return 'critical';
    default:         return '';
  }
}

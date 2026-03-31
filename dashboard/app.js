/**
 * app.js — OS-FLASH Dashboard logic
 *
 * Depends on:
 *   - config.js  (must be loaded first; exports SERVER_URL)
 *   - Leaflet    (loaded via CDN in index.html)
 *
 * Security note: the JWT is kept in a module-level variable only.
 * It is never written to localStorage, sessionStorage, or any cookie.
 */

/* =====================================================================
   Module state
   ===================================================================== */

/** JWT — in-memory only, never persisted to Web Storage. */
let _jwt = null;

let map          = null;
let deviceMarker = null;
let historyPolyline = null;
let pollTimer    = null;

/* =====================================================================
   Initialise after DOM ready
   ===================================================================== */

document.addEventListener('DOMContentLoaded', () => {
  document.getElementById('login-form').addEventListener('submit', handleLogin);
  document.getElementById('logout-btn').addEventListener('click', handleLogout);
  document.getElementById('alert-btn').addEventListener('click', handleAlert);
  document.getElementById('history-btn').addEventListener('click', fetchLocationHistory);
});

/* =====================================================================
   Authentication
   ===================================================================== */

async function handleLogin(event) {
  event.preventDefault();

  const username = document.getElementById('username').value.trim();
  const password = document.getElementById('password').value;
  const errorEl  = document.getElementById('login-error');
  const submitEl = document.getElementById('login-btn');

  errorEl.hidden = true;
  submitEl.disabled = true;
  submitEl.textContent = 'Logging in…';

  try {
    const response = await fetch(SERVER_URL + '/api/login', {
      method:  'POST',
      headers: { 'Content-Type': 'application/json' },
      body:    JSON.stringify({ username, password }),
    });

    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw new Error(body.error || `HTTP ${response.status}`);
    }

    const data = await response.json();
    if (!data.token) throw new Error('No token in response');

    // Store JWT in memory only — never localStorage / sessionStorage.
    _jwt = data.token;

    showDashboard();
  } catch (err) {
    errorEl.textContent = 'Login failed: ' + err.message;
    errorEl.hidden = false;
  } finally {
    submitEl.disabled = false;
    submitEl.textContent = 'Login';
  }
}

function handleLogout() {
  _jwt = null;
  clearInterval(pollTimer);
  pollTimer = null;
  hideDashboard();
}

/* =====================================================================
   Dashboard show / hide
   ===================================================================== */

function showDashboard() {
  document.getElementById('login-screen').style.display = 'none';
  const dashboard = document.getElementById('dashboard');
  dashboard.hidden = false;

  initMap();
  startPolling();
}

function hideDashboard() {
  document.getElementById('dashboard').hidden = true;
  document.getElementById('login-screen').style.display = '';

  // Destroy the map instance so it can be re-created on next login.
  if (map) {
    map.remove();
    map = null;
    deviceMarker = null;
    historyPolyline = null;
  }
}

/* =====================================================================
   Map initialisation
   ===================================================================== */

function initMap() {
  map = L.map('map', { zoomControl: true }).setView([20, 0], 2);

  // CartoDB dark_matter tiles
  L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png', {
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors &copy; <a href="https://carto.com/attributions">CARTO</a>',
    subdomains:  'abcd',
    maxZoom:     19,
  }).addTo(map);
}

/* =====================================================================
   Live polling
   ===================================================================== */

function startPolling() {
  fetchLatestLocation();
  pollTimer = setInterval(fetchLatestLocation, 15000);
}

async function fetchLatestLocation() {
  if (!_jwt) return;

  try {
    const response = await fetch(SERVER_URL + '/api/locations/latest', {
      headers: { Authorization: 'Bearer ' + _jwt },
    });

    if (response.status === 401) {
      handleLogout();
      return;
    }

    if (!response.ok) return;

    const loc = await response.json();
    updateMarker(loc);
    updateInfoPanel(loc);
    document.getElementById('device-status').textContent = 'Online';
  } catch (_) {
    document.getElementById('device-status').textContent = 'Unreachable';
  }
}

/* =====================================================================
   Marker
   ===================================================================== */

function updateMarker(loc) {
  if (!map) return;

  const latlng = [loc.latitude, loc.longitude];

  if (!deviceMarker) {
    // Create a custom div icon with the pulsing CSS animation.
    const icon = L.divIcon({
      className:   '',
      html:        '<div class="device-marker-icon"></div>',
      iconSize:    [18, 18],
      iconAnchor:  [9, 9],
    });
    deviceMarker = L.marker(latlng, { icon }).addTo(map);
    map.setView(latlng, 14);
  } else {
    deviceMarker.setLatLng(latlng);
  }
}

/* =====================================================================
   Info panel
   ===================================================================== */

function updateInfoPanel(loc) {
  setText('info-lat',     loc.latitude  != null ? loc.latitude.toFixed(6)  : '—');
  setText('info-lon',     loc.longitude != null ? loc.longitude.toFixed(6) : '—');
  setText('info-acc',     loc.accuracy  != null ? loc.accuracy + ' m'      : '—');
  setText('info-spd',     loc.speed     != null ? loc.speed + ' m/s'       : '—');
  setText('info-time',    loc.timestamp ? new Date(loc.timestamp).toLocaleString() : '—');
  setText('info-bat',     loc.battery   != null ? loc.battery + '%'        : '—');
  setText('info-trigger', loc.trigger   || '—');
}

function setText(id, value) {
  const el = document.getElementById(id);
  if (el) el.textContent = value;
}

/* =====================================================================
   Location history polyline
   ===================================================================== */

async function fetchLocationHistory() {
  if (!_jwt || !map) return;

  try {
    const response = await fetch(SERVER_URL + '/api/locations?limit=50', {
      headers: { Authorization: 'Bearer ' + _jwt },
    });

    if (!response.ok) return;

    const locations = await response.json();
    if (!Array.isArray(locations) || locations.length < 2) return;

    const points = locations.map(l => [l.latitude, l.longitude]);

    // Remove previous polyline if it exists.
    if (historyPolyline) {
      map.removeLayer(historyPolyline);
    }

    // Draw a cyan polyline through the last 50 points.
    historyPolyline = L.polyline(points, {
      color:   '#00e5ff',
      weight:  2,
      opacity: 0.7,
    }).addTo(map);

    map.fitBounds(historyPolyline.getBounds(), { padding: [30, 30] });
  } catch (err) {
    console.error('fetchLocationHistory error:', err);
  }
}

/* =====================================================================
   Alert button
   ===================================================================== */

async function handleAlert() {
  if (!_jwt) return;

  const btn = document.getElementById('alert-btn');

  // Visual feedback: turn red and show "ALERTING..." for 3 seconds.
  btn.classList.add('alerting');
  btn.textContent = 'ALERTING…';
  btn.disabled = true;

  try {
    await fetch(SERVER_URL + '/api/alert', {
      method:  'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization:  'Bearer ' + _jwt,
      },
      body: JSON.stringify({ type: 'owner_alert' }),
    });
  } catch (err) {
    console.error('Alert failed:', err);
  }

  setTimeout(() => {
    btn.classList.remove('alerting');
    btn.textContent = 'ALERT DEVICE';
    btn.disabled = false;
  }, 3000);
}

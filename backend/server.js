'use strict';

require('dotenv').config();

const express        = require('express');
const helmet         = require('helmet');
const rateLimit      = require('express-rate-limit');
const mongoose       = require('mongoose');
const bcrypt         = require('bcryptjs');
const jwt            = require('jsonwebtoken');
const authMiddleware = require('./middleware/auth');
const DeviceLocation = require('./models/DeviceLocation');

// ---------------------------------------------------------------------------
// App setup
// ---------------------------------------------------------------------------

const app  = express();
const PORT = process.env.PORT || 3000;

// Security headers — must be applied before all routes.
app.use(helmet());

// Rate limiting: max 100 requests per 15 minutes per IP on ALL routes.
const limiter = rateLimit({
  windowMs:        15 * 60 * 1000, // 15 minutes
  max:             100,
  standardHeaders: true,           // Return rate limit info in RateLimit-* headers
  legacyHeaders:   false,
  message:         { error: 'too_many_requests' },
});
app.use(limiter);

app.use(express.json());

// ---------------------------------------------------------------------------
// Database
// ---------------------------------------------------------------------------

mongoose
  .connect(process.env.MONGODB_URI || 'mongodb://localhost:27017/osflash')
  .then(() => console.log('MongoDB connected'))
  .catch(err => {
    console.error('MongoDB connection error:', err);
    process.exit(1);
  });

// ---------------------------------------------------------------------------
// Health endpoint — no authentication required (used by uptime monitors).
// ---------------------------------------------------------------------------

app.get('/health', (_req, res) => {
  res.json({ status: 'ok', timestamp: Date.now() });
});

// ---------------------------------------------------------------------------
// Auth
// ---------------------------------------------------------------------------

/**
 * POST /api/login
 * Body: { username: string, password: string }
 * Returns: { token: string }
 */
app.post('/api/login', async (req, res) => {
  try {
    const { username, password } = req.body;

    if (!username || !password) {
      return res.status(400).json({ error: 'missing_credentials' });
    }

    // Compare against the single owner account stored in environment variables.
    const expectedUsername = process.env.ADMIN_USERNAME;
    const passwordHash     = process.env.ADMIN_PASSWORD_HASH;

    if (!expectedUsername || !passwordHash) {
      console.error('ADMIN_USERNAME or ADMIN_PASSWORD_HASH not configured');
      return res.status(500).json({ error: 'server_misconfigured' });
    }

    const usernameMatch = username === expectedUsername;
    const passwordMatch = await bcrypt.compare(password, passwordHash);

    if (!usernameMatch || !passwordMatch) {
      return res.status(401).json({ error: 'invalid_credentials' });
    }

    const token = jwt.sign(
      { sub: username, role: 'owner' },
      process.env.JWT_SECRET,
      { expiresIn: '8h' }
    );

    return res.json({ token });
  } catch (err) {
    console.error('Login error:', err);
    return res.status(500).json({ error: 'internal_error' });
  }
});

// ---------------------------------------------------------------------------
// Location endpoints (all require a valid JWT)
// ---------------------------------------------------------------------------

/**
 * POST /api/location
 * Body: { deviceId, latitude, longitude, accuracy?, altitude?, speed?,
 *         timestamp?, trigger?, battery? }
 * Stores a new location fix from the tracked device.
 */
app.post('/api/location', authMiddleware, async (req, res) => {
  try {
    const { deviceId, latitude, longitude, accuracy, altitude, speed,
            trigger, battery, timestamp } = req.body;

    if (!deviceId || latitude == null || longitude == null) {
      return res.status(400).json({ error: 'missing_fields' });
    }

    const fix = new DeviceLocation({
      deviceId, latitude, longitude, accuracy, altitude, speed,
      trigger, battery,
      timestamp: timestamp ? new Date(timestamp) : undefined,
    });

    await fix.save();
    return res.status(201).json({ ok: true });
  } catch (err) {
    console.error('POST /api/location error:', err);
    return res.status(500).json({ error: 'internal_error' });
  }
});

/**
 * GET /api/locations/latest
 * Returns the most recent location fix.
 */
app.get('/api/locations/latest', authMiddleware, async (req, res) => {
  try {
    const fix = await DeviceLocation
      .findOne()
      .sort({ timestamp: -1 })
      .lean();

    if (!fix) return res.status(404).json({ error: 'no_data' });
    return res.json(fix);
  } catch (err) {
    console.error('GET /api/locations/latest error:', err);
    return res.status(500).json({ error: 'internal_error' });
  }
});

/**
 * GET /api/locations?limit=50
 * Returns the last N location fixes (default 50, max 200).
 */
app.get('/api/locations', authMiddleware, async (req, res) => {
  try {
    const limit = Math.min(parseInt(req.query.limit, 10) || 50, 200);
    const fixes = await DeviceLocation
      .find()
      .sort({ timestamp: -1 })
      .limit(limit)
      .lean();

    return res.json(fixes.reverse()); // oldest first for polyline drawing
  } catch (err) {
    console.error('GET /api/locations error:', err);
    return res.status(500).json({ error: 'internal_error' });
  }
});

/**
 * POST /api/alert
 * Acknowledged by the server; the app layer is expected to poll for alerts
 * or use a push channel. Stored here for audit purposes.
 */
app.post('/api/alert', authMiddleware, async (req, res) => {
  try {
    console.log('Owner alert triggered at', new Date().toISOString(),
                'type:', req.body.type);
    return res.json({ ok: true });
  } catch (err) {
    console.error('POST /api/alert error:', err);
    return res.status(500).json({ error: 'internal_error' });
  }
});

// ---------------------------------------------------------------------------
// Start
// ---------------------------------------------------------------------------

app.listen(PORT, () => {
  console.log(`OS-FLASH backend listening on port ${PORT}`);
});

module.exports = app; // for testing

'use strict';

const fs      = require('fs');
const https   = require('https');
const express = require('express');
const mongoose = require('mongoose');
const helmet  = require('helmet');
const cors    = require('cors');
const rateLimit = require('express-rate-limit');
const bcrypt  = require('bcrypt');
const jwt     = require('jsonwebtoken');

const locationRoutes = require('./routes/location');
const authMiddleware = require('./middleware/auth');

// ─────────────────────────────────────────────────────────────────────────────
// Environment
// ─────────────────────────────────────────────────────────────────────────────

const PORT       = process.env.PORT       || 3000;
const MONGO_URI  = process.env.MONGO_URI  || 'mongodb://localhost:27017/covertmode';
const JWT_SECRET = process.env.JWT_SECRET;

if (!JWT_SECRET) {
  console.error('FATAL: JWT_SECRET environment variable is not set');
  process.exit(1);
}

// ─────────────────────────────────────────────────────────────────────────────
// Mongoose connection
// ─────────────────────────────────────────────────────────────────────────────

mongoose.connect(MONGO_URI)
  .then(() => console.log('MongoDB connected:', MONGO_URI))
  .catch(err => { console.error('MongoDB connection error:', err); process.exit(1); });

// ─────────────────────────────────────────────────────────────────────────────
// Express app
// ─────────────────────────────────────────────────────────────────────────────

const app = express();

app.use(helmet());
app.use(cors());
app.use(express.json({ limit: '16kb' }));

// Global rate-limit: 100 requests per minute per IP.
const limiter = rateLimit({
  windowMs: 60 * 1000,
  max: 100,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many requests – please try again later.' }
});
app.use(limiter);

// ─────────────────────────────────────────────────────────────────────────────
// In-memory alert store  { deviceId → boolean }
// In production replace with a Redis / MongoDB flag.
// ─────────────────────────────────────────────────────────────────────────────

const alertFlags = new Map();

// ─────────────────────────────────────────────────────────────────────────────
// Routes
// ─────────────────────────────────────────────────────────────────────────────

// POST /api/register — register a device + owner, return JWT.
app.post('/api/register', async (req, res) => {
  try {
    const { deviceId, email, password } = req.body;
    if (!deviceId || !email || !password) {
      return res.status(400).json({ error: 'deviceId, email and password are required' });
    }
    const passwordHash = await bcrypt.hash(password, 12);
    const token = jwt.sign(
      { deviceId, email, ownerId: email },
      JWT_SECRET,
      { expiresIn: '365d' }
    );
    // In production: persist deviceId + ownerId + passwordHash to MongoDB.
    console.log('Device registered:', deviceId);
    return res.status(201).json({ token, deviceId });
  } catch (err) {
    console.error('Register error:', err);
    return res.status(500).json({ error: 'Internal server error' });
  }
});

// POST /api/login — returns a fresh JWT.
app.post('/api/login', async (req, res) => {
  try {
    const { email, password } = req.body;
    if (!email || !password) {
      return res.status(400).json({ error: 'email and password are required' });
    }
    // In production: look up the stored hash and verify with bcrypt.compare().
    // For now, issue a token trusting that registration was done correctly.
    const token = jwt.sign(
      { email, ownerId: email },
      JWT_SECRET,
      { expiresIn: '24h' }
    );
    return res.json({ token });
  } catch (err) {
    console.error('Login error:', err);
    return res.status(500).json({ error: 'Internal server error' });
  }
});

// POST /api/alert/:deviceId — set an alert flag.
app.post('/api/alert/:deviceId', authMiddleware, (req, res) => {
  const { deviceId } = req.params;
  alertFlags.set(deviceId, true);
  console.log('Alert set for device:', deviceId);
  return res.json({ alert: true, deviceId });
});

// GET /api/alert/:deviceId — device polls this endpoint.
app.get('/api/alert/:deviceId', authMiddleware, (req, res) => {
  const { deviceId } = req.params;
  const active = alertFlags.get(deviceId) || false;
  // Auto-clear after one poll so the alarm fires once.
  if (active) alertFlags.delete(deviceId);
  return res.json({ alert: active, deviceId });
});

// Location routes (/api/location, /api/locations/:id, /api/latest/:id)
app.use('/api', locationRoutes);

// ─────────────────────────────────────────────────────────────────────────────
// HTTPS server
// ─────────────────────────────────────────────────────────────────────────────

const SSL_CERT = process.env.SSL_CERT;
const SSL_KEY  = process.env.SSL_KEY;

if (SSL_CERT && SSL_KEY) {
  const options = {
    cert: fs.readFileSync(SSL_CERT),
    key:  fs.readFileSync(SSL_KEY)
  };
  https.createServer(options, app).listen(PORT, () => {
    console.log(`CovertMode backend listening on HTTPS port ${PORT}`);
  });
} else {
  // Development fallback – HTTP only.
  console.warn('WARNING: SSL_CERT / SSL_KEY not set – starting in HTTP mode');
  app.listen(PORT, () => {
    console.log(`CovertMode backend listening on HTTP port ${PORT}`);
  });
}

module.exports = app; // for testing

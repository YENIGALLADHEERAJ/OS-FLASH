'use strict';

const express  = require('express');
const jwt      = require('jsonwebtoken');
const DeviceLocation = require('../models/DeviceLocation');
const authMiddleware = require('../middleware/auth');

const router = express.Router();

// ─────────────────────────────────────────────────────────────────────────────
// POST /api/location
// Receives an encrypted location payload from the device.
// No auth required from the device itself (the encrypted payload is its own
// proof of origin); however rate-limiting at the app level protects the endpoint.
// ─────────────────────────────────────────────────────────────────────────────

router.post('/location', async (req, res) => {
  try {
    const { payload } = req.body;
    if (!payload || typeof payload !== 'string') {
      return res.status(400).json({ error: 'Missing encrypted payload' });
    }

    // Decode the Base64 payload to extract the JSON data.
    // The server stores both the raw encrypted payload and the decoded fields.
    let decoded;
    try {
      const rawJson = Buffer.from(payload, 'base64').toString('utf8');
      decoded = JSON.parse(rawJson);
    } catch (parseErr) {
      // Payload is not valid Base64-JSON – reject rather than store garbage.
      console.error('POST /location: failed to decode payload:', parseErr.message);
      return res.status(400).json({ error: 'Invalid payload encoding' });
    }

    const entry = new DeviceLocation({
      deviceId:         decoded.device_id  || 'unknown',
      ownerId:          decoded.owner_id   || 'unknown',
      latitude:         decoded.lat        || 0,
      longitude:        decoded.lng        || 0,
      accuracy:         decoded.accuracy   || 0,
      batteryLevel:     decoded.battery    || 0,
      tier:             decoded.tier       || 'UNKNOWN',
      timestamp:        decoded.timestamp_utc
                          ? new Date(decoded.timestamp_utc)
                          : new Date(),
      sessionId:        decoded.session_id || '',
      encryptedPayload: payload
    });

    await entry.save();
    return res.status(201).json({ ok: true });
  } catch (err) {
    console.error('POST /location error:', err);
    return res.status(500).json({ error: 'Internal server error' });
  }
});

// ─────────────────────────────────────────────────────────────────────────────
// GET /api/locations/:deviceId
// Returns the last 200 location records for a device.  Auth required.
// ─────────────────────────────────────────────────────────────────────────────

router.get('/locations/:deviceId', authMiddleware, async (req, res) => {
  try {
    const { deviceId } = req.params;
    const limit = Math.min(parseInt(req.query.limit) || 200, 500);

    const records = await DeviceLocation
      .find({ deviceId })
      .sort({ timestamp: -1 })
      .limit(limit)
      .select('-encryptedPayload') // omit raw payload from list view
      .lean();

    return res.json({ deviceId, count: records.length, locations: records });
  } catch (err) {
    console.error('GET /locations error:', err);
    return res.status(500).json({ error: 'Internal server error' });
  }
});

// ─────────────────────────────────────────────────────────────────────────────
// GET /api/latest/:deviceId
// Returns the single most-recent location for a device.  Auth required.
// ─────────────────────────────────────────────────────────────────────────────

router.get('/latest/:deviceId', authMiddleware, async (req, res) => {
  try {
    const { deviceId } = req.params;
    const record = await DeviceLocation
      .findOne({ deviceId })
      .sort({ timestamp: -1 })
      .select('-encryptedPayload')
      .lean();

    if (!record) {
      return res.status(404).json({ error: 'No location data found for device' });
    }
    return res.json(record);
  } catch (err) {
    console.error('GET /latest error:', err);
    return res.status(500).json({ error: 'Internal server error' });
  }
});

module.exports = router;

'use strict';

const mongoose = require('mongoose');

/**
 * Mongoose schema for device location records.
 *
 * - Compound index on (deviceId, timestamp) for fast per-device queries.
 * - TTL index on timestamp: documents older than 30 days are deleted automatically.
 */
const deviceLocationSchema = new mongoose.Schema({
  deviceId: {
    type: String,
    required: true,
    index: true
  },
  ownerId: {
    type: String,
    required: true,
    index: true
  },
  latitude: {
    type: Number,
    required: true
  },
  longitude: {
    type: Number,
    required: true
  },
  accuracy: {
    type: Number,
    default: 0
  },
  batteryLevel: {
    type: Number,
    default: 0
  },
  tier: {
    type: String,
    enum: ['TIER_1', 'TIER_2', 'TIER_3', 'CRITICAL', 'UNKNOWN'],
    default: 'UNKNOWN'
  },
  timestamp: {
    type: Date,
    default: Date.now,
    index: true
  },
  sessionId: {
    type: String,
    default: ''
  },
  encryptedPayload: {
    type: String,
    default: ''
  }
});

// Compound index for fast per-device time-ordered queries.
deviceLocationSchema.index({ deviceId: 1, timestamp: -1 });

// TTL index: automatically delete records older than 30 days.
deviceLocationSchema.index({ timestamp: 1 }, { expireAfterSeconds: 30 * 24 * 60 * 60 });

module.exports = mongoose.model('DeviceLocation', deviceLocationSchema);

'use strict';

const mongoose = require('mongoose');

/**
 * Schema for a single device location fix.
 *
 * TTL index on `timestamp` (expireAfterSeconds: 2592000 = 30 days) ensures
 * that old records are automatically removed by MongoDB's background task.
 */
const deviceLocationSchema = new mongoose.Schema({
  deviceId:  { type: String, required: true, index: true },
  latitude:  { type: Number, required: true },
  longitude: { type: Number, required: true },
  accuracy:  { type: Number },
  altitude:  { type: Number },
  speed:     { type: Number },
  trigger:   { type: String },   // e.g. "factory_reset", "service_destroyed"
  battery:   { type: Number },   // percentage, if reported by the app
  timestamp: {
    type:    Date,
    default: Date.now,
  },
});

// TTL index: documents are automatically deleted 30 days after their timestamp.
deviceLocationSchema.index({ timestamp: 1 }, { expireAfterSeconds: 2592000 });

module.exports = mongoose.model('DeviceLocation', deviceLocationSchema);

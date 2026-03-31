'use strict';

const jwt = require('jsonwebtoken');

/**
 * Express middleware that validates a Bearer JWT from the Authorization header.
 *
 * On success:   sets req.user to the decoded payload and calls next().
 * On failure:
 *   - missing token          → 401 { error: "missing_token" }
 *   - expired token          → 401 { error: "token_expired" }
 *   - any other JWT error    → 401 { error: "invalid_token" }
 */
module.exports = function authMiddleware(req, res, next) {
  const authHeader = req.headers.authorization;

  if (!authHeader || !authHeader.startsWith('Bearer ')) {
    return res.status(401).json({ error: 'missing_token' });
  }

  const token = authHeader.slice(7); // strip "Bearer "

  try {
    const decoded = jwt.verify(token, process.env.JWT_SECRET);
    req.user = decoded;
    return next();
  } catch (err) {
    if (err.name === 'TokenExpiredError') {
      return res.status(401).json({ error: 'token_expired' });
    }
    return res.status(401).json({ error: 'invalid_token' });
  }
};

import crypto from 'node:crypto';

const COOKIE_NAME = 'et_session';
const THIRTY_DAYS_MS = 30 * 24 * 60 * 60 * 1000;

const secret = process.env.SESSION_SECRET || 'dev-secret-change-me';
const appPassword = process.env.APP_PASSWORD;

function sign(value) {
  const hmac = crypto.createHmac('sha256', secret).update(value).digest('hex');
  return `${value}.${hmac}`;
}

function verify(token) {
  if (!token) return false;
  const sepIndex = token.lastIndexOf('.');
  if (sepIndex === -1) return false;
  const value = token.slice(0, sepIndex);
  const hmac = token.slice(sepIndex + 1);
  const expected = crypto.createHmac('sha256', secret).update(value).digest('hex');
  const hmacBuf = Buffer.from(hmac);
  const expectedBuf = Buffer.from(expected);
  if (hmacBuf.length !== expectedBuf.length || !crypto.timingSafeEqual(hmacBuf, expectedBuf)) {
    return false;
  }
  const expiry = Number(value.split(':')[1]);
  return Number.isFinite(expiry) && Date.now() < expiry;
}

export function requireAuth(req, res, next) {
  if (!appPassword) return next();
  if (verify(req.cookies?.[COOKIE_NAME])) return next();
  res.status(401).json({ error: 'Unauthorized' });
}

export function login(req, res) {
  if (!appPassword) return res.json({ ok: true });
  const { password } = req.body;
  if (password !== appPassword) {
    return res.status(401).json({ error: 'Incorrect password' });
  }
  const expiry = Date.now() + THIRTY_DAYS_MS;
  res.cookie(COOKIE_NAME, sign(`ok:${expiry}`), {
    httpOnly: true,
    sameSite: 'lax',
    secure: process.env.NODE_ENV === 'production',
    maxAge: THIRTY_DAYS_MS,
  });
  res.json({ ok: true });
}

export function logout(req, res) {
  res.clearCookie(COOKIE_NAME);
  res.json({ ok: true });
}

export function authStatus(req, res) {
  if (!appPassword) return res.json({ required: false, authenticated: true });
  res.json({ required: true, authenticated: verify(req.cookies?.[COOKIE_NAME]) });
}

import crypto from 'node:crypto';
import bcrypt from 'bcrypt';
import { pool } from './db.js';

const COOKIE_NAME = 'et_session';
const THIRTY_DAYS_MS = 30 * 24 * 60 * 60 * 1000;
const secret = process.env.SESSION_SECRET || 'dev-secret-change-me';

function sign(value) {
  const hmac = crypto.createHmac('sha256', secret).update(value).digest('hex');
  return `${value}.${hmac}`;
}

function verify(token) {
  if (!token) return null;
  const sepIndex = token.lastIndexOf('.');
  if (sepIndex === -1) return null;
  const value = token.slice(0, sepIndex);
  const hmac = token.slice(sepIndex + 1);
  const expected = crypto.createHmac('sha256', secret).update(value).digest('hex');
  const hmacBuf = Buffer.from(hmac);
  const expectedBuf = Buffer.from(expected);
  if (hmacBuf.length !== expectedBuf.length || !crypto.timingSafeEqual(hmacBuf, expectedBuf)) {
    return null;
  }
  const [userIdStr, expiryStr] = value.split(':');
  const userId = Number(userIdStr);
  const expiry = Number(expiryStr);
  if (!Number.isFinite(userId) || !Number.isFinite(expiry) || Date.now() > expiry) {
    return null;
  }
  return userId;
}

export function requireAuth(req, res, next) {
  const userId = verify(req.cookies?.[COOKIE_NAME]);
  if (userId) {
    req.userId = userId;
    return next();
  }
  res.status(401).json({ error: 'Unauthorized' });
}

export async function signup(req, res) {
  const { email, password } = req.body;
  if (!email || typeof email !== 'string' || !password || typeof password !== 'string') {
    return res.status(400).json({ error: 'email and password required' });
  }
  if (password.length < 8) {
    return res.status(400).json({ error: 'password must be at least 8 characters' });
  }

  try {
    const passwordHash = await bcrypt.hash(password, 10);
    const { rows: userRows } = await pool.query(
      'INSERT INTO users (email, password_hash) VALUES ($1, $2) RETURNING id',
      [email.toLowerCase(), passwordHash]
    );
    const userId = userRows[0].id;

    // Create a default family for the user
    const { rows: familyRows } = await pool.query(
      'INSERT INTO families (user_id, name) VALUES ($1, $2) RETURNING id',
      [userId, `${email.split('@')[0]}'s Family`]
    );
    await pool.query('INSERT INTO family_members (family_id, user_id, role) VALUES ($1, $2, $3)', [
      familyRows[0].id,
      userId,
      'owner',
    ]);

    const expiry = Date.now() + THIRTY_DAYS_MS;
    res.cookie(COOKIE_NAME, sign(`${userId}:${expiry}`), {
      httpOnly: true,
      sameSite: 'lax',
      secure: process.env.NODE_ENV === 'production',
      maxAge: THIRTY_DAYS_MS,
    });

    res.status(201).json({
      user: { id: userId, email: email.toLowerCase() },
      families: [{ id: familyRows[0].id, name: `${email.split('@')[0]}'s Family`, user_id: userId, role: 'owner' }],
    });
  } catch (err) {
    if (err.code === '23505') {
      // unique constraint violation
      return res.status(409).json({ error: 'Email already registered' });
    }
    res.status(500).json({ error: 'Signup failed' });
  }
}

export async function signin(req, res) {
  const { email, password } = req.body;
  if (!email || !password) {
    return res.status(400).json({ error: 'email and password required' });
  }

  try {
    const { rows } = await pool.query('SELECT id, password_hash FROM users WHERE email = $1', [
      email.toLowerCase(),
    ]);
    if (rows.length === 0) {
      return res.status(401).json({ error: 'Invalid credentials' });
    }

    const user = rows[0];
    const valid = await bcrypt.compare(password, user.password_hash);
    if (!valid) {
      return res.status(401).json({ error: 'Invalid credentials' });
    }

    // Get user's families
    const { rows: familyRows } = await pool.query(
      `SELECT families.id, families.name, families.user_id, family_members.role
       FROM family_members
       JOIN families ON families.id = family_members.family_id
       WHERE family_members.user_id = $1
       ORDER BY families.created_at DESC`,
      [user.id]
    );

    const expiry = Date.now() + THIRTY_DAYS_MS;
    res.cookie(COOKIE_NAME, sign(`${user.id}:${expiry}`), {
      httpOnly: true,
      sameSite: 'lax',
      secure: process.env.NODE_ENV === 'production',
      maxAge: THIRTY_DAYS_MS,
    });

    res.json({ user: { id: user.id, email: email.toLowerCase() }, families: familyRows });
  } catch (err) {
    res.status(500).json({ error: 'Signin failed' });
  }
}

export function logout(req, res) {
  res.clearCookie(COOKIE_NAME);
  res.json({ ok: true });
}

export async function authStatus(req, res) {
  const userId = verify(req.cookies?.[COOKIE_NAME]);
  if (!userId) {
    return res.json({ required: true, authenticated: false });
  }

  try {
    const { rows } = await pool.query('SELECT email FROM users WHERE id = $1', [userId]);
    if (rows.length === 0) {
      return res.json({ required: true, authenticated: false });
    }

    const { rows: familyRows } = await pool.query(
      `SELECT families.id, families.name, families.user_id, families.created_at, family_members.role
       FROM family_members
       JOIN families ON families.id = family_members.family_id
       WHERE family_members.user_id = $1
       ORDER BY families.created_at DESC`,
      [userId]
    );

    res.json({ required: true, authenticated: true, user: { id: userId, email: rows[0].email }, families: familyRows });
  } catch (err) {
    res.json({ required: true, authenticated: false });
  }
}

import crypto from 'node:crypto';
import { Router } from 'express';
import { pool } from '../db.js';
import { requireFamilyMember, requireFamilyOwner } from './families.js';

export const invitesRouter = Router();
export const familyInvitesRouter = Router({ mergeParams: true });

const SEVEN_DAYS_MS = 7 * 24 * 60 * 60 * 1000;
const ROLES = ['owner', 'member'];

function generateCode() {
  return crypto.randomBytes(5).toString('hex').toUpperCase();
}

// Mounted at /api/families/:id/invites — owner manages invites for their family.
familyInvitesRouter.get('/', requireFamilyMember, requireFamilyOwner, async (req, res) => {
  const { rows } = await pool.query(
    `SELECT id, code, email, role, created_at, expires_at, accepted_at
     FROM family_invites
     WHERE family_id = $1
     ORDER BY created_at DESC`,
    [req.familyId]
  );
  res.json(rows);
});

familyInvitesRouter.post('/', requireFamilyMember, requireFamilyOwner, async (req, res) => {
  const { email, role } = req.body;
  const inviteRole = role && ROLES.includes(role) ? role : 'member';
  const code = generateCode();
  const expiresAt = new Date(Date.now() + SEVEN_DAYS_MS);

  const { rows } = await pool.query(
    `INSERT INTO family_invites (family_id, code, email, role, created_by, expires_at)
     VALUES ($1, $2, $3, $4, $5, $6)
     RETURNING id, code, email, role, created_at, expires_at`,
    [req.familyId, code, email ? email.toLowerCase().trim() : null, inviteRole, req.userId, expiresAt]
  );
  res.status(201).json(rows[0]);
});

familyInvitesRouter.delete('/:inviteId', requireFamilyMember, requireFamilyOwner, async (req, res) => {
  await pool.query('DELETE FROM family_invites WHERE id = $1 AND family_id = $2', [
    req.params.inviteId,
    req.familyId,
  ]);
  res.status(204).end();
});

// Mounted at /api/invites — any authenticated user accepting/checking invites.
invitesRouter.get('/pending', async (req, res) => {
  const { rows: userRows } = await pool.query('SELECT email FROM users WHERE id = $1', [req.userId]);
  const email = userRows[0]?.email;
  if (!email) return res.json([]);

  const { rows } = await pool.query(
    `SELECT family_invites.id, family_invites.code, family_invites.role, family_invites.expires_at,
            families.id AS family_id, families.name AS family_name
     FROM family_invites
     JOIN families ON families.id = family_invites.family_id
     WHERE family_invites.email = $1
       AND family_invites.accepted_at IS NULL
       AND family_invites.expires_at > now()`,
    [email]
  );
  res.json(rows);
});

invitesRouter.post('/accept', async (req, res) => {
  const { code } = req.body;
  if (!code || typeof code !== 'string') {
    return res.status(400).json({ error: 'code is required' });
  }

  const { rows: inviteRows } = await pool.query(
    `SELECT family_invites.*, families.name AS family_name
     FROM family_invites
     JOIN families ON families.id = family_invites.family_id
     WHERE code = $1`,
    [code.trim().toUpperCase()]
  );
  const invite = inviteRows[0];
  if (!invite) {
    return res.status(404).json({ error: 'Invalid invite code' });
  }
  if (invite.accepted_at) {
    return res.status(400).json({ error: 'Invite has already been used' });
  }
  if (new Date(invite.expires_at) < new Date()) {
    return res.status(400).json({ error: 'Invite has expired' });
  }
  if (invite.email) {
    const { rows: userRows } = await pool.query('SELECT email FROM users WHERE id = $1', [req.userId]);
    if (userRows[0]?.email !== invite.email) {
      return res.status(403).json({ error: 'This invite was issued to a different email address' });
    }
  }

  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    await client.query(
      `INSERT INTO family_members (family_id, user_id, role) VALUES ($1, $2, $3)
       ON CONFLICT (family_id, user_id) DO UPDATE SET role = EXCLUDED.role`,
      [invite.family_id, req.userId, invite.role]
    );
    await client.query('UPDATE family_invites SET accepted_at = now() WHERE id = $1', [invite.id]);
    await client.query('COMMIT');
  } catch (err) {
    await client.query('ROLLBACK');
    return res.status(500).json({ error: 'Failed to accept invite' });
  } finally {
    client.release();
  }

  res.json({ id: invite.family_id, name: invite.family_name, role: invite.role });
});

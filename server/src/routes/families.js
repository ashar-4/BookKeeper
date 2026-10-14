import { Router } from '../http.js';
import { pool } from '../db.js';
import { changeMember } from '../ownership.js';
import { positiveId, text } from '../validation.js';

export const familiesRouter = Router();

async function getRole(familyId, userId) {
  const { rows } = await pool.query(
    'SELECT role FROM family_members WHERE family_id = $1 AND user_id = $2',
    [familyId, userId]
  );
  return rows[0]?.role || null;
}

export const requireFamilyMember = async (req, res, next) => {
  const familyId = positiveId(req.params.familyId || req.params.id, 'familyId');
  const role = await getRole(familyId, req.userId);
  if (!role) {
    return res.status(403).json({ error: 'Access denied' });
  }
  req.familyId = Number(familyId);
  req.familyRole = role;
  next();
};

export const requireFamilyOwner = async (req, res, next) => {
  if (req.familyRole !== 'owner') {
    return res.status(403).json({ error: 'Only the family owner can do this' });
  }
  next();
};

familiesRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(
    `SELECT families.id, families.name, families.user_id, families.created_at, family_members.role
     FROM family_members
     JOIN families ON families.id = family_members.family_id
     WHERE family_members.user_id = $1
     ORDER BY families.created_at DESC`,
    [req.userId]
  );
  res.json(rows);
});

familiesRouter.get('/:id', requireFamilyMember, async (req, res) => {
  const { rows } = await pool.query('SELECT id, name, user_id, created_at FROM families WHERE id = $1', [
    req.params.id,
  ]);
  if (rows.length === 0) {
    return res.status(404).json({ error: 'Family not found' });
  }
  res.json({ ...rows[0], role: req.familyRole });
});

familiesRouter.post('/', async (req, res) => {
  const { name } = req.body;
  if (!name || typeof name !== 'string') {
    return res.status(400).json({ error: 'name is required' });
  }

  const familyName = text(name, 'name');
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const { rows } = await client.query(
      'INSERT INTO families (user_id, name) VALUES ($1, $2) RETURNING id, name, user_id, created_at',
      [req.userId, familyName]
    );
    await client.query('INSERT INTO family_members (family_id, user_id, role) VALUES ($1, $2, $3)', [
      rows[0].id,
      req.userId,
      'owner',
    ]);
    await client.query('COMMIT');
    res.status(201).json({ ...rows[0], role: 'owner' });
  } catch (err) {
    await client.query('ROLLBACK');
    res.status(500).json({ error: 'Failed to create family' });
  } finally {
    client.release();
  }
});

familiesRouter.get('/:id/members', requireFamilyMember, async (req, res) => {
  const { rows } = await pool.query(
    `SELECT users.id, users.email, family_members.role, family_members.created_at
     FROM family_members
     JOIN users ON users.id = family_members.user_id
     WHERE family_members.family_id = $1
     ORDER BY family_members.created_at ASC`,
    [req.familyId]
  );
  res.json(rows);
});

familiesRouter.patch('/:id/members/:userId', requireFamilyMember, requireFamilyOwner, async (req, res) => {
  const { role } = req.body;
  if (!['owner', 'member'].includes(role)) return res.status(400).json({ error: 'role must be owner or member' });
  await changeMember(req.familyId, req.userId, positiveId(req.params.userId), role);
  res.json({ ok: true });
});
familiesRouter.delete('/:id/members/:userId', requireFamilyMember, requireFamilyOwner, async (req, res) => {
  await changeMember(req.familyId, req.userId, positiveId(req.params.userId), null);
  res.status(204).end();
});

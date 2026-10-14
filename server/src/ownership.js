import { pool, transaction } from './db.js';
import { HttpError } from './http.js';

export async function lockFamilyOwner(db, familyId, actorId) {
  const { rowCount } = await db.query('SELECT id FROM families WHERE id=$1 FOR UPDATE', [familyId]);
  if (!rowCount) throw new HttpError(404, 'Family not found');
  const { rows } = await db.query('SELECT role FROM family_members WHERE family_id=$1 AND user_id=$2', [familyId, actorId]);
  if (rows[0]?.role !== 'owner') throw new HttpError(403, 'Only the family owner can do this');
}
export async function changeMember(familyId, actorId, targetId, role, database = pool) {
  return transaction(async db => {
    await lockFamilyOwner(db, familyId, actorId);
    const { rows: target } = await db.query('SELECT role FROM family_members WHERE family_id=$1 AND user_id=$2', [familyId, targetId]);
    if (!target[0]) throw new HttpError(404, 'Member not found');
    if (target[0].role === 'owner' && role !== 'owner') {
      const { rows } = await db.query("SELECT count(*)::integer AS count FROM family_members WHERE family_id=$1 AND role='owner'", [familyId]);
      if (rows[0].count <= 1) throw new HttpError(400, 'Family must have at least one owner');
    }
    if (role === null) await db.query('DELETE FROM family_members WHERE family_id=$1 AND user_id=$2', [familyId, targetId]);
    else await db.query('UPDATE family_members SET role=$1 WHERE family_id=$2 AND user_id=$3', [role, familyId, targetId]);
  }, database);
}
export async function acceptInvite(code, userId, database = pool) {
  return transaction(async db => {
    // Lock family before invite, matching owner mutation order.
    const { rows: found } = await db.query('SELECT family_id FROM family_invites WHERE code=$1', [code]);
    if (!found[0]) throw new HttpError(404, 'Invalid invite code');
    await db.query('SELECT id FROM families WHERE id=$1 FOR UPDATE', [found[0].family_id]);
    const { rows } = await db.query(`SELECT i.*, f.name AS family_name FROM family_invites i
      JOIN families f ON f.id=i.family_id WHERE i.code=$1 FOR UPDATE OF i`, [code]);
    const invite = rows[0];
    if (!invite) throw new HttpError(404, 'Invalid invite code');
    if (invite.accepted_at) throw new HttpError(409, 'Invite has already been used');
    if (new Date(invite.expires_at) <= new Date()) throw new HttpError(400, 'Invite has expired');
    if (invite.email) {
      const { rows: users } = await db.query('SELECT email FROM users WHERE id=$1', [userId]);
      if (users[0]?.email !== invite.email) throw new HttpError(403, 'This invite was issued to a different email address');
    }
    // Invitations add members; they never silently change an existing member's role.
    await db.query(`INSERT INTO family_members (family_id,user_id,role) VALUES ($1,$2,$3) ON CONFLICT DO NOTHING`, [invite.family_id, userId, invite.role]);
    await db.query('UPDATE family_invites SET accepted_at=now() WHERE id=$1', [invite.id]);
    const { rows: members } = await db.query('SELECT role FROM family_members WHERE family_id=$1 AND user_id=$2', [invite.family_id, userId]);
    return { id: invite.family_id, name: invite.family_name, role: members[0].role };
  }, database);
}

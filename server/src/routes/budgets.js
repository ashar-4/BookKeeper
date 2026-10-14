import { Router } from '../http.js';
import { pool } from '../db.js';
import { getBudgets } from '../budgetService.js';
import { categoryInFamily, amount, positiveId } from '../validation.js';
export const budgetsRouter=Router();
budgetsRouter.get('/', async(req,res)=>res.json(await getBudgets(req.familyId, { month: req.query.month })));
budgetsRouter.post('/',async(req,res)=>{
  const categoryId=await categoryInFamily(pool,req.familyId,positiveId(req.body.category_id,'category_id'));
  const limit=amount(req.body.monthly_limit,'monthly_limit');
  const { rows }=await pool.query(`INSERT INTO budgets (family_id,category_id,monthly_limit) VALUES ($1,$2,$3)
    ON CONFLICT(family_id,category_id) DO UPDATE SET monthly_limit=$3 RETURNING id`,[req.familyId,categoryId,limit]);
  res.status(201).json((await getBudgets(req.familyId)).find(b=>b.id===rows[0].id));
});
budgetsRouter.delete('/:id',async(req,res)=>{
  await pool.query('DELETE FROM budgets WHERE id=$1 AND family_id=$2',[positiveId(req.params.id),req.familyId]);
  res.status(204).end();
});

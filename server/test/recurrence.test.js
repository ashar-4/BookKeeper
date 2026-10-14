import test from 'node:test';
import assert from 'node:assert/strict';
import { occurrenceDate, nextDueDate } from '../src/recurrence.js';
import { dateString, amount, monthBounds } from '../src/validation.js';

test('anchored month ends recover after February', () => {
  assert.equal(occurrenceDate('2025-01-31','monthly',1),'2025-02-28');
  assert.equal(occurrenceDate('2025-01-31','monthly',2),'2025-03-31');
  assert.equal(nextDueDate({start_date:'2025-01-31',last_generated_date:'2025-02-28',frequency:'monthly'}),'2025-03-31');
});
test('leap-day schedules recover in leap years and weekly dates cross years', () => {
  assert.equal(occurrenceDate('2024-02-29','yearly',1),'2025-02-28');
  assert.equal(occurrenceDate('2024-02-29','yearly',4),'2028-02-29');
  assert.equal(occurrenceDate('2025-12-29','weekly',1),'2026-01-05');
});
test('input validation rejects invalid calendars, coercions and fractional paise', () => {
  assert.throws(()=>dateString('2025-02-29'));
  assert.equal(dateString('2024-02-29'),'2024-02-29');
  assert.throws(()=>amount(true)); assert.throws(()=>amount('')); assert.throws(()=>amount(1.001));
  assert.deepEqual(monthBounds('2025-12'),['2025-12-01','2026-01-01']);
});

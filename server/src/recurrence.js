// Compute from the original anchor so February clamping never shifts March.
export function occurrenceDate(start, frequency, index) {
  const [year, month, day] = start.split('-').map(Number);
  if (frequency === 'weekly') return new Date(Date.UTC(year, month - 1, day + index * 7)).toISOString().slice(0, 10);
  if (!['monthly', 'yearly'].includes(frequency)) throw new Error('Invalid frequency');
  const first = new Date(Date.UTC(year + (frequency === 'yearly' ? index : 0), month - 1 + (frequency === 'monthly' ? index : 0), 1));
  const last = new Date(Date.UTC(first.getUTCFullYear(), first.getUTCMonth() + 1, 0)).getUTCDate();
  first.setUTCDate(Math.min(day, last));
  return first.toISOString().slice(0, 10);
}
export const addInterval = (date, frequency) => occurrenceDate(date, frequency, 1);
export function nextDueDate(rule) {
  if (!rule.last_generated_date) return rule.start_date;
  const [sy, sm] = rule.start_date.split('-').map(Number);
  const [ly, lm] = rule.last_generated_date.split('-').map(Number);
  const index = rule.frequency === 'weekly'
    ? Math.floor((Date.parse(rule.last_generated_date) - Date.parse(rule.start_date)) / 604800000) + 1
    : rule.frequency === 'monthly' ? (ly - sy) * 12 + lm - sm + 1 : ly - sy + 1;
  return occurrenceDate(rule.start_date, rule.frequency, Math.max(0, index));
}

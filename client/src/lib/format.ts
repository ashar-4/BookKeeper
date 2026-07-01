export const formatCurrency = (n: number) =>
  new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' }).format(n);

export const formatPeriodLabel = (periodType: 'all' | 'day' | 'month' | 'year', periodValue: string) => {
  if (periodType === 'all' || !periodValue) return '';
  if (periodType === 'day') {
    const date = new Date(`${periodValue}T00:00:00`);
    return ` (${date.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })})`;
  }
  if (periodType === 'month') {
    const [year, month] = periodValue.split('-');
    const date = new Date(Number(year), Number(month) - 1, 1);
    return ` (${date.toLocaleDateString(undefined, { month: 'short', year: 'numeric' })})`;
  }
  return ` (${periodValue})`;
};
